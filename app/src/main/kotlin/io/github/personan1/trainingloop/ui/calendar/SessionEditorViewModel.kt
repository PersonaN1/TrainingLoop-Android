package io.github.personan1.trainingloop.ui.calendar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.Limits
import io.github.personan1.trainingloop.core.Schedule
import io.github.personan1.trainingloop.data.SessionRepository
import io.github.personan1.trainingloop.data.TemplateEntity
import io.github.personan1.trainingloop.data.TemplateRepository
import io.github.personan1.trainingloop.data.device
import java.time.DayOfWeek
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The fields of "New Session" (iOS `SessionEditorView` @State). */
data class SessionDraft(
    val templateId: UUID? = null,
    val name: String = "",
    val day: CalendarDay,
    val hasTime: Boolean = false,
    val minuteOfDay: Int = SessionViewModel.DEFAULT_MINUTE,
    /** The repeat's days of the week; empty for one session. */
    val weekdays: Set<DayOfWeek> = emptySet(),
    val weeks: Int = DEFAULT_WEEKS,
) {
    val trimmedName: String get() = name.trim()

    /** The chosen day, or the days of the repeat. */
    fun plannedDays(calendar: CoreCalendar): List<CalendarDay> =
        if (weekdays.isEmpty()) {
            listOf(day)
        } else {
            Schedule.repeatDays(day, weekdays.mapTo(HashSet()) { it.swiftWeekday }, weeks, calendar)
        }

    companion object {
        /** SPEC D26: the repeat runs 4 weeks unless changed. */
        const val DEFAULT_WEEKS = 4
    }
}

data class SessionEditorState(
    val draft: SessionDraft,
    val templates: List<TemplateEntity> = emptyList(),
    /** False until the templates are read (and the first one is picked). */
    val loaded: Boolean = false,
    val plannedDays: List<CalendarDay> = listOf(draft.day),
    val limitReached: Boolean = false,
    /** A past day with a workout: "Count it?" before closing (SPEC D26). */
    val countCandidate: CountCandidate? = null,
    val saving: Boolean = false,
) {
    data class CountCandidate(val sessionId: UUID, val workoutId: UUID, val workoutName: String)

    val canAdd: Boolean
        get() = loaded && !saving && plannedDays.isNotEmpty() && (draft.templateId != null || draft.trimmedName.isNotEmpty())
}

/**
 * "New Session" (iOS `SessionEditorView`, DESIGN V16): template or a name, date, optional time, repeat on weekdays
 * for 1–12 weeks. A repeat makes separate sessions, no series (SPEC D26).
 */
class SessionEditorViewModel(
    day: CalendarDay,
    templates: TemplateRepository,
    private val sessions: SessionRepository,
    private val calendar: () -> CoreCalendar = { CoreCalendar.device() },
    private val now: () -> Instant = Instant::now,
) : ViewModel() {
    private val mutableState = MutableStateFlow(SessionEditorState(SessionDraft(day = day)))
    val state: StateFlow<SessionEditorState> = mutableState.asStateFlow()

    private val closeChannel = Channel<Unit>(Channel.CONFLATED)

    /** One event when the editor should close. */
    val closeEvents: Flow<Unit> = closeChannel.receiveAsFlow()

    init {
        viewModelScope.launch {
            templates.observeAll().collect { list ->
                mutableState.update { state ->
                    // The first template is the likely choice; "No Template" is one tap away. Once only.
                    val draft = if (state.loaded) state.draft else state.draft.copy(templateId = list.firstOrNull()?.id)
                    state.copy(templates = list, loaded = true).withDraft(draft)
                }
            }
        }
    }

    private fun SessionEditorState.withDraft(draft: SessionDraft) = copy(draft = draft, plannedDays = draft.plannedDays(calendar()))

    private fun change(transform: (SessionDraft) -> SessionDraft) = mutableState.update { it.withDraft(transform(it.draft)) }

    fun setTemplate(id: UUID?) = change { it.copy(templateId = id) }

    fun setName(name: String) = change { it.copy(name = name.take(Limits.maxNameLength)) }

    fun setDay(day: CalendarDay) = change { it.copy(day = day) }

    fun setHasTime(on: Boolean) = change { it.copy(hasTime = on) }

    fun setMinute(minuteOfDay: Int) = change { it.copy(minuteOfDay = minuteOfDay.coerceIn(0, 24 * 60 - 1)) }

    fun toggleWeekday(weekday: DayOfWeek) = change {
        it.copy(weekdays = if (weekday in it.weekdays) it.weekdays - weekday else it.weekdays + weekday)
    }

    fun setWeeks(weeks: Int) = change { it.copy(weeks = weeks.coerceIn(1, Schedule.maxRepeatWeeks)) }

    /** "Add": refused as a whole past the session limit; one past session with a workout that day asks to count it. */
    fun save() {
        val state = mutableState.value
        if (!state.canAdd) return
        mutableState.update { it.copy(saving = true) }
        viewModelScope.launch {
            val draft = state.draft
            val template = state.templates.firstOrNull { it.id == draft.templateId }
            val result = sessions.add(
                days = state.plannedDays,
                name = draft.trimmedName,
                minuteOfDay = if (draft.hasTime) draft.minuteOfDay else null,
                template = template,
            )
            when (result) {
                SessionRepository.AddResult.LimitReached -> mutableState.update { it.copy(saving = false, limitReached = true) }
                is SessionRepository.AddResult.Added -> {
                    val created = result.sessions
                    val today = CalendarDay(now(), calendar())
                    val single = created.singleOrNull()
                    val workout = if (single != null && single.day < today) sessions.unlinkedWorkouts(single.day).firstOrNull() else null
                    if (single != null && workout != null) {
                        mutableState.update {
                            it.copy(countCandidate = SessionEditorState.CountCandidate(single.id, workout.id, workout.name))
                        }
                    } else {
                        closeChannel.trySend(Unit)
                    }
                }
            }
        }
    }

    fun dismissLimit() = mutableState.update { it.copy(limitReached = false) }

    /** "Count": the workout counts for the new session, then the editor closes. */
    fun count() {
        val candidate = mutableState.value.countCandidate ?: return
        mutableState.update { it.copy(countCandidate = null) }
        viewModelScope.launch {
            sessions.link(candidate.workoutId, candidate.sessionId)
            closeChannel.trySend(Unit)
        }
    }

    /** "Not Now": closes without counting. */
    fun notNow() {
        mutableState.update { it.copy(countCandidate = null) }
        closeChannel.trySend(Unit)
    }
}
