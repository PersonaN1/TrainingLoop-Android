package io.github.personan1.trainingloop.ui.templates

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.personan1.trainingloop.core.Limits
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.data.ExerciseRepository
import io.github.personan1.trainingloop.data.TemplateEntity
import io.github.personan1.trainingloop.data.TemplateRepository
import io.github.personan1.trainingloop.ui.common.ExerciseLookup
import io.github.personan1.trainingloop.ui.common.ListSelection
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A template ready for its card; the definition is decoded once, not on every recomposition. */
@Immutable
data class TemplateCardItem(
    val id: UUID,
    val name: String,
    val definition: TemplateDefinition,
    val lastPerformedAt: Instant?,
) {
    constructor(entity: TemplateEntity) : this(entity.id, entity.name, entity.definition, entity.lastPerformedAt)
}

/** "Delete this template?" for one template, with the number of sessions that plan it (D26). */
@Immutable
data class PendingTemplateDelete(val id: UUID, val sessionCount: Int)

@Immutable
data class TemplateListUiState(
    /** Null until the first load (and the launch seeding of the examples, SPEC D18). */
    val templates: List<TemplateCardItem>? = null,
    val lookup: ExerciseLookup = ExerciseLookup.Empty,
    val selection: ListSelection<UUID> = ListSelection(),
    val pendingDelete: PendingTemplateDelete? = null,
    val limitReached: Boolean = false,
)

/**
 * The Workouts tab (iOS `TemplateListView`): cards, select mode with bulk delete and reorder, duplicate, the
 * template limit (SPEC D8). [awaitReady] waits for the launch seeding, so the examples appear without an
 * empty state flashing first.
 */
class TemplateListViewModel(
    private val templates: TemplateRepository,
    exercises: ExerciseRepository,
    private val awaitReady: suspend () -> Unit = {},
) : ViewModel() {
    private val selection = MutableStateFlow(ListSelection<UUID>())
    private val pendingDelete = MutableStateFlow<PendingTemplateDelete?>(null)
    private val limitReached = MutableStateFlow(false)

    /** Order shown while dragging and until the database reports it; null shows the stored order. */
    private val dragOrder = MutableStateFlow<List<UUID>?>(null)
    private var storedIds: List<UUID> = emptyList()
    private var dragging = false

    private val stored = flow {
        awaitReady()
        emitAll(templates.observeAll())
    }.map { list -> list.map(::TemplateCardItem) }

    private val lookup = exercises.observeAll().map(::ExerciseLookup)

    private val ui = combine(selection, pendingDelete, limitReached, dragOrder) { selection, pending, limit, order ->
        UiParts(selection, pending, limit, order)
    }

    val state: StateFlow<TemplateListUiState> = combine(stored, lookup, ui) { list, lookup, parts ->
        storedIds = list.map { it.id }
        val order = parts.order
        // The stored order caught up with the dragged one: stop overriding it.
        if (order != null && order == storedIds && !dragging) dragOrder.value = null
        TemplateListUiState(
            templates = list.inOrder(order),
            lookup = lookup,
            selection = if (parts.selection.active) parts.selection.retain(storedIds) else parts.selection,
            pendingDelete = parts.pending,
            limitReached = parts.limitReached,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), TemplateListUiState())

    private data class UiParts(
        val selection: ListSelection<UUID>,
        val pending: PendingTemplateDelete?,
        val limitReached: Boolean,
        val order: List<UUID>?,
    )

    // ---- Selection (iOS selectionToolbar) ----

    fun startSelecting() = selection.update { it.start() }

    fun finishSelecting() = selection.update { it.finish() }

    fun toggleSelected(id: UUID) = selection.update { it.toggle(id) }

    fun toggleAll() = selection.update { it.toggleAll(storedIds) }

    fun deleteSelected() {
        val ids = selection.value.selected
        val before = storedIds
        viewModelScope.launch {
            templates.delete(ids)
            selection.update { it.afterDelete(ids, before) }
        }
    }

    // ---- One template ----

    /** The swipe / menu "Delete": asks first, naming the sessions that plan it (D26). */
    fun requestDelete(id: UUID) {
        viewModelScope.launch {
            pendingDelete.value = PendingTemplateDelete(id, templates.sessionCount(id))
        }
    }

    fun cancelDelete() {
        pendingDelete.value = null
    }

    fun confirmDelete() {
        val pending = pendingDelete.value ?: return
        pendingDelete.value = null
        viewModelScope.launch { templates.delete(listOf(pending.id)) }
    }

    fun duplicate(id: UUID) {
        viewModelScope.launch {
            if (templates.duplicate(id) == null && templates.get(id) != null) limitReached.value = true
        }
    }

    /** "+" or "New Template": refused at the limit without opening the editor. Returns whether it may open. */
    fun canAddTemplate(): Boolean {
        if (storedIds.size < Limits.maxTemplates) return true
        limitReached.value = true
        return false
    }

    fun dismissLimit() {
        limitReached.value = false
    }

    // ---- Reorder (select mode) ----

    /** Moves [id] to the place of [targetId] while dragging. */
    fun move(id: UUID, targetId: UUID) {
        dragging = true
        val current = dragOrder.value ?: storedIds
        val from = current.indexOf(id)
        val to = current.indexOf(targetId)
        if (from < 0 || to < 0) return
        dragOrder.value = current.moved(from, to)
    }

    /** "Move up" / "Move down" for TalkBack. */
    fun moveBy(id: UUID, offset: Int) {
        val current = dragOrder.value ?: storedIds
        val from = current.indexOf(id)
        val to = from + offset
        if (from < 0 || to !in current.indices) return
        dragOrder.value = current.moved(from, to)
        saveOrder()
    }

    /** Drag ended: stores the new order. */
    fun saveOrder() {
        dragging = false
        val order = dragOrder.value ?: return
        if (order == storedIds) {
            dragOrder.value = null
        } else {
            viewModelScope.launch { templates.reorder(order) }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

private fun <T> List<T>.moved(from: Int, to: Int): List<T> = toMutableList().also { it.add(to, it.removeAt(from)) }

private fun List<TemplateCardItem>.inOrder(order: List<UUID>?): List<TemplateCardItem> {
    if (order == null) return this
    val byId = associateBy { it.id }
    val ordered = order.mapNotNull { byId[it] }
    // Templates added meanwhile (another screen) go at the end.
    return ordered + filter { it.id !in order }
}
