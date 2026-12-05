package io.github.personan1.trainingloop.core

import java.time.DayOfWeek
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScheduleTest {
    private val calendar: CoreCalendar = calendar("UTC", DayOfWeek.MONDAY)

    private fun day(month: Int, day: Int) = CalendarDay(year = 2026, month = month, day = day)

    // Thursday, 10 December 2026.
    private val today: CalendarDay get() = day(12, 10)

    @Test
    fun dayKeyRoundTripsAndOrders() {
        val thursday = day(12, 10)
        assertEquals(20261210, thursday.key)
        assertEquals(thursday, CalendarDay(key = thursday.key))
        assertTrue(day(11, 30) < day(12, 1))
        assertEquals(CalendarDay(year = 2027, month = 1, day = 1), day(12, 31).adding(days = 1, calendar = calendar))
        assertEquals(thursday, CalendarDay(thursday.date(calendar), calendar))
    }

    @Test
    fun statusComesFromTheEarliestWorkout() {
        assertEquals(SessionStatus.Planned, ScheduledSession(day = today).status(today))
        assertEquals(SessionStatus.Planned, ScheduledSession(day = day(12, 11)).status(today))
        assertEquals(SessionStatus.Missed, ScheduledSession(day = day(12, 9)).status(today))
        assertEquals(SessionStatus.Conducted, ScheduledSession(day = day(12, 4), workoutDays = listOf(day(12, 4))).status(today))
        // Done the next day, or started from the future: moved.
        assertEquals(SessionStatus.Moved, ScheduledSession(day = day(12, 4), workoutDays = listOf(day(12, 5))).status(today))
        assertEquals(SessionStatus.Moved, ScheduledSession(day = day(12, 11), workoutDays = listOf(today)).status(today))
        // Two workouts (two devices): the earliest decides.
        assertEquals(
            SessionStatus.Conducted,
            ScheduledSession(day = day(12, 4), workoutDays = listOf(day(12, 6), day(12, 4))).status(today),
        )
    }

    @Test
    fun untimedSessionsComeFirstInTheOrderAdded() {
        val base = date(0)
        val evening = ScheduledSession(day = today, minuteOfDay = 18 * 60, createdAt = base)
        val morning = ScheduledSession(day = today, minuteOfDay = 7 * 60, createdAt = base.plusSeconds(3))
        val first = ScheduledSession(day = today, createdAt = base.plusSeconds(1))
        val second = ScheduledSession(day = today, createdAt = base.plusSeconds(2))
        assertEquals(
            listOf(first.id, second.id, morning.id, evening.id),
            Schedule.ordered(listOf(evening, second, morning, first)).map { it.id },
        )
    }

    @Test
    fun dayMarks() {
        val done = ScheduledSession(day = day(12, 7), workoutDays = listOf(day(12, 7)))
        val missed = ScheduledSession(day = day(12, 7))
        val moved = ScheduledSession(day = day(12, 4), workoutDays = listOf(day(12, 5)))
        assertNull(Schedule.mark(emptyList(), hasWorkout = false, today = today))
        assertEquals(DayMark.Done, Schedule.mark(emptyList(), hasWorkout = true, today = today))
        assertEquals(DayMark.Done, Schedule.mark(listOf(done), hasWorkout = true, today = today))
        assertEquals(DayMark.Partial, Schedule.mark(listOf(done, missed), hasWorkout = true, today = today))
        assertEquals(DayMark.Partial, Schedule.mark(listOf(moved), hasWorkout = false, today = today))
        assertEquals(DayMark.Missed, Schedule.mark(listOf(missed), hasWorkout = false, today = today))
        // Trained without starting from the calendar: not a plain miss.
        assertEquals(DayMark.Partial, Schedule.mark(listOf(missed), hasWorkout = true, today = today))
        // Today keeps its ring while anything is left, even after one session is done.
        val todayDone = ScheduledSession(day = today, workoutDays = listOf(today))
        assertEquals(
            DayMark.Planned,
            Schedule.mark(listOf(todayDone, ScheduledSession(day = today)), hasWorkout = true, today = today),
        )
        assertEquals(DayMark.Done, Schedule.mark(listOf(todayDone), hasWorkout = true, today = today))
    }

    @Test
    fun templateStartCountsForTodaysFirstOpenSession() {
        val legs = uuid()
        val base = date(0)
        val done = ScheduledSession(day = today, templateID = legs, createdAt = base, workoutDays = listOf(today))
        val evening = ScheduledSession(day = today, minuteOfDay = 18 * 60, templateID = legs, createdAt = base)
        val morning = ScheduledSession(day = today, minuteOfDay = 9 * 60, templateID = legs, createdAt = base)
        val tomorrow = ScheduledSession(day = day(12, 11), templateID = legs)
        val other = ScheduledSession(day = today, templateID = uuid())
        val sessions = listOf(done, evening, morning, tomorrow, other)
        assertEquals(morning.id, Schedule.session(forTemplate = legs, among = sessions, today = today)?.id)
        assertNull(Schedule.session(forTemplate = uuid(), among = sessions, today = today))
    }

    @Test
    fun linkCandidatesAreOpenSessionsWithinAWeek() {
        val open = ScheduledSession(day = day(12, 4))
        val done = ScheduledSession(day = day(12, 5), workoutDays = listOf(day(12, 5)))
        val far = ScheduledSession(day = day(11, 20))
        val later = ScheduledSession(day = day(12, 12))
        val result = Schedule.linkCandidates(day(12, 5), among = listOf(later, far, done, open), calendar = calendar)
        assertEquals(listOf(open.id, later.id), result.map { it.id })
    }

    @Test
    fun repeatMakesSeparateDaysOnChosenWeekdays() {
        // Mondays and Thursdays from Monday, 14 December, for 4 weeks: 8 sessions up to 7 January.
        val days = Schedule.repeatDays(day(12, 14), weekdays = setOf(2, 5), weeks = 4, calendar = calendar)
        assertEquals(8, days.size)
        assertEquals(day(12, 14), days.first())
        assertEquals(CalendarDay(year = 2027, month = 1, day = 7), days.last())
        assertEquals(
            Schedule.maxRepeatWeeks,
            Schedule.repeatDays(day(12, 14), weekdays = setOf(2), weeks = 50, calendar = calendar).size,
        )
    }

    @Test
    fun oldActiveWorkoutFilesStillDecode() {
        val workout = ActiveWorkout(name = "Legs", startedAt = date(0))
        val json = CoreJson.parseToJsonElement(CoreJson.encodeToString(ActiveWorkout.serializer(), workout)).jsonObject
        val old = JsonObject(json - "sessionID")
        val decoded = CoreJson.decodeFromString(ActiveWorkout.serializer(), old.toString())
        assertNull(decoded.sessionID)
    }
}
