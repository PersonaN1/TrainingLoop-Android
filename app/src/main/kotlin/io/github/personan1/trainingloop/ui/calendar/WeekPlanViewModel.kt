package io.github.personan1.trainingloop.ui.calendar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.CoreCalendar
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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

/** The week strip at the top of Workouts (iOS `WeekPlanSection`, DESIGN V16), swiped by weeks. */
class WeekPlanViewModel(
    store: ScheduleStore,
    private val calendar: () -> CoreCalendar = { CoreCalendar.current() },
    private val now: () -> Instant = Instant::now,
) : ViewModel() {
    private val today = MutableStateFlow(currentDay())
    private val weekOffset = MutableStateFlow(0)

    private fun currentDay() = CalendarDay(now(), calendar())

    private fun state(offset: Int, day: CalendarDay, snapshot: ScheduleSnapshot?) =
        WeekPlanState(offset, day, weekDays(day, offset, calendar()), snapshot)

    val state: StateFlow<WeekPlanState> = combine(weekOffset, today, store.snapshots(today, calendar)) { offset, day, snapshot ->
        state(offset, day, snapshot)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), state(0, today.value, null))

    /** Back on screen: today may have changed. */
    fun refresh() {
        today.value = currentDay()
    }

    fun nextWeek() = weekOffset.update { it + 1 }

    fun previousWeek() = weekOffset.update { it - 1 }
}
