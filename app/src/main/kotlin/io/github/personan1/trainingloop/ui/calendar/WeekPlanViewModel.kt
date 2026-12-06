package io.github.personan1.trainingloop.ui.calendar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.data.device
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/** The week shown on Workouts: [days] from the locale's first weekday; [snapshot] is null until read. */
data class WeekPlanState(
    val weekOffset: Int,
    val today: CalendarDay,
    val days: List<CalendarDay>,
    val snapshot: ScheduleSnapshot?,
) {
    /** The month most of the week is in. */
    val month: CalendarDay get() = if (days.size == 7) days[3] else today

    /** Where "Calendar" goes: today in this week, else the shown week's first day. */
    val calendarTarget: CalendarDay get() = if (weekOffset == 0) today else days.firstOrNull() ?: today
}

/**
 * The week strip at the top of Workouts (iOS `WeekPlanSection`, DESIGN V16), swiped by weeks. Today is read with
 * every snapshot ([ScheduleStore.snapshots]): a workout finished after midnight, a new day ([dayChanges]) or the
 * screen coming back ([refresh]) moves the strip to the new week.
 */
class WeekPlanViewModel(
    store: ScheduleStore,
    private val calendar: () -> CoreCalendar = { CoreCalendar.device() },
    private val now: () -> Instant = Instant::now,
    /** Emits when the day, time zone or first weekday may have changed (`DayClock.day`). */
    dayChanges: Flow<Any?> = flowOf(Unit),
) : ViewModel() {
    private val refreshes = MutableStateFlow(0)
    private val weekOffset = MutableStateFlow(0)

    private fun currentDay() = CalendarDay(now(), calendar())

    private fun state(offset: Int, day: CalendarDay, calendar: CoreCalendar, snapshot: ScheduleSnapshot?) =
        WeekPlanState(offset, day, weekDays(day, offset, calendar), snapshot)

    private val ticks = combine(dayChanges, refreshes) { day, refresh -> day to refresh }

    val state: StateFlow<WeekPlanState> = combine(weekOffset, store.snapshots(ticks, calendar, now)) { offset, snapshot ->
        state(offset, snapshot.today, snapshot.calendar, snapshot)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), state(0, currentDay(), calendar(), null))

    /** Back on screen: today may have changed. */
    fun refresh() = refreshes.update { it + 1 }

    fun nextWeek() = weekOffset.update { it + 1 }

    fun previousWeek() = weekOffset.update { it - 1 }
}
