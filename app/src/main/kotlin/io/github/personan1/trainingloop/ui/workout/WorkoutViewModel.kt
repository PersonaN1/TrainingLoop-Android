package io.github.personan1.trainingloop.ui.workout

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.personan1.trainingloop.core.ActiveWorkout
import io.github.personan1.trainingloop.data.AppSettingsValues
import io.github.personan1.trainingloop.data.ExerciseRepository
import io.github.personan1.trainingloop.ui.common.ExerciseLookup
import io.github.personan1.trainingloop.workout.WorkoutController
import io.github.personan1.trainingloop.workout.WorkoutUiState
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Where the in-place exercise picker was opened from (iOS `WorkoutView.PickerTarget`). */
sealed interface WorkoutPickerTarget {
    data object Add : WorkoutPickerTarget

    /** "Replace" on the workout exercise [exerciseId] (`ActiveWorkout.Exercise.id`). */
    data class Replace(val exerciseId: UUID) : WorkoutPickerTarget
}

/** The screen's own state, not the workout's (iOS `WorkoutView` `@State`). */
data class WorkoutScreenUi(
    /** Finished exercises the user collapsed; nothing collapses by itself (DESIGN V3). */
    val collapsed: Set<UUID> = emptySet(),
    val picker: WorkoutPickerTarget? = null,
    val reordering: Boolean = false,
    /** The rest is open over the whole screen; it closes when the rest ends. */
    val restExpanded: Boolean = false,
    /** "No sets are marked": Finish with nothing ticked. */
    val confirmingFinish: Boolean = false,
    /** Exercise IDs (`ActiveWorkout.Exercise.id`) in the order being dragged in Change Order; null when not dragging. */
    val dragOrder: List<UUID>? = null,
    /**
     * The exercise (`ActiveWorkout.Exercise.id`) whose Comment field has focus. The rest and set-timer panels hide
     * only then (iOS `commentFocused`); a weight, reps or seconds field leaves them above the keyboard.
     */
    val commentFocused: UUID? = null,
)

/** A row of "Change Order": an exercise with its superset, if any, and whether it starts or ends it. */
data class WorkoutOrderRow(
    val exercise: ActiveWorkout.Exercise,
    val supersetId: UUID?,
    val isFirst: Boolean,
    val isLast: Boolean,
) {
    companion object {
        fun rows(items: List<ActiveWorkout.Item>): List<WorkoutOrderRow> = items.flatMap { item ->
            val list = item.exercises
            val supersetId = if (item.isSuperset) item.id else null
            list.mapIndexed { index, exercise ->
                WorkoutOrderRow(exercise, supersetId, isFirst = index == 0, isLast = index == list.lastIndex)
            }
        }
    }
}

/**
 * The workout screen (iOS `WorkoutView`): its own state over the process-wide [controller], which holds the
 * workout. Edits go straight to the controller; this keeps what is open (picker, order, full-screen rest) and
 * what is collapsed.
 */
class WorkoutViewModel(
    private val controller: WorkoutController,
    exercises: ExerciseRepository,
    settings: Flow<AppSettingsValues>,
) : ViewModel() {
    val workout: StateFlow<WorkoutUiState> get() = controller.state

    /** All exercises, archived and hidden too: a workout may hold them (iOS `@Query allExercises`). */
    val lookup: StateFlow<ExerciseLookup> = exercises.observeAll()
        .map(::ExerciseLookup)
        .stateIn(viewModelScope, SharingStarted.Eagerly, ExerciseLookup.Empty)

    val settings: StateFlow<AppSettingsValues> = settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettingsValues())

    private val _ui = MutableStateFlow(WorkoutScreenUi())
    val ui: StateFlow<WorkoutScreenUi> = _ui.asStateFlow()

    init {
        // The rest ended: the next one must not open full screen by itself. A new workout starts uncollapsed.
        viewModelScope.launch {
            var workoutId: UUID? = null
            controller.state.collect { state ->
                if (state.rest == null && _ui.value.restExpanded) _ui.update { it.copy(restExpanded = false) }
                val id = state.workout?.id
                if (id != workoutId) {
                    workoutId = id
                    _ui.value = WorkoutScreenUi()
                }
            }
        }
    }

    // ---- Collapse (DESIGN V3) ----

    fun collapse(exerciseId: UUID) = _ui.update { it.copy(collapsed = it.collapsed + exerciseId) }

    fun expand(exerciseId: UUID) = _ui.update { it.copy(collapsed = it.collapsed - exerciseId) }

    // ---- Comment focus ----

    fun setCommentFocused(exerciseId: UUID, focused: Boolean) = _ui.update {
        when {
            focused -> it.copy(commentFocused = exerciseId)
            it.commentFocused == exerciseId -> it.copy(commentFocused = null)
            else -> it
        }
    }

    // ---- Picker (D6) ----

    fun openPicker(target: WorkoutPickerTarget) = _ui.update { it.copy(picker = target) }

    fun closePicker() = _ui.update { it.copy(picker = null) }

    /** The picker's result: added at the end, or the replaced exercise. */
    fun pick(ids: List<UUID>) {
        val target = _ui.value.picker ?: return
        closePicker()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            when (target) {
                WorkoutPickerTarget.Add -> controller.addExercises(ids)
                is WorkoutPickerTarget.Replace -> controller.replaceExercise(target.exerciseId, ids.first())
            }
        }
    }

    // ---- Change Order (D6) ----

    fun startReordering() = _ui.update { it.copy(reordering = true) }

    fun stopReordering() = _ui.update { it.copy(reordering = false, dragOrder = null) }

    /** The rows as shown while dragging. */
    fun orderRows(workout: ActiveWorkout, dragOrder: List<UUID>?): List<WorkoutOrderRow> {
        val rows = WorkoutOrderRow.rows(workout.items)
        dragOrder ?: return rows
        val byId = rows.associateBy { it.exercise.id }
        return dragOrder.mapNotNull { byId[it] }
    }

    private var dragged: UUID? = null

    fun dragRow(id: UUID, targetId: UUID) {
        val workout = controller.state.value.workout ?: return
        dragged = id
        _ui.update { ui ->
            val order = (ui.dragOrder ?: WorkoutOrderRow.rows(workout.items).map { it.exercise.id }).toMutableList()
            val from = order.indexOf(id)
            val to = order.indexOf(targetId)
            if (from < 0 || to < 0) return@update ui
            order.add(to, order.removeAt(from))
            ui.copy(dragOrder = order)
        }
    }

    fun finishDrag() {
        val id = dragged
        dragged = null
        val order = _ui.value.dragOrder
        _ui.update { it.copy(dragOrder = null) }
        if (id == null || order == null) return
        moveRow(id, order.indexOf(id))
    }

    /** "Move up" / "Move down" for TalkBack. */
    fun moveRowBy(id: UUID, offset: Int) {
        val workout = controller.state.value.workout ?: return
        val from = WorkoutOrderRow.rows(workout.items).indexOfFirst { it.exercise.id == id }
        if (from >= 0) moveRow(id, from + offset)
    }

    private fun moveRow(id: UUID, toIndex: Int) {
        val workout = controller.state.value.workout ?: return
        val ids = WorkoutOrderRow.rows(workout.items).map { it.exercise.id }
        val from = ids.indexOf(id)
        if (from < 0 || toIndex !in ids.indices || from == toIndex) return
        controller.moveExercises(listOf(from), if (toIndex > from) toIndex + 1 else toIndex)
    }

    // ---- Rest ----

    fun expandRest() {
        if (controller.state.value.rest != null) _ui.update { it.copy(restExpanded = true) }
    }

    fun collapseRest() = _ui.update { it.copy(restExpanded = false) }

    // ---- Finish ----

    /** "Finish": the summary, or "No sets are marked" when nothing is ticked. */
    fun finish() {
        val workout = controller.state.value.workout ?: return
        if (workout.doneSetCount == 0) _ui.update { it.copy(confirmingFinish = true) } else controller.finish()
    }

    fun dismissFinishConfirmation() = _ui.update { it.copy(confirmingFinish = false) }

    fun discard() {
        dismissFinishConfirmation()
        controller.discard()
    }

    fun collapseWorkout() = controller.setPresented(false)

    /** Last time's sets and records of exercises not loaded yet (D7, D10). */
    suspend fun loadHistory() = controller.loadHistory()
}
