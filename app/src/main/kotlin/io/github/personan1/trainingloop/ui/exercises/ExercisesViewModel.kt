package io.github.personan1.trainingloop.ui.exercises

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.ExerciseFilter
import io.github.personan1.trainingloop.core.ExerciseSummary
import io.github.personan1.trainingloop.core.MuscleGroup
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.data.AppSettingsValues
import io.github.personan1.trainingloop.data.ExerciseEntity
import io.github.personan1.trainingloop.data.ExerciseRepository
import io.github.personan1.trainingloop.data.HistoryRepository
import io.github.personan1.trainingloop.data.MergeProblem
import io.github.personan1.trainingloop.ui.common.ListSelection
import io.github.personan1.trainingloop.ui.navigation.ExerciseEditorTarget
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Two exercises picked for merging, with their finished workouts for the dialog (DESIGN V14). */
@Immutable
data class MergePair(val first: ExerciseEntity, val second: ExerciseEntity, val firstCount: Int, val secondCount: Int)

/** Why the picked two can't be merged: the "Can’t merge" alert. */
@Immutable
data class MergeRefusal(val first: ExerciseEntity, val second: ExerciseEntity, val problem: MergeProblem)

@Immutable
data class ExercisesUiState(
    /** Null until the first load. */
    val sections: List<CatalogSection>? = null,
    /** Visible exercises (neither hidden nor archived), for "Select" (two needed to merge). */
    val exerciseCount: Int = 0,
    val search: String = "",
    val filter: ExerciseFilter = ExerciseFilter(),
    val summaries: Map<UUID, ExerciseSummary> = emptyMap(),
    val weightUnit: WeightUnit = WeightUnit.Kg,
    val selection: ListSelection<UUID> = ListSelection(),
    val merging: MergePair? = null,
    val refusal: MergeRefusal? = null,
    val limitReached: Boolean = false,
) {
    fun summary(exercise: ExerciseEntity): ExerciseSummary =
        summaries[exercise.id] ?: ExerciseSummary(sets = emptyList(), measure = exercise.measure)
}

/**
 * The Exercises tab (iOS `ExercisesView`): catalog with search and filter, grouped by primary muscle group
 * (SPEC D8, D13; DESIGN V10), and merging two exercises (SPEC D24, DESIGN V14). [inWorkout] tells whether the
 * running workout has an exercise (`WorkoutController.uses`).
 */
class ExercisesViewModel(
    private val exercises: ExerciseRepository,
    private val history: HistoryRepository,
    settings: Flow<AppSettingsValues>,
    private val inWorkout: (UUID) -> Boolean,
    private val locale: () -> Locale = Locale::getDefault,
) : ViewModel() {
    private val search = MutableStateFlow("")
    private val filter = MutableStateFlow(ExerciseFilter())
    private val summaries = MutableStateFlow<Map<UUID, ExerciseSummary>>(emptyMap())
    private val selection = MutableStateFlow(ListSelection<UUID>())
    private val dialogs = MutableStateFlow(Dialogs())
    /** Bumped by [refreshSummaries]: the lines are read again by the one collector in `init`. */
    private val refresh = MutableStateFlow(0)

    /** The whole visible catalog, not narrowed by search or filter (the selection is matched against it). */
    @Volatile
    private var visible: List<ExerciseEntity> = emptyList()

    private data class Dialogs(
        val merging: MergePair? = null,
        val refusal: MergeRefusal? = null,
        val limitReached: Boolean = false,
    )

    private data class Query(val search: String, val filter: ExerciseFilter)

    private val catalog = exercises.observeVisible()

    val state: StateFlow<ExercisesUiState> = combine(
        catalog,
        combine(search, filter, ::Query),
        summaries,
        combine(selection, dialogs, ::Pair),
        settings.map { it.weightUnit }.distinctUntilChanged(),
    ) { list, query, summaries, (selection, dialogs), unit ->
        visible = list
        val done = summaries.filterValues { it.workoutCount > 0 }.keys
        ExercisesUiState(
            sections = catalogSections(list, query.filter, query.search, done, locale()),
            exerciseCount = list.size,
            search = query.search,
            filter = query.filter,
            summaries = summaries,
            weightUnit = unit,
            selection = if (selection.active) selection.retain(list.map { it.id }) else selection,
            merging = dialogs.merging,
            refusal = dialogs.refusal,
            limitReached = dialogs.limitReached,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ExercisesUiState())

    init {
        // A new or changed exercise (its measure) gets its line at once; workouts are picked up by [refreshSummaries].
        // One collector with the real measures, the latest read winning, so a refresh can't race the catalog's
        // first load (an empty measure map would count every exercise in reps).
        viewModelScope.launch {
            combine(
                catalog.map { list -> list.associate { it.id to it.measure } }.distinctUntilChanged(),
                refresh,
                ::Pair,
            ).collectLatest { (measures, _) ->
                summaries.value = history.exerciseSummaries(measures)
            }
        }
    }

    /**
     * Reads the catalog lines again: workouts are saved in other tabs, so the screen calls this when it shows
     * (iOS reloads on the tab's `.task` after a store save).
     */
    fun refreshSummaries() = refresh.update { it + 1 }

    fun setSearch(text: String) {
        search.value = text
    }

    fun setFilter(value: ExerciseFilter) {
        filter.value = value
    }

    // ---- "+" ----

    /**
     * The new exercise's editor, starting with the filter's group and equipment; null at the limit, which then
     * shows the limit alert (SPEC D8).
     */
    suspend fun newExerciseTarget(): ExerciseEditorTarget.New? {
        if (!exercises.canAddCustom()) {
            dialogs.update { it.copy(limitReached = true) }
            return null
        }
        val current = filter.value
        return ExerciseEditorTarget.New(
            primaryGroup = current.group ?: MuscleGroup.FullBody,
            equipment = current.equipment ?: Equipment.Bodyweight,
        )
    }

    fun dismissLimit() = dialogs.update { it.copy(limitReached = false) }

    // ---- Merge (D24) ----

    fun startSelecting() = selection.update { it.start() }

    fun finishSelecting() = selection.update { it.finish() }

    fun toggleSelected(id: UUID) = selection.update { it.toggle(id) }

    /** "Merge" with two exercises ticked: the dialog, or the alert with the reason it can't be done. */
    fun startMerge() {
        // The whole catalog: an exercise ticked before a search or filter hid it still counts (iOS looks in `exercises`).
        val picked = visible.filter { it.id in selection.value.selected }
        if (picked.size != 2) return
        val (first, second) = picked
        when (val problem = exercises.mergeProblem(first, second, inWorkout)) {
            null -> viewModelScope.launch {
                val pair = MergePair(first, second, exercises.workoutCount(first.id), exercises.workoutCount(second.id))
                dialogs.update { it.copy(merging = pair) }
            }
            else -> dialogs.update { it.copy(refusal = MergeRefusal(first, second, problem)) }
        }
    }

    fun cancelMerge() = dialogs.update { it.copy(merging = null) }

    fun dismissRefusal() = dialogs.update { it.copy(refusal = null) }

    /** "Keep “kept”": [other]'s workouts, templates and records move to [kept]; selection mode ends. */
    fun merge(other: UUID, kept: UUID) {
        dialogs.update { it.copy(merging = null) }
        viewModelScope.launch {
            exercises.merge(other, kept)
            selection.update { it.finish() }
            // The kept row shows the joined history right away.
            refreshSummaries()
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
