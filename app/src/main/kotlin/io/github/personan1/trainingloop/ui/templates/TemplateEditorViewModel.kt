package io.github.personan1.trainingloop.ui.templates

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.MergeError
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.core.TemplateExercise
import io.github.personan1.trainingloop.core.cappedName
import io.github.personan1.trainingloop.core.duplicateExercise
import io.github.personan1.trainingloop.core.removeExercise
import io.github.personan1.trainingloop.core.splitSuperset
import io.github.personan1.trainingloop.core.takeOutOfSuperset
import io.github.personan1.trainingloop.data.AppSettingsValues
import io.github.personan1.trainingloop.data.ExerciseRepository
import io.github.personan1.trainingloop.data.HistoryRepository
import io.github.personan1.trainingloop.data.TemplateRepository
import io.github.personan1.trainingloop.ui.common.ExerciseLookup
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The set the sheet edits: a template exercise's ID and the set's index. */
@Immutable
data class SetEditing(val exerciseItemId: UUID, val index: Int)

/** The working copy and what is open over it (iOS `TemplateEditorView` state). */
@Immutable
data class TemplateEditorUiState(
    /** False while an existing template loads. */
    val loaded: Boolean = false,
    val name: String = "",
    val draft: TemplateDefinition = TemplateDefinition(),
    val originalName: String = "",
    val original: TemplateDefinition = TemplateDefinition(),
    /** Select mode (DESIGN V6): one row per exercise, to reorder and to merge. */
    val selecting: Boolean = false,
    val selection: Set<UUID> = emptySet(),
    /** The flat rows' order while a row is dragged in select mode; null shows the draft's order. */
    val dragOrder: List<UUID>? = null,
    val setEditing: SetEditing? = null,
    val restEditing: RestKind? = null,
    val mergeError: MergeError? = null,
    val limitReached: Boolean = false,
    val saving: Boolean = false,
) {
    val hasChanges: Boolean get() = name != originalName || draft != original

    /** Done needs at least one exercise. */
    val canSave: Boolean get() = loaded && draft.items.isNotEmpty() && !saving

    /** The flat rows of select mode in the order shown. */
    val flatRows: List<FlatExerciseRow>
        get() {
            val rows = FlatExerciseRow.rows(draft.items)
            val order = dragOrder ?: return rows
            val byId = rows.associateBy { it.exercise.id }
            return order.mapNotNull { byId[it] }
        }
}

/**
 * The template editor (iOS `TemplateEditorView(template:)`, SPEC D3–D5, D15, DESIGN V6). It works on a copy and
 * writes only on Done; the copy lives here, so it survives a trip to the exercise picker. [templateId] null
 * creates a template; [defaultName] ("New Workout") is what a blank name becomes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TemplateEditorViewModel(
    private val templateId: UUID?,
    private val templates: TemplateRepository,
    private val exercises: ExerciseRepository,
    history: HistoryRepository,
    settings: Flow<AppSettingsValues>,
    private val defaultName: String,
) : ViewModel() {
    private val _state = MutableStateFlow(TemplateEditorUiState(loaded = templateId == null))
    val state: StateFlow<TemplateEditorUiState> = _state.asStateFlow()

    /** All exercises, hidden and archived included: a template may still use them. */
    val lookup: StateFlow<ExerciseLookup> =
        exercises.observeAll().map(::ExerciseLookup).stateIn(viewModelScope, SharingStarted.Eagerly, ExerciseLookup.Empty)

    val settings: StateFlow<AppSettingsValues> = settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettingsValues())

    /** Exercises with a recorded weight: only their empty weight reads "last time's weight" (D4, D7). */
    val weightHistory: StateFlow<Set<UUID>> = _state
        .map { it.draft.exerciseIDs.toSet() }
        .distinctUntilChanged()
        .mapLatest { history.exerciseIdsWithWeightHistory(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    private val close = Channel<Unit>(Channel.CONFLATED)

    /** Emits when the editor should close: saved, or the template no longer exists. */
    val closeEvents: Flow<Unit> = close.receiveAsFlow()

    init {
        if (templateId != null) {
            viewModelScope.launch {
                val template = templates.get(templateId)
                if (template == null) {
                    close.send(Unit)
                } else {
                    val definition = template.definition
                    _state.update {
                        it.copy(
                            loaded = true,
                            name = template.name,
                            originalName = template.name,
                            draft = definition,
                            original = definition,
                        )
                    }
                }
            }
        }
    }

    fun setName(name: String) = _state.update { it.copy(name = name.cappedName) }

    // ---- Exercises ----

    private fun edit(change: (TemplateDefinition) -> TemplateDefinition) =
        _state.update { if (it.loaded) it.copy(draft = change(it.draft)) else it }

    /** The picker's result for [requestKey] (see [PickerTarget]). Exercises created meanwhile are read anew. */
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

    fun removeExercise(exerciseItemId: UUID) = edit { it.removeExercise(exerciseItemId) }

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

    /** A set row's long-press "Delete" (the iOS swipe); the only set stays. */
    fun deleteSet(exerciseItemId: UUID, index: Int) = edit { TemplateDraft.setSet(it, exerciseItemId, index, null) }

    // ---- Rest ----

    fun openRest(kind: RestKind) = _state.update { it.copy(restEditing = kind) }

    fun closeRest() = _state.update { it.copy(restEditing = null) }

    fun restSeconds(kind: RestKind): Int = TemplateDraft.restSeconds(_state.value.draft, kind)

    fun saveRest(seconds: Int) {
        val kind = _state.value.restEditing ?: return
        _state.update { it.copy(restEditing = null) }
        edit { TemplateDraft.setRest(it, kind, seconds) }
    }

    // ---- Select mode ----

    fun startSelecting() = _state.update { it.copy(selecting = true, selection = emptySet(), dragOrder = null) }

    fun stopSelecting() = _state.update { it.copy(selecting = false, selection = emptySet(), dragOrder = null) }

    fun toggleSelected(exerciseItemId: UUID) = _state.update {
        val selection = if (exerciseItemId in it.selection) it.selection - exerciseItemId else it.selection + exerciseItemId
        it.copy(selection = selection)
    }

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

    fun dismissLimit() = _state.update { it.copy(limitReached = false) }

    /** Done (iOS `save`): a blank name becomes a unique "New Workout"; refused at the template limit. */
    fun save() {
        val current = _state.value
        if (!current.canSave) return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            val saved = templates.save(templateId, current.name, current.draft, defaultName)
            if (saved == null) {
                _state.update { it.copy(saving = false, limitReached = true) }
            } else {
                _state.update { it.copy(saving = false) }
                close.send(Unit)
            }
        }
    }
}
