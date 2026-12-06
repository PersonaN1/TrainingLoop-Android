package io.github.personan1.trainingloop.ui.history

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.core.TemplateExercise
import io.github.personan1.trainingloop.core.cappedName
import io.github.personan1.trainingloop.core.cappedNote
import io.github.personan1.trainingloop.core.duplicateExercise
import io.github.personan1.trainingloop.core.removeExercise
import io.github.personan1.trainingloop.core.splitSuperset
import io.github.personan1.trainingloop.core.takeOutOfSuperset
import io.github.personan1.trainingloop.data.AppSettingsValues
import io.github.personan1.trainingloop.data.ExerciseRepository
import io.github.personan1.trainingloop.data.HistoryFullException
import io.github.personan1.trainingloop.data.WorkoutRepository
import io.github.personan1.trainingloop.data.definition
import io.github.personan1.trainingloop.data.orderedEntries
import io.github.personan1.trainingloop.ui.common.ExerciseLookup
import io.github.personan1.trainingloop.core.MergeError
import io.github.personan1.trainingloop.ui.templates.FlatExerciseRow
import io.github.personan1.trainingloop.ui.templates.PickedExercise
import io.github.personan1.trainingloop.ui.templates.PickerTarget
import io.github.personan1.trainingloop.ui.templates.SetEditing
import io.github.personan1.trainingloop.ui.templates.TemplateDraft
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The record editor's working copy (iOS `TemplateEditorView(record:)` state). */
@Immutable
data class RecordEditorUiState(
    /** False while an existing record loads. */
    val loaded: Boolean = false,
    val name: String = "",
    val originalName: String = "",
    val draft: TemplateDefinition = TemplateDefinition(),
    val original: TemplateDefinition = TemplateDefinition(),
    val startedAt: Instant = Instant.EPOCH,
    val originalStart: Instant = Instant.EPOCH,
    val durationSeconds: Int = DEFAULT_DURATION,
    val originalDuration: Int = DEFAULT_DURATION,
    val note: String = "",
    val originalNote: String = "",
    /** Comments by the draft's exercise IDs (SPEC D7); empty ones are left out. */
    val notes: Map<UUID, String> = emptyMap(),
    val originalNotes: Map<UUID, String> = emptyMap(),
    val setEditing: SetEditing? = null,
    val editingDuration: Boolean = false,
    val saving: Boolean = false,
    /** Select mode (DESIGN V6), as in the template editor: one row per exercise, to reorder and to merge. */
    val selecting: Boolean = false,
    val selection: Set<UUID> = emptySet(),
    /** The flat rows' order while a row is dragged in select mode; null shows the draft's order. */
    val dragOrder: List<UUID>? = null,
    val mergeError: MergeError? = null,
) {
    /** The flat rows of select mode in the order shown. */
    val flatRows: List<FlatExerciseRow>
        get() {
            val rows = FlatExerciseRow.rows(draft.items)
            val order = dragOrder ?: return rows
            val byId = rows.associateBy { it.exercise.id }
            return order.mapNotNull { byId[it] }
        }

    val hasChanges: Boolean
        get() = name != originalName || draft != original || startedAt != originalStart ||
            durationSeconds != originalDuration || note != originalNote || notes.filterValues { it.isNotEmpty() } != originalNotes

    /** Done needs at least one exercise. */
    val canSave: Boolean get() = loaded && draft.items.isNotEmpty() && !saving

    companion object {
        const val DEFAULT_DURATION = 3600
    }
}

/**
 * Edits a finished workout or adds a past one to History (iOS `TemplateEditorView(record:)`, SPEC D16): the name,
 * when it started (not in the future) and how long it took, a note, the exercises with their done sets and
 * comments. No rest rows: a record's rests are kept as they were. Writes only on Done. [recordId] null adds a
 * record, from an hour before now (rounded to the minute) for an hour. [freeName] ("Free Workout") is what a
 * blank name of a nameless record becomes.
 */
class RecordEditorViewModel(
    private val recordId: UUID?,
    private val workouts: WorkoutRepository,
    private val exercises: ExerciseRepository,
    settings: Flow<AppSettingsValues>,
    private val freeName: String,
    private val now: () -> Instant = Instant::now,
) : ViewModel() {
    private val _state = MutableStateFlow(newState())
    val state: StateFlow<RecordEditorUiState> = _state.asStateFlow()

    /** All exercises, hidden and archived included: an old workout may use them. */
    val lookup: StateFlow<ExerciseLookup> =
        exercises.observeAll().map(::ExerciseLookup).stateIn(viewModelScope, SharingStarted.Eagerly, ExerciseLookup.Empty)

    val settings: StateFlow<AppSettingsValues> = settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettingsValues())

    private val close = Channel<Unit>(Channel.CONFLATED)

    /** Emits when the editor should close: saved, or the record no longer exists. */
    val closeEvents: Flow<Unit> = close.receiveAsFlow()

    init {
        if (recordId != null) {
            viewModelScope.launch {
                val record = workouts.getWithEntries(recordId)
                if (record == null || record.workout.isActive) {
                    close.send(Unit)
                    return@launch
                }
                val definition = record.definition
                // The entries' comments go to the draft's exercises in the same order (iOS `zip`).
                val notes = definition.exercises.zip(record.orderedEntries)
                    .filter { (_, entry) -> entry.entry.note.isNotEmpty() }
                    .associate { (exercise, entry) -> exercise.id to entry.entry.note }
                val workout = record.workout
                _state.value = RecordEditorUiState(
                    loaded = true,
                    name = workout.name,
                    originalName = workout.name,
                    draft = definition,
                    original = definition,
                    startedAt = workout.startedAt,
                    originalStart = workout.startedAt,
                    durationSeconds = workout.durationSeconds,
                    originalDuration = workout.durationSeconds,
                    note = workout.note,
                    originalNote = workout.note,
                    notes = notes,
                    originalNotes = notes,
                )
            }
        }
    }

    private fun newState(): RecordEditorUiState {
        if (recordId != null) return RecordEditorUiState()
        val start = now().truncatedTo(ChronoUnit.MINUTES).minusSeconds(3600)
        return RecordEditorUiState(loaded = true, startedAt = start, originalStart = start)
    }

    fun setName(name: String) = _state.update { it.copy(name = name.cappedName) }

    fun setNote(note: String) = _state.update { it.copy(note = note.cappedNote) }

    fun setComment(exerciseItemId: UUID, text: String) = _state.update { it.copy(notes = it.notes + (exerciseItemId to text.cappedNote)) }

    /** "Started": never later than now (the iOS picker's range). */
    fun setStartedAt(date: Instant) {
        val latest = now()
        _state.update { it.copy(startedAt = if (date > latest) latest else date) }
    }

    fun openDuration() = _state.update { it.copy(editingDuration = true) }

    fun closeDuration() = _state.update { it.copy(editingDuration = false) }

    fun saveDuration(seconds: Int) = _state.update {
        it.copy(durationSeconds = seconds.coerceIn(DURATION_RANGE), editingDuration = false)
    }

    // ---- Exercises ----

    private fun edit(change: (TemplateDefinition) -> TemplateDefinition) =
        _state.update { if (it.loaded) it.copy(draft = change(it.draft)) else it }

    /** The picker's result for [requestKey] (see [PickerTarget]). */
    fun applyPick(requestKey: String, exerciseIds: List<UUID>) {
        val target = PickerTarget.fromRequestKey(requestKey) ?: return
        if (exerciseIds.isEmpty()) return
        viewModelScope.launch {
            val picked = exerciseIds.mapNotNull { id ->
                val exercise = lookup.value[id] ?: exercises.get(id) ?: return@mapNotNull null
                PickedExercise(exercise.id, exercise.measure, exercise.weighted)
            }
            edit { TemplateDraft.apply(it, target, picked, settings.value.defaultRestSeconds) }
        }
    }

    fun duplicateExercise(exerciseItemId: UUID) = edit { it.duplicateExercise(exerciseItemId) }

    fun removeExercise(exerciseItemId: UUID) = _state.update {
        if (!it.loaded) it else it.copy(draft = it.draft.removeExercise(exerciseItemId), notes = it.notes - exerciseItemId)
    }

    fun takeOutOfSuperset(exerciseItemId: UUID) = edit { it.takeOutOfSuperset(exerciseItemId) }

    fun splitSuperset(supersetId: UUID) = edit { it.splitSuperset(supersetId) }

    // ---- Sets ----

    fun measure(item: TemplateExercise): Measure = TemplateDraft.measure(item, lookup.value[item.exerciseID]?.measure)

    fun addSet(exerciseItemId: UUID) = edit { definition ->
        val item = definition.exercises.firstOrNull { it.id == exerciseItemId } ?: return@edit definition
        TemplateDraft.addSet(definition, exerciseItemId, measure(item))
    }

    fun openSet(exerciseItemId: UUID, index: Int) = _state.update { it.copy(setEditing = SetEditing(exerciseItemId, index)) }

    fun closeSet() = _state.update { it.copy(setEditing = null) }

    /** The set sheet's Done; null deletes the set. */
    fun saveSet(set: PlannedSet?) {
        val editing = _state.value.setEditing ?: return
        _state.update { it.copy(setEditing = null) }
        edit { TemplateDraft.setSet(it, editing.exerciseItemId, editing.index, set) }
    }

    fun deleteSet(exerciseItemId: UUID, index: Int) = edit { TemplateDraft.setSet(it, exerciseItemId, index, null) }

    // ---- Select mode (iOS `TemplateEditorView` select mode, shared with templates) ----
    // Moves and merges keep the exercises' IDs, so [RecordEditorUiState.notes] follow their exercises.

    fun startSelecting() = _state.update { it.copy(selecting = true, selection = emptySet(), dragOrder = null) }

    fun stopSelecting() = _state.update { it.copy(selecting = false, selection = emptySet(), dragOrder = null) }

    fun toggleSelected(exerciseItemId: UUID) = _state.update {
        val selection = if (exerciseItemId in it.selection) it.selection - exerciseItemId else it.selection + exerciseItemId
        it.copy(selection = selection)
    }

    /** "Merge into Superset"; a refusal says why. */
    fun merge() {
        val current = _state.value
        TemplateDraft.merge(current.draft, current.selection, settings.value.defaultRestSeconds)
            .onSuccess { merged -> _state.update { it.copy(draft = merged, selecting = false, selection = emptySet()) } }
            .onFailure { error -> _state.update { it.copy(mergeError = error as? MergeError ?: MergeError.NotContiguous) } }
    }

    fun dismissMergeError() = _state.update { it.copy(mergeError = null) }

    private var dragged: UUID? = null

    /** A row moves over [targetId] while dragging; the draft changes when the drag ends. */
    fun dragRow(id: UUID, targetId: UUID) = _state.update { current ->
        dragged = id
        val order = (current.dragOrder ?: current.flatRows.map { it.exercise.id }).toMutableList()
        val from = order.indexOf(id)
        val to = order.indexOf(targetId)
        if (from < 0 || to < 0) return@update current
        order.add(to, order.removeAt(from))
        current.copy(dragOrder = order)
    }

    fun finishDrag() {
        val id = dragged
        dragged = null
        _state.update { current ->
            val order = current.dragOrder ?: return@update current
            val draft = if (id == null) current.draft else TemplateDraft.moveRow(current.draft, id, order.indexOf(id))
            current.copy(draft = draft, dragOrder = null)
        }
    }

    /** "Move up" / "Move down" for TalkBack in select mode. */
    fun moveRowBy(id: UUID, offset: Int) = edit { definition ->
        val ids = FlatExerciseRow.rows(definition.items).map { it.exercise.id }
        val from = ids.indexOf(id)
        if (from < 0) definition else TemplateDraft.moveRow(definition, id, from + offset)
    }

    // ---- Save ----

    /** Done (iOS `saveRecord`): a blank name keeps the record's name, else "Free Workout". */
    fun save() {
        val current = _state.value
        if (!current.canSave) return
        _state.update { it.copy(saving = true) }
        val trimmed = current.name.trim()
        val finalName = trimmed.ifEmpty { current.originalName.ifEmpty { freeName } }
        viewModelScope.launch {
            try {
                workouts.saveRecord(
                    recordId = recordId,
                    name = finalName,
                    note = current.note,
                    startedAt = current.startedAt,
                    durationSeconds = current.durationSeconds,
                    contents = current.draft,
                    original = current.original,
                    exerciseNotes = current.draft.exercises.map { current.notes[it.id] ?: "" },
                )
            } catch (_: HistoryFullException) {
                // History filled up meanwhile ("+" is off at the limit): nothing is added.
            }
            _state.update { it.copy(saving = false) }
            close.send(Unit)
        }
    }

    companion object {
        /** A minute to 9 h 59 min (iOS `DurationSheet` range for a record). */
        val DURATION_RANGE: IntRange = 60..(9 * 3600 + 59 * 60)
    }
}
