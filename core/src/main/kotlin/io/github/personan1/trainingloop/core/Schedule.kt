package io.github.personan1.trainingloop.core

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlinx.serialization.Serializable

/**
 * A calendar date without a time or time zone: the day a session is planned for (SPEC D26). Sessions keep
 * their day when the user travels, unlike an [Instant] at midnight.
 */
@Serializable
data class CalendarDay(val year: Int, val month: Int, val day: Int) : Comparable<CalendarDay> {
    constructor(date: Instant, calendar: CoreCalendar) : this(calendar.localDate(date))

    private constructor(date: LocalDate) : this(date.year, date.monthValue, date.dayOfMonth)

    /** Stored form: `yyyymmdd`, ordered like the days themselves, so a month is one range query. */
    constructor(key: Int) : this(year = key / 10_000, month = key / 100 % 100, day = key % 100)

    val key: Int get() = year * 10_000 + month * 100 + day

    /** Start of the day in [calendar]'s time zone. */
    fun date(calendar: CoreCalendar): Instant {
        // Lenient like Foundation's `date(from:)`: month 13 or day 32 roll over.
        val date = try {
            LocalDate.of(year, 1, 1).plusMonths(month - 1L).plusDays(day - 1L)
        } catch (_: DateTimeException) {
            return Instant.MIN
        }
        return calendar.startOf(date)
    }

    fun adding(days: Int, calendar: CoreCalendar): CalendarDay {
        val start = date(calendar)
        if (start == Instant.MIN) return this
        return CalendarDay(calendar.localDate(start).plusDays(days.toLong()))
    }

    override fun compareTo(other: CalendarDay): Int = key.compareTo(other.key)
}

/** Where a session stands; computed, never stored (SPEC D26). */
enum class SessionStatus {
    /** Today or later, no workout yet. */
    Planned,

    /** A workout started from it was saved on its day. */
    Conducted,

    /** A workout started from it was saved on another day, earlier or later. */
    Moved,

    /** Its day has passed without a workout. */
    Missed,
    ;

    val isDone: Boolean get() = this == Conducted || this == Moved
}

/** The one dot of a day in the calendar (DESIGN V16). */
enum class DayMark {
    /** Green: every session conducted, or a workout on a day without sessions. */
    Done,

    /** Amber: some sessions conducted and some not, or a session moved. */
    Partial,

    /** Red: the day has passed and none of its sessions was done. */
    Missed,

    /** Teal ring: sessions still ahead. */
    Planned,
}

/** The fields of a session the schedule rules need. */
data class ScheduledSession(
    val id: UUID = UUID.randomUUID(),
    val day: CalendarDay,
    /** Minutes since midnight; null when no time is set. */
    val minuteOfDay: Int? = null,
    val templateID: UUID? = null,
    val createdAt: Instant = Instant.now(),
    /** Days of the saved workouts started from it (or linked to it later). */
    val workoutDays: List<CalendarDay> = emptyList(),
) {
    /** Counted by the earliest workout, so a second one on another device changes nothing. */
    fun status(today: CalendarDay): SessionStatus {
        val first = workoutDays.minOrNull()
        if (first != null) return if (first == day) SessionStatus.Conducted else SessionStatus.Moved
        return if (day < today) SessionStatus.Missed else SessionStatus.Planned
    }
}

/** Rules of the calendar (SPEC D26, DESIGN V16). */
object Schedule {
    /** Order within a day: sessions without a time first, in the order they were added; then by time. */
    fun ordered(sessions: List<ScheduledSession>): List<ScheduledSession> =
        sessions.sortedWith { a, b ->
            val x = a.minuteOfDay
            val y = b.minuteOfDay
            when {
                x == null && y != null -> -1
                x != null && y == null -> 1
                x != null && y != null && x != y -> x.compareTo(y)
                else -> a.createdAt.compareTo(b.createdAt)
            }
        }

    /**
     * The dot of one day. [hasWorkout]: any workout was saved that day, whether or not it counts for a
     * session. Amber and red only appear once nothing is planned: today keeps its ring until the end.
     */
    fun mark(sessions: List<ScheduledSession>, hasWorkout: Boolean, today: CalendarDay): DayMark? {
        if (sessions.isEmpty()) return if (hasWorkout) DayMark.Done else null
        val statuses = sessions.map { it.status(today) }
        if (SessionStatus.Planned in statuses) return DayMark.Planned
        if (statuses.all { it == SessionStatus.Conducted }) return DayMark.Done
        // Trained, but not what was planned (or forgot to start from the calendar): not a plain miss.
        if (statuses.none { it.isDone }) return if (hasWorkout) DayMark.Partial else DayMark.Missed
        return DayMark.Partial
    }

    /**
     * The session a template started outside the calendar counts for: today's first open session with
     * the same template, matched by ID (SPEC D26).
     */
    fun session(forTemplate: UUID, among: List<ScheduledSession>, today: CalendarDay): ScheduledSession? =
        ordered(among.filter { it.day == today && it.templateID == forTemplate && it.workoutDays.isEmpty() })
            .firstOrNull()

    /** Sessions a saved workout can be linked to by hand: not yet done, within a week of the workout. */
    fun linkCandidates(workoutDay: CalendarDay, among: List<ScheduledSession>, calendar: CoreCalendar): List<ScheduledSession> {
        val from = workoutDay.adding(days = -7, calendar = calendar)
        val to = workoutDay.adding(days = 7, calendar = calendar)
        val open = among.filter { it.workoutDays.isEmpty() && it.day >= from && it.day <= to }
        return open.groupBy { it.day }.entries.sortedBy { it.key }.flatMap { ordered(it.value) }
    }

    const val maxRepeatWeeks = 12

    /**
     * Repeat without a series: the days from [start] over [weeks] weeks that fall on [weekdays]
     * (1 = Sunday … 7 = Saturday, as in Swift `Calendar`). Each becomes a separate session.
     */
    fun repeatDays(start: CalendarDay, weekdays: Set<Int>, weeks: Int, calendar: CoreCalendar): List<CalendarDay> {
        val count = minOf(maxOf(weeks, 1), maxRepeatWeeks) * 7
        return (0 until count).mapNotNull { offset ->
            val day = start.adding(days = offset, calendar = calendar)
            val weekday = calendar.localDate(day.date(calendar)).dayOfWeek.value % 7 + 1
            if (weekday in weekdays) day else null
        }
    }

    /** Limit like the template limit of D8. */
    const val maxSessions = 1000
}
