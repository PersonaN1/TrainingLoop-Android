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

/** What the Calendar tab shows: the month, the selected day and the schedule ([snapshot] is null until read). */
data class CalendarUiState(
    val month: CalendarDay,
    val selected: CalendarDay,
    val snapshot: ScheduleSnapshot?,
) {
    val today: CalendarDay? get() = snapshot?.today

    /** "Today" is off while today is selected in its own month. */
    val canShowToday: Boolean get() = today?.let { !(selected == it && month == it.firstOfMonth) } ?: false
}

/**
 * The Calendar tab (iOS `CalendarView`, SPEC D26, DESIGN V16): the month with one dot per day, the selected day's
 * sessions and workouts below. [calendar] and [now] are read for every snapshot, so a new day or time zone applies
 * when [dayChanges] emits, the data changes, or the screen comes back ([refresh]).
 */
class CalendarViewModel(
    store: ScheduleStore,
    private val calendar: () -> CoreCalendar = { CoreCalendar.device() },
    private val now: () -> Instant = Instant::now,
    /** Emits when the day, time zone or first weekday may have changed (`DayClock.day`). */
    dayChanges: Flow<Any?> = flowOf(Unit),
) : ViewModel() {
    private val refreshes = MutableStateFlow(0)
    private val position = MutableStateFlow(currentDay().let { it.firstOfMonth to it })

    private val ticks = combine(dayChanges, refreshes) { day, refresh -> day to refresh }

    val state: StateFlow<CalendarUiState> = combine(position, store.snapshots(ticks, calendar, now)) { (month, selected), snapshot ->
        CalendarUiState(month, selected, snapshot)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        CalendarUiState(position.value.first, position.value.second, null),
    )

    private fun currentDay() = CalendarDay(now(), calendar())

    /** Back on screen: today may have changed. */
    fun refresh() = refreshes.update { it + 1 }

    fun select(day: CalendarDay) = position.update { (month, _) -> month to day }

    /** "Today", or a day from History or the week on Workouts: selects it and shows its month. */
    fun show(day: CalendarDay) {
        refresh()
        position.value = day.firstOfMonth to day
    }

    fun showToday() = show(currentDay())

    /** ‹ › or a swipe: the selection follows, today in the current month, else the 1st. */
    fun changeMonth(by: Int) {
        val current = currentDay()
        refresh()
        position.update { (month, _) ->
            val next = month.addingMonths(by)
            next to if (current.firstOfMonth == next) current else next
        }
    }
}
