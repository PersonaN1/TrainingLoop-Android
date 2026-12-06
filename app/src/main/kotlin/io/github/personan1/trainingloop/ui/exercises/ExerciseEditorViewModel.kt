package io.github.personan1.trainingloop.ui.exercises

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.ExerciseName
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.Muscle
import io.github.personan1.trainingloop.core.MuscleGroup
import io.github.personan1.trainingloop.core.cappedName
import io.github.personan1.trainingloop.core.cappedNote
import io.github.personan1.trainingloop.data.ExerciseEntity
import io.github.personan1.trainingloop.data.ExerciseFields
import io.github.personan1.trainingloop.data.ExerciseRepository
import io.github.personan1.trainingloop.data.ExerciseSaveResult
import io.github.personan1.trainingloop.ui.navigation.ExerciseEditorTarget
import java.util.UUID
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Why the type of an exercise can't change (SPEC D8): it is in History, or the running workout has it (its sets
 * would then be saved with the other type's values).
 */
enum class MeasureLock { History, Workout }

@Immutable
data class ExerciseEditorUiState(
    val loaded: Boolean = false,
    /** Null for a new exercise or a copy. */
    val exerciseId: UUID? = null,
    val fields: ExerciseFields = ExerciseFields(),
    val initial: ExerciseFields = ExerciseFields(),
    val measureLock: MeasureLock? = null,
    /** Every other exercise's names (built-in ones in each language), for the uniqueness check. */
    val otherNames: List<String> = emptyList(),
    val saving: Boolean = false,
    val limitReached: Boolean = false,
) {
    val isNew: Boolean get() = exerciseId == null

    /** "Done" is off while the name is empty or taken; only a taken name is explained (iOS). */
    val nameProblem: ExerciseName.Problem? get() = ExerciseName.problem(fields.name, otherNames)

    val canSave: Boolean get() = loaded && !saving && nameProblem == null

    val hasChanges: Boolean get() = loaded && fields != initial
}

/**
 * New, edited or copied custom exercise (iOS `ExerciseDraft` + `ExerciseEditorView`, DESIGN V10). Saved only on
 * "Done". [inWorkout] is `WorkoutController.uses`, [refit] `WorkoutController.refit` (the running workout reads
 * the exercise again).
 */
class ExerciseEditorViewModel(
    private val target: ExerciseEditorTarget,
    private val exercises: ExerciseRepository,
    private val inWorkout: (UUID) -> Boolean,
    private val refit: suspend () -> Unit,
) : ViewModel() {
    private val mutableState = MutableStateFlow(ExerciseEditorUiState())
    val state: StateFlow<ExerciseEditorUiState> = mutableState.asStateFlow()

    private val savedEvents = Channel<UUID>(Channel.BUFFERED)

    /** The saved exercise's id, once it is in the store. */
    val saved: Flow<UUID> = savedEvents.receiveAsFlow()

    init {
        viewModelScope.launch { load() }
        viewModelScope.launch {
            exercises.observeAll().collect { all ->
                val id = mutableState.value.exerciseId ?: (target as? ExerciseEditorTarget.Edit)?.exerciseId
                mutableState.update { state -> state.copy(otherNames = all.filter { it.id != id }.flatMap { it.allNames }) }
            }
        }
    }

    private suspend fun load() {
        val loaded = when (target) {
            is ExerciseEditorTarget.New -> Loaded(
                fields = ExerciseFields(name = target.name.trim().cappedName, primaryGroup = target.primaryGroup, equipment = target.equipment),
            )
            is ExerciseEditorTarget.Edit -> exercises.get(target.exerciseId)?.let { exercise ->
                val lock = when {
                    exercises.hasHistory(exercise.id) -> MeasureLock.History
                    inWorkout(exercise.id) -> MeasureLock.Workout
                    else -> null
                }
                Loaded(ExerciseFields.of(exercise), exercise.id, lock)
            } ?: Loaded(ExerciseFields())
            is ExerciseEditorTarget.Copy -> Loaded(
                exercises.get(target.sourceId)?.let { ExerciseFields.of(it, target.name) } ?: ExerciseFields(name = target.name),
            )
        }
        mutableState.update {
            it.copy(
                loaded = true,
                exerciseId = loaded.id,
                fields = loaded.fields,
                initial = loaded.fields,
                measureLock = loaded.lock,
            )
        }
    }

    private data class Loaded(val fields: ExerciseFields, val id: UUID? = null, val lock: MeasureLock? = null)

    private fun edit(change: (ExerciseFields) -> ExerciseFields) = mutableState.update { it.copy(fields = change(it.fields)) }

    /** Kept within 60 characters while typing (SPEC D15). */
    fun setName(name: String) = edit { it.copy(name = name.cappedName) }

    fun setMeasure(measure: Measure) {
        if (mutableState.value.measureLock == null) edit { it.copy(measure = measure) }
    }

    fun setWeighted(weighted: Boolean) = edit { it.copy(weighted = weighted) }

    fun setBySide(bySide: Boolean) = edit { it.copy(bySide = bySide) }

    fun setPrimaryGroup(group: MuscleGroup) = edit { it.copy(primaryGroup = group) }

    fun setEquipment(equipment: Equipment) = edit { it.copy(equipment = equipment) }

    fun toggleMuscle(muscle: Muscle) =
        edit { it.copy(muscles = if (muscle in it.muscles) it.muscles - muscle else it.muscles + muscle) }

    /** Kept within 1000 characters while typing (SPEC D15). */
    fun setNote(note: String) = edit { it.copy(note = note.cappedNote) }

    fun dismissLimit() = mutableState.update { it.copy(limitReached = false) }

    /** "Done" (iOS `save`): stores the exercise, refits the running workout, then reports the id. */
    fun save() {
        val current = mutableState.value
        if (!current.canSave) return
        mutableState.update { it.copy(saving = true) }
        viewModelScope.launch {
            val result = exercises.saveCustom(current.exerciseId, current.fields, measureLocked = current.measureLock != null)
            when (result) {
                is ExerciseSaveResult.Saved -> {
                    refit()
                    mutableState.update { it.copy(initial = it.fields) }
                    savedEvents.send(result.exercise.id)
                }
                ExerciseSaveResult.LimitReached -> mutableState.update { it.copy(saving = false, limitReached = true) }
                // Taken meanwhile (another device synced, a second editor): the footer now says so.
                is ExerciseSaveResult.NameProblem -> mutableState.update { it.copy(saving = false) }
            }
        }
    }
}

@Immutable
data class BuiltinEditorUiState(
    val exercise: ExerciseEntity? = null,
    val muscles: Set<Muscle> = emptySet(),
    val bySide: Boolean = false,
    val note: String = "",
    val saving: Boolean = false,
) {
    val hasChanges: Boolean
        get() = exercise != null &&
            (muscles != exercise.muscles.toSet() || bySide != exercise.bySide || note != exercise.note)
}

/** What a built-in exercise lets change (iOS `BuiltinExerciseEditorView`; SPEC D8, D9, D23): muscles, sides, note. */
class BuiltinExerciseEditorViewModel(
    private val exerciseId: UUID,
    private val exercises: ExerciseRepository,
    private val refit: suspend () -> Unit,
) : ViewModel() {
    private val mutableState = MutableStateFlow(BuiltinEditorUiState())
    val state: StateFlow<BuiltinEditorUiState> = mutableState.asStateFlow()

    private val closeEvents = Channel<Unit>(Channel.BUFFERED)

    /** Saved: the editor closes. */
    val closed: Flow<Unit> = closeEvents.receiveAsFlow()

    init {
        viewModelScope.launch {
            val exercise = exercises.get(exerciseId) ?: return@launch
            mutableState.value = BuiltinEditorUiState(exercise, exercise.muscles.toSet(), exercise.bySide, exercise.note)
        }
    }

    fun toggleMuscle(muscle: Muscle) =
        mutableState.update { it.copy(muscles = if (muscle in it.muscles) it.muscles - muscle else it.muscles + muscle) }

    fun setBySide(bySide: Boolean) = mutableState.update { it.copy(bySide = bySide) }

    fun setNote(note: String) = mutableState.update { it.copy(note = note.cappedNote) }

    fun save() {
        val current = mutableState.value
        if (current.exercise == null || current.saving) return
        mutableState.update { it.copy(saving = true) }
        viewModelScope.launch {
            exercises.updateBuiltin(exerciseId, current.muscles, current.bySide, current.note)
            refit()
            closeEvents.send(Unit)
        }
    }
}
