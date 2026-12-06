package io.github.personan1.trainingloop.ui.calendar

import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.DayMark
import io.github.personan1.trainingloop.core.SessionStatus
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.data.SessionEntity
import io.github.personan1.trainingloop.data.TemplateEntity
import io.github.personan1.trainingloop.data.WorkoutEntity
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The calendar's computed view of sessions and workouts (iOS `ScheduleSnapshot`) and the grid helpers. */
class ScheduleSnapshotTest {
    private val calendar = CoreCalendar(ZoneOffset.UTC, DayOfWeek.MONDAY)

    /** Tuesday 15 December 2026. */
    private val today = CalendarDay(2026, 12, 15)
    private val created: Instant = Instant.parse("2026-12-01T10:00:00Z")

    private fun day(n: Int) = CalendarDay(2026, 12, n)

    private fun at(n: Int, hour: Int = 18): Instant = ZonedDateTime.of(2026, 12, n, hour, 0, 0, 0, ZoneOffset.UTC).toInstant()

    private fun session(
        day: CalendarDay,
        name: String = "Legs",
        template: TemplateEntity? = null,
        minute: Int? = null,
        createdAt: Instant = created,
        templateId: UUID? = template?.id,
    ) = SessionEntity.create(day, template?.name ?: name, minute, templateId, now = createdAt)

    private fun workout(day: Int, session: SessionEntity? = null, name: String = "Workout", hour: Int = 18) = WorkoutEntity(
        name = name,
        startedAt = at(day, hour),
        endedAt = at(day, hour).plusSeconds(1800),
        sessionID = session?.id,
    )

    private fun template(name: String) = TemplateEntity.create(name, TemplateDefinition(), sortIndex = 0)

    private fun snapshot(
        sessions: List<SessionEntity>,
        workouts: List<WorkoutEntity> = emptyList(),
        templates: List<TemplateEntity> = emptyList(),
    ) = ScheduleSnapshot(sessions, workouts, templates, today, calendar)

    @Test
    fun statusesComeFromTheLinkedWorkouts() {
        val conducted = session(day(10))
        val moved = session(day(11))
        val missed = session(day(12))
        val planned = session(day(16))
        val s = snapshot(
            listOf(conducted, moved, missed, planned),
            listOf(workout(10, conducted), workout(13, moved)),
        )
        assertEquals(SessionStatus.Conducted, s.status(conducted))
        assertEquals(SessionStatus.Moved, s.status(moved))
        assertEquals(day(13), s.workoutDay(moved))
        assertEquals(SessionStatus.Missed, s.status(missed))
        assertEquals(SessionStatus.Planned, s.status(planned))
    }

    @Test
    fun theEarliestWorkoutCounts() {
        val legs = session(day(10))
        val s = snapshot(listOf(legs), listOf(workout(12, legs), workout(10, legs)))
        assertEquals(SessionStatus.Conducted, s.status(legs))
        assertEquals(day(10), s.workoutDay(legs))
    }

    @Test
    fun runningWorkoutsDontCount() {
        val legs = session(day(10))
        val running = workout(10, legs).copy(isActive = true, endedAt = null)
        val s = snapshot(listOf(legs), listOf(running))
        assertEquals(SessionStatus.Missed, s.status(legs))
        assertEquals(DayMark.Missed, s.mark(day(10)))
    }

    @Test
    fun sessionsOfADayWithoutTimeFirstThenByTime() {
        val evening = session(day(15), "Evening", minute = 19 * 60)
        val morning = session(day(15), "Morning", minute = 7 * 60)
        val second = session(day(15), "Second", createdAt = created.plusSeconds(60))
        val first = session(day(15), "First")
        val s = snapshot(listOf(evening, morning, second, first))
        assertEquals(listOf("First", "Second", "Morning", "Evening"), s.sessions(day(15)).map { it.name })
    }

    @Test
    fun otherWorkoutsAreFreeOnesAndOnesMovedHere() {
        val today15 = session(day(15))
        val moved = session(day(14))
        val counted = workout(15, today15, "Counted", hour = 9)
        val movedHere = workout(15, moved, "Moved here", hour = 12)
        val free = workout(15, null, "Free", hour = 8)
        val s = snapshot(listOf(today15, moved), listOf(counted, movedHere, free))
        assertEquals(listOf("Free", "Moved here"), s.otherWorkouts(day(15)).map { it.name })
        assertTrue(s.countsForExistingSession(movedHere))
        assertFalse(s.countsForExistingSession(free))
        // A session deleted later: its workout is just a workout without a session.
        val orphan = workout(15, session(day(1)), "Orphan")
        assertFalse(snapshot(listOf(today15), listOf(orphan)).countsForExistingSession(orphan))
    }

    @Test
    fun marksFollowTheScheduleRules() {
        val done = session(day(10))
        val partA = session(day(11))
        val partB = session(day(11))
        val missed = session(day(12))
        val todayOpen = session(day(15))
        val s = snapshot(
            listOf(done, partA, partB, missed, todayOpen),
            listOf(workout(10, done), workout(11, partA), workout(13)),
        )
        assertEquals(DayMark.Done, s.mark(day(10)))
        assertEquals(DayMark.Partial, s.mark(day(11)))
        assertEquals(DayMark.Missed, s.mark(day(12)))
        assertEquals(DayMark.Done, s.mark(day(13)), "a workout on a day without sessions")
        assertEquals(DayMark.Planned, s.mark(day(15)), "today keeps its ring")
        assertNull(s.mark(day(20)))
    }

    @Test
    fun titleIsTheTemplatesCurrentNameOrTheSessionsOwn() {
        val push = template("Push")
        val withTemplate = session(day(15), template = push).copy(name = "Old name")
        val deleted = session(day(15), "Legs", templateId = UUID.randomUUID())
        val free = session(day(15), "Swimming")
        val s = snapshot(listOf(withTemplate, deleted, free), templates = listOf(push))
        assertEquals("Push", s.title(withTemplate))
        assertEquals("Legs", s.title(deleted))
        assertNull(s.template(deleted))
        assertEquals("Swimming", s.title(free))
        assertEquals(listOf(push), s.templates)
    }

    @Test
    fun followingAreLaterOpenSessionsOnTheSameWeekdayWithTheSameTemplate() {
        val push = template("Push")
        val pull = template("Pull")
        val first = session(day(15), template = push)
        val nextWeek = session(day(22), template = push)
        val twoWeeks = session(day(29), template = push)
        val otherDay = session(day(16), template = push)
        val otherTemplate = session(day(22), template = pull)
        val earlier = session(day(8), template = push)
        val doneEarly = session(day(29), template = push)
        val s = snapshot(
            listOf(first, nextWeek, twoWeeks, otherDay, otherTemplate, earlier, doneEarly),
            listOf(workout(14, doneEarly)),
            listOf(push, pull),
        )
        assertEquals(setOf(nextWeek.id, twoWeeks.id), s.following(first).map { it.id }.toSet())
        assertEquals(listOf(day(22), day(29)), s.following(first).map { it.day })
    }

    @Test
    fun followingWithoutATemplateMatchesTheName() {
        val swim = session(day(15), "Swimming")
        val nextSwim = session(day(22), "Swimming")
        val run = session(day(22), "Running")
        val s = snapshot(listOf(swim, nextSwim, run))
        assertEquals(listOf(nextSwim.id), s.following(swim).map { it.id })
    }

    @Test
    fun monthCellsStartOnTheFirstWeekday() {
        // 1 December 2026 is a Tuesday.
        val monday = monthCells(day(1), calendar)
        assertEquals(1, monday.takeWhile { it == null }.size)
        assertEquals(31, monday.filterNotNull().size)
        val sunday = monthCells(day(1), CoreCalendar(ZoneOffset.UTC, DayOfWeek.SUNDAY))
        assertEquals(2, sunday.takeWhile { it == null }.size)
        assertEquals(28, monthCells(CalendarDay(2026, 2, 10), calendar).filterNotNull().size)
    }

    @Test
    fun monthsRollOverTheYear() {
        assertEquals(CalendarDay(2027, 1, 1), day(15).addingMonths(1))
        assertEquals(CalendarDay(2026, 11, 1), day(15).addingMonths(-1))
        assertEquals(CalendarDay(2025, 12, 1), CalendarDay(2026, 1, 31).addingMonths(-1))
        assertEquals(day(1), day(31).firstOfMonth)
    }

    @Test
    fun weekDaysStartOnTheLocalesFirstWeekday() {
        assertEquals((14..20).map(::day), weekDays(today, 0, calendar))
        assertEquals((21..27).map(::day), weekDays(today, 1, calendar))
        assertEquals((13..19).map(::day), weekDays(today, 0, CoreCalendar(ZoneOffset.UTC, DayOfWeek.SUNDAY)))
        assertEquals(CalendarDay(2027, 1, 4), weekDays(today, 3, calendar).first())
    }

    @Test
    fun weekdaysInOrderAndSwiftNumbers() {
        assertEquals(DayOfWeek.MONDAY, calendar.orderedWeekdays().first())
        assertEquals(DayOfWeek.SUNDAY, CoreCalendar(ZoneOffset.UTC, DayOfWeek.SUNDAY).orderedWeekdays().first())
        assertEquals(1, DayOfWeek.SUNDAY.swiftWeekday)
        assertEquals(2, DayOfWeek.MONDAY.swiftWeekday)
        assertEquals(7, DayOfWeek.SATURDAY.swiftWeekday)
        assertEquals(DayOfWeek.TUESDAY, today.weekday(calendar))
    }

    @Test
    fun startOnAnotherDayAsksFirstUnlessAWorkoutRuns() {
        assertFalse(needsMoveConfirmation(today, today, workoutRunning = false))
        assertTrue(needsMoveConfirmation(day(16), today, workoutRunning = false))
        assertTrue(needsMoveConfirmation(day(12), today, workoutRunning = false))
        assertFalse(needsMoveConfirmation(day(16), today, workoutRunning = true))
    }

    @Test
    fun draftPlansOneDayOrTheRepeat() {
        val single = SessionDraft(day = today)
        assertEquals(listOf(today), single.plannedDays(calendar))
        val repeat = single.copy(weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY), weeks = 2)
        assertEquals(listOf(day(17), day(21), day(24), day(28)), repeat.plannedDays(calendar))
        assertEquals(" Legs ".trim(), SessionDraft(day = today, name = " Legs ").trimmedName)
    }
}
