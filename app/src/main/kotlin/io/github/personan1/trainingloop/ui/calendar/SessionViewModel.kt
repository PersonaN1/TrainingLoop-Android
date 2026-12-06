package io.github.personan1.trainingloop.ui.calendar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.Limits
import io.github.personan1.trainingloop.core.SessionStatus
import io.github.personan1.trainingloop.data.ExerciseRepository
import io.github.personan1.trainingloop.data.SessionEntity
import io.github.personan1.trainingloop.data.SessionRepository
import io.github.personan1.trainingloop.data.TemplateEntity
import io.github.personan1.trainingloop.data.device
import io.github.personan1.trainingloop.ui.common.ExerciseLookup
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface SessionUiState {
    data object Loading : SessionUiState

    /** The session is gone (deleted here or elsewhere): the screen closes. */
    data object Gone : SessionUiState

    data class Loaded(
        val session: SessionEntity,
        val title: String,
        val status: SessionStatus,
        /** The day of the workout that counts, for "moved → Thu, 5 Dec". */
        val workoutDay: CalendarDay?,
        /** The session's template while it exists. */
        val template: TemplateEntity?,
        /** For the template picker, in the Workouts order. */
        val templates: List<TemplateEntity>,
        /** "Delete This and Following": the later open sessions like this one. */
        val following: List<SessionEntity>,
        val lookup: ExerciseLookup,
    ) : SessionUiState {
        /** The session remembers a template that doesn't exist (deleted, or not synced yet). */
        val templateMissing: Boolean get() = session.templateID != null && template == null

        /** The name field shows without a template, and is read-only while a deleted one is remembered. */
        val showsName: Boolean get() = session.templateID == null || template == null
        val nameEditable: Boolean get() = session.templateID == null
    }
}

/**
 * A session from the calendar (iOS `SessionView`, DESIGN V16): date, time and template change right here (moving
 * is changing the date); the template's exercises read-only; Start pinned at the bottom. Every change goes through
 * [SessionRepository.edit], which marks the session edited for merging copies (TECH T13).
 */
class SessionViewModel(
    private val sessionId: UUID,
    store: ScheduleStore,
    private val sessions: SessionRepository,
    exercises: ExerciseRepository,
    private val calendar: () -> CoreCalendar = { CoreCalendar.device() },
    private val now: () -> Instant = Instant::now,
    /** Emits when the day, time zone or first weekday may have changed (`DayClock.day`). */
    dayChanges: Flow<Any?> = flowOf(Unit),
) : ViewModel() {
    private val refreshes = MutableStateFlow(0)
    private val closeChannel = Channel<Unit>(Channel.CONFLATED)
    private var closing = false

    /** One event when the screen should close: after Delete, or when the session is gone. */
    val closeEvents: Flow<Unit> = closeChannel.receiveAsFlow()

    val state: StateFlow<SessionUiState> = combine(
        sessions.observe(sessionId),
        store.snapshots(combine(dayChanges, refreshes) { day, refresh -> day to refresh }, calendar, now),
        exercises.observeAll(),
    ) { session, snapshot, all ->
        if (session == null) {
            close()
            return@combine SessionUiState.Gone
        }
        SessionUiState.Loaded(
            session = session,
            title = snapshot.title(session),
            status = snapshot.status(session),
            workoutDay = snapshot.workoutDay(session),
            template = snapshot.template(session),
            templates = snapshot.templates,
            following = snapshot.following(session),
            lookup = ExerciseLookup(all),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SessionUiState.Loading)

    private fun close() {
        if (closing) return
        closing = true
        closeChannel.trySend(Unit)
    }

    /** Back on screen: today may have changed. */
    fun refresh() = refreshes.update { it + 1 }

    private fun loaded(): SessionUiState.Loaded? = state.value as? SessionUiState.Loaded

    private fun edit(change: (SessionEntity) -> SessionEntity) {
        viewModelScope.launch { sessions.edit(sessionId, change) }
    }

    /** The date: moving is changing it (iOS `session.day = …`). */
    fun setDay(day: CalendarDay) {
        viewModelScope.launch { sessions.move(sessionId, day) }
    }

    /** The Time switch: on at 18:00, off clears the time. */
    fun setHasTime(on: Boolean) = edit { it.copy(minuteOfDay = if (on) DEFAULT_MINUTE else null) }

    fun setMinute(minuteOfDay: Int) = edit { it.copy(minuteOfDay = minuteOfDay.coerceIn(0, 24 * 60 - 1)) }

    /**
     * The template picker. Without a template the session keeps the name it showed; a chosen template gives its
     * name. Choosing another one (or none) forgets a deleted template's ID (SPEC D26).
     */
    fun setTemplate(templateId: UUID?) {
        val templates = loaded()?.templates ?: return
        edit { session ->
            val current = templates.firstOrNull { it.id == session.templateID }
            val chosen = templateId?.let { id -> templates.firstOrNull { it.id == id } }
            session.copy(
                name = chosen?.name ?: current?.name ?: session.name,
                templateID = templateId,
            )
        }
    }

    /** The name of a session without a template, cut to the name limit. */
    fun setName(name: String) {
        val capped = name.take(Limits.maxNameLength)
        edit { it.copy(name = capped) }
    }

    /** "Delete Session" / "Delete This and Following": deletes, then closes the screen. Workouts stay (SPEC D26). */
    fun delete(withFollowing: Boolean) {
        val loaded = loaded() ?: return
        val ids = listOf(loaded.session.id) + if (withFollowing) loaded.following.map { it.id } else emptyList()
        viewModelScope.launch {
            sessions.delete(ids)
            close()
        }
    }

    companion object {
        /** iOS: the Time switch turns on at 18:00. */
        const val DEFAULT_MINUTE = 18 * 60
    }
}
