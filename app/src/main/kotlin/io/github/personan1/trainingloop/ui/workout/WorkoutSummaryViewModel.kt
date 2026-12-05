package io.github.personan1.trainingloop.ui.workout

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.personan1.trainingloop.core.Limits
import io.github.personan1.trainingloop.core.cappedName
import io.github.personan1.trainingloop.data.ExerciseRepository
import io.github.personan1.trainingloop.data.TemplateEntity
import io.github.personan1.trainingloop.data.TemplateRepository
import io.github.personan1.trainingloop.data.WorkoutEntity
import io.github.personan1.trainingloop.data.WorkoutRepository
import io.github.personan1.trainingloop.ui.common.ExerciseLookup
import io.github.personan1.trainingloop.workout.WorkoutController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the summary shows besides the workout itself (iOS `WorkoutSummaryView` state and queries). */
data class WorkoutSummaryUi(
    val name: String = "",
    val note: String = "",
    val updateTemplate: Boolean = false,
    val saveAsTemplate: Boolean = false,
    val confirmingDiscard: Boolean = false,
    val saveFailed: Boolean = false,
    val saving: Boolean = false,
    /** The workout's template while it exists. */
    val template: TemplateEntity? = null,
    val templateCount: Int = 0,
    /** Finished workouts in History (D16), and the one that goes when History is full. */
    val historyCount: Int = 0,
    val oldestIfFull: WorkoutEntity? = null,
) {
    /** "Save as Template" is off at the template limit. */
    val canSaveAsTemplate: Boolean get() = templateCount < Limits.maxTemplates

    /** The History warning shows from 2900 records (D16). */
    val showsHistoryWarning: Boolean get() = historyCount >= Limits.historyWarningFrom

    val placesLeft: Int get() = (Limits.maxWorkouts - historyCount).coerceAtLeast(0)
}

/**
 * The summary after "Finish" (iOS `WorkoutSummaryView`, SPEC D6, D11, D16; DESIGN V8): name and note, "Update
 * Template" or "Save as Template", Save or Don't Save. The totals and records come from [controller]'s state.
 */
class WorkoutSummaryViewModel(
    private val controller: WorkoutController,
    private val templates: TemplateRepository,
    private val workouts: WorkoutRepository,
    exercises: ExerciseRepository,
    /** After a successful save: the History tip is done (iOS `historyTip.invalidate(.actionPerformed)`). */
    private val onSaved: () -> Unit = {},
) : ViewModel() {
    /** Names and muscle groups for the records and "Sets by Muscle Group". */
    val lookup: StateFlow<ExerciseLookup> = exercises.observeAll()
        .map(::ExerciseLookup)
        .stateIn(viewModelScope, SharingStarted.Eagerly, ExerciseLookup.Empty)

    private val _ui = MutableStateFlow(WorkoutSummaryUi(name = controller.state.value.workout?.name.orEmpty()))
    val ui: StateFlow<WorkoutSummaryUi> = _ui.asStateFlow()

    init {
        viewModelScope.launch { controller.loadHistory() }
        viewModelScope.launch {
            val count = workouts.finishedCount()
            val oldest = workouts.oldestWorkoutIfFull()
            _ui.update { it.copy(historyCount = count, oldestIfFull = oldest) }
        }
        viewModelScope.launch {
            templates.observeAll().collect { all -> _ui.update { it.copy(templateCount = all.size) } }
        }
        viewModelScope.launch {
            controller.state.distinctUntilChangedBy { it.workout?.templateID }.collectLatest { state ->
                val id = state.workout?.templateID
                (if (id == null) flowOf(null) else templates.observe(id)).collect { template ->
                    _ui.update { it.copy(template = template) }
                }
            }
        }
    }

    fun setName(name: String) = _ui.update { it.copy(name = name.cappedName) }

    fun setNote(note: String) = _ui.update { it.copy(note = note) }

    fun setUpdateTemplate(on: Boolean) = _ui.update { it.copy(updateTemplate = on) }

    fun setSaveAsTemplate(on: Boolean) = _ui.update { it.copy(saveAsTemplate = on && it.canSaveAsTemplate) }

    /** The exercises or sets differ from the template: "Update Template" is offered (D6). */
    fun templateDiffers(): Boolean {
        val template = _ui.value.template ?: return false
        val workout = controller.state.value.workout ?: return false
        return workout.compositionDiffers(template.definition)
    }

    /** A free workout (no template ever) offers "Save as Template"; one whose template is gone offers nothing. */
    fun offersSaveAsTemplate(): Boolean = controller.state.value.workout?.templateID == null

    /** "Save": a blank name keeps the workout's; a failure keeps the workout open and says so. */
    fun save() {
        val state = controller.state.value
        val workout = state.workout ?: return
        val endedAt = state.finishingAt ?: return
        val ui = _ui.value
        if (ui.saving) return
        val trimmed = ui.name.trim()
        _ui.update { it.copy(saving = true) }
        viewModelScope.launch {
            // Not saved (iOS throws): the workout stays open and the alert says so.
            val failed = try {
                !controller.save(
                    name = trimmed.ifEmpty { workout.name },
                    note = ui.note.trim(),
                    endedAt = endedAt,
                    updateTemplate = ui.updateTemplate && ui.template != null && templateDiffers(),
                    saveAsTemplate = ui.saveAsTemplate && workout.templateID == null,
                )
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                true
            }
            _ui.update { it.copy(saving = false, saveFailed = failed) }
            if (!failed) onSaved()
        }
    }

    fun dismissSaveFailed() = _ui.update { it.copy(saveFailed = false) }

    fun askDiscard() = _ui.update { it.copy(confirmingDiscard = true) }

    fun cancelDiscard() = _ui.update { it.copy(confirmingDiscard = false) }

    fun discard() {
        _ui.update { it.copy(confirmingDiscard = false) }
        controller.discard()
    }

    /** "Back to Workout". */
    fun backToWorkout() = controller.dismissSummary()
}
