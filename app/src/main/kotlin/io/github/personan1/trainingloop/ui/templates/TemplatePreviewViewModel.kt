package io.github.personan1.trainingloop.ui.templates

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.data.AppSettingsValues
import io.github.personan1.trainingloop.data.ExerciseRepository
import io.github.personan1.trainingloop.data.TemplateRepository
import io.github.personan1.trainingloop.ui.common.ExerciseLookup
import java.util.UUID
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
sealed interface TemplatePreviewState {
    data object Loading : TemplatePreviewState

    data class Loaded(
        val template: TemplateCardItem,
        val lookup: ExerciseLookup,
        val unit: WeightUnit,
        /** Sessions that plan the template, for the delete message (D26); read when Delete is tapped. */
        val pendingDelete: PendingTemplateDelete? = null,
        val limitReached: Boolean = false,
    ) : TemplatePreviewState
}

/** A template read-only (iOS `TemplatePreviewView`, DESIGN V6): duplicate, share, delete. */
class TemplatePreviewViewModel(
    private val templateId: UUID,
    private val templates: TemplateRepository,
    exercises: ExerciseRepository,
    settings: Flow<AppSettingsValues>,
) : ViewModel() {
    private val pendingDelete = MutableStateFlow<PendingTemplateDelete?>(null)
    private val limitReached = MutableStateFlow(false)
    private val close = Channel<Unit>(Channel.CONFLATED)
    private var closed = false

    /** Emits once when the screen should close: the template was deleted (here or elsewhere). */
    val closeEvents: Flow<Unit> = close.receiveAsFlow()

    /** The last loaded template stays on screen while it is being deleted. */
    private var last: TemplateCardItem? = null

    val state: StateFlow<TemplatePreviewState> = combine(
        templates.observe(templateId),
        exercises.observeAll().map(::ExerciseLookup),
        settings.map { it.weightUnit },
        pendingDelete,
        limitReached,
    ) { entity, lookup, unit, pending, limit ->
        val item = entity?.let(::TemplateCardItem)
        if (item == null) closeOnce() else last = item
        val shown = item ?: last
        if (shown == null) {
            TemplatePreviewState.Loading
        } else {
            TemplatePreviewState.Loaded(shown, lookup, unit, pending, limit)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), TemplatePreviewState.Loading)

    fun duplicate() {
        viewModelScope.launch {
            if (templates.duplicate(templateId) == null) limitReached.value = true
        }
    }

    fun dismissLimit() {
        limitReached.value = false
    }

    fun requestDelete() {
        viewModelScope.launch { pendingDelete.value = PendingTemplateDelete(templateId, templates.sessionCount(templateId)) }
    }

    fun cancelDelete() {
        pendingDelete.value = null
    }

    /** History stays; sessions that plan it keep its name (D16, D26). The screen closes afterwards. */
    fun confirmDelete() {
        pendingDelete.value = null
        viewModelScope.launch {
            templates.delete(listOf(templateId))
            closeOnce()
        }
    }

    private fun closeOnce() {
        if (closed) return
        closed = true
        close.trySend(Unit)
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
