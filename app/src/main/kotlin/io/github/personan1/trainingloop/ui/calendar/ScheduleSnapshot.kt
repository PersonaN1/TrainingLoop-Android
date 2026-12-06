package io.github.personan1.trainingloop.ui.calendar

import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.DayMark
import io.github.personan1.trainingloop.core.Schedule
import io.github.personan1.trainingloop.core.ScheduledSession
import io.github.personan1.trainingloop.core.SessionStatus
import io.github.personan1.trainingloop.data.SessionEntity
import io.github.personan1.trainingloop.data.TemplateEntity
import io.github.personan1.trainingloop.data.TrainingLoopDatabase
import io.github.personan1.trainingloop.data.WorkoutEntity
import java.time.DayOfWeek
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * Sessions and finished workouts with the statuses computed from them (SPEC D26; iOS `ScheduleSnapshot` in
 * CalendarParts.swift). Built from all sessions (at most 1000) and all finished workouts, as History does.
 */
class ScheduleSnapshot(
    sessions: List<SessionEntity>,
    workouts: List<WorkoutEntity>,
    /** All templates, in the Workouts order (the template pickers). */
    val templates: List<TemplateEntity>,
    val today: CalendarDay,
    val calendar: CoreCalendar,
) {
    private val sessionsByDay: Map<CalendarDay, List<SessionEntity>> = sessions.groupBy { it.day }
    private val workoutsByDay: Map<CalendarDay, List<WorkoutEntity>>

    /** Days of the workouts counted for each session, by session ID. */
    private val linkedDays: Map<UUID, List<CalendarDay>>
    private val sessionIds: Set<UUID> = sessions.mapTo(HashSet()) { it.id }
    private val templatesById: Map<UUID, TemplateEntity> = buildMap { for (t in templates) putIfAbsent(t.id, t) }

    init {
        val finished = workouts.filter { !it.isActive }
        workoutsByDay = finished.groupBy { CalendarDay(it.startedAt, calendar) }
        val linked = HashMap<UUID, MutableList<CalendarDay>>()
        for (workout in finished) {
            val id = workout.sessionID ?: continue
            linked.getOrPut(id) { mutableListOf() } += CalendarDay(workout.startedAt, calendar)
        }
        linkedDays = linked
    }

    fun scheduled(session: SessionEntity): ScheduledSession = session.scheduled(linkedDays[session.id].orEmpty())

    fun status(session: SessionEntity): SessionStatus = scheduled(session).status(today)

    /** The day of the workout that counts, for "moved → Thu, 5 Dec". */
    fun workoutDay(session: SessionEntity): CalendarDay? = linkedDays[session.id]?.minOrNull()

    /** Sessions of the day in their order: no time first, then by time. */
    fun sessions(on: CalendarDay): List<SessionEntity> {
        val sessions = sessionsByDay[on].orEmpty()
        val byId = buildMap { for (s in sessions) putIfAbsent(s.id, s) }
        return Schedule.ordered(sessions.map(::scheduled)).mapNotNull { byId[it.id] }
    }

    /** Workouts of the day that don't count for one of its sessions: free ones and ones moved here. */
    fun otherWorkouts(on: CalendarDay): List<WorkoutEntity> {
        val own = sessionsByDay[on].orEmpty().mapTo(HashSet()) { it.id }
        return workoutsByDay[on].orEmpty()
            .filter { workout -> workout.sessionID?.let { it !in own } ?: true }
            .sortedBy { it.startedAt }
    }

    /** The session a workout counts for, when it still exists. */
    fun countsForExistingSession(workout: WorkoutEntity): Boolean = workout.sessionID?.let { it in sessionIds } ?: false

    fun mark(on: CalendarDay): DayMark? =
        Schedule.mark(sessionsByDay[on].orEmpty().map(::scheduled), hasWorkout = workoutsByDay[on].orEmpty().isNotEmpty(), today = today)

    fun template(session: SessionEntity): TemplateEntity? = session.templateID?.let { templatesById[it] }

    /** The template's current name; the session's own without one (SPEC D26). */
    fun title(session: SessionEntity): String = template(session)?.name ?: session.name

    /**
     * SessionView "Delete this and following": later sessions on the same weekday with the same template (or,
     * without one, the same name) that haven't been done (SPEC D26).
     */
    fun following(session: SessionEntity): List<SessionEntity> {
        val weekday = session.day.weekday(calendar)
        return sessionsByDay.values.flatten().filter { other ->
            other.id != session.id && other.day > session.day &&
                other.templateID == session.templateID &&
                (session.templateID != null || other.name == session.name) &&
                other.day.weekday(calendar) == weekday &&
                !status(other).isDone
        }.sortedBy { it.day }
    }

    companion object {
        /** Before anything is read: no sessions, no workouts. */
        fun empty(today: CalendarDay, calendar: CoreCalendar) = ScheduleSnapshot(emptyList(), emptyList(), emptyList(), today, calendar)
    }
}

/** The day of the week of a calendar day. */
fun CalendarDay.weekday(calendar: CoreCalendar): DayOfWeek = calendar.localDate(date(calendar)).dayOfWeek

/** The 1st of the day's month (iOS `CalendarView.firstOfMonth`). */
val CalendarDay.firstOfMonth: CalendarDay get() = CalendarDay(year, month, 1)

/** Swift `Calendar` weekday (1 = Sunday … 7 = Saturday) of a [DayOfWeek], as `Schedule.repeatDays` takes them. */
val DayOfWeek.swiftWeekday: Int get() = value % 7 + 1

/** The seven days of the week from [CoreCalendar.firstDayOfWeek], as Swift weekdays. */
fun CoreCalendar.orderedWeekdays(): List<DayOfWeek> = (0L until 7L).map { firstDayOfWeek.plus(it) }

/**
 * The month grid: null cells before the 1st, then every day of the month (iOS `MonthGrid.cells`).
 */
fun monthCells(month: CalendarDay, calendar: CoreCalendar): List<CalendarDay?> {
    val first = calendar.localDate(month.firstOfMonth.date(calendar))
    val leading = (first.dayOfWeek.value - calendar.firstDayOfWeek.value + 7) % 7
    return List(leading) { null } + (1..first.lengthOfMonth()).map { CalendarDay(month.year, month.month, it) }
}

/** The month [months] away from [month]'s, as its 1st. */
fun CalendarDay.addingMonths(months: Int): CalendarDay {
    val total = year * 12 + (month - 1) + months
    return CalendarDay(Math.floorDiv(total, 12), Math.floorMod(total, 12) + 1, 1)
}

/** The seven days of the week [weekOffset] weeks from the one with [today], from the locale's first weekday. */
fun weekDays(today: CalendarDay, weekOffset: Int, calendar: CoreCalendar): List<CalendarDay> {
    val date = calendar.localDate(today.date(calendar)).plusWeeks(weekOffset.toLong())
    val start = calendar.interval(CoreCalendar.Unit.WeekOfYear, calendar.startOf(date)).start
    val first = CalendarDay(start, calendar)
    return (0 until 7).map { first.adding(it, calendar) }
}

/** The finished workouts, sessions and templates the schedule screens observe. */
class ScheduleStore(database: TrainingLoopDatabase) {
    private val sessions = database.sessionDao()
    private val workouts = database.workoutDao()
    private val templates = database.templateDao()

    /**
     * A new snapshot whenever sessions, finished workouts or templates change, or [ticks] emits (a new day, time
     * zone or first weekday; a screen back on view). Today and the calendar are read for every snapshot, as iOS
     * builds `ScheduleSnapshot` with `CalendarDay(.now)` on every render: a workout saved after midnight moves the
     * week to the new day at once.
     */
    fun snapshots(ticks: Flow<Any?>, calendar: () -> CoreCalendar, now: () -> Instant): Flow<ScheduleSnapshot> =
        combine(sessions.observeAll(), workouts.observeFinished(), templates.observeAll(), ticks) { s, w, t, _ ->
            val current = calendar()
            ScheduleSnapshot(s, w, t, CalendarDay(now(), current), current)
        }
}
