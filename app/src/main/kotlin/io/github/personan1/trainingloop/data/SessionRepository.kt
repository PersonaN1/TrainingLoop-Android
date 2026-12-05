package io.github.personan1.trainingloop.data

import androidx.room.withTransaction
import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.Schedule
import io.github.personan1.trainingloop.core.cappedName
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.Flow

/**
 * Calendar sessions (SPEC D26): port of the iOS `Session` extensions on `ModelContext` (Session.swift) plus the
 * data work of the session editor, the calendar and the record screen. A session's status is never stored:
 * it comes from the workouts linked to it through the :core [Schedule] rules.
 *
 * [calendar] and [now] are read on every call, so a changed time zone applies at once.
 */
class SessionRepository(
    private val database: TrainingLoopDatabase,
    private val calendar: () -> CoreCalendar = { CoreCalendar.current() },
    private val now: () -> Instant = Instant::now,
    private val maxSessions: Int = Schedule.maxSessions,
) {
    private val dao = database.sessionDao()
    private val workouts = database.workoutDao()

    /** Outcome of [add]. */
    sealed interface AddResult {
        data class Added(val sessions: List<SessionEntity>) : AddResult

        /** More than [Schedule.maxSessions] would be kept: nothing was added (SessionEditorView "limitReached"). */
        data object LimitReached : AddResult
    }

    // ---- Reads ----

    fun observeAll(): Flow<List<SessionEntity>> = dao.observeAll()

    /** Sessions of the days `from…to`, inclusive (a calendar month). */
    fun observeBetween(from: CalendarDay, to: CalendarDay): Flow<List<SessionEntity>> = dao.observeBetween(from.key, to.key)

    fun observe(id: UUID): Flow<SessionEntity?> = dao.observe(id)

    suspend fun get(id: UUID): SessionEntity? = dao.get(id)

    /** iOS `sessions(from:to:)`: the days `from…to`, inclusive. */
    suspend fun sessions(from: CalendarDay, to: CalendarDay): List<SessionEntity> = dao.between(from.key, to.key)

    /** iOS `sessionCount()`. */
    suspend fun count(): Int = dao.count()

    /** iOS `sessionCount(template:)`: sessions that plan this template ("Delete this template?" message). */
    suspend fun countForTemplate(templateId: UUID): Int = dao.countForTemplate(templateId)

    /** Today in the current calendar. */
    fun today(): CalendarDay = CalendarDay(now(), calendar())

    /**
     * iOS `openSession(forTemplate:today:)`: the session a template started outside the calendar counts for,
     * today's first open one with the same template (SPEC D26). Null when there is none.
     */
    suspend fun openSession(forTemplate: UUID, today: CalendarDay = today()): SessionEntity? {
        val candidates = sessions(today, today).filter { it.templateID == forTemplate }
        if (candidates.isEmpty()) return null
        val done = workouts.linkedSessionIds(candidates.map { it.id }).toSet()
        val scheduled = candidates.map { it.scheduled(if (it.id in done) listOf(today) else emptyList()) }
        val match = Schedule.session(forTemplate, scheduled, today) ?: return null
        return candidates.firstOrNull { it.id == match.id }
    }

    /**
     * iOS `unlinkedWorkouts(on:)`: finished workouts of [day] that count for no session, oldest first, for
     * "Count it?" on a past session.
     */
    suspend fun unlinkedWorkouts(on: CalendarDay): List<WorkoutEntity> {
        val calendar = calendar()
        return workouts.unlinkedFinished(on.date(calendar), on.adding(1, calendar).date(calendar))
    }

    /**
     * iOS `linkCandidates(for:)` (WorkoutRecordView): sessions not yet done within a week of [workout]'s day,
     * by day, each day in [Schedule.ordered] order.
     */
    suspend fun linkCandidates(workout: WorkoutEntity): List<SessionEntity> {
        val calendar = calendar()
        val day = CalendarDay(workout.startedAt, calendar)
        val near = sessions(day.adding(-7, calendar), day.adding(7, calendar))
        if (near.isEmpty()) return emptyList()
        val linked = workouts.linkedSessionIds(near.map { it.id }).toSet()
        val open = Schedule.linkCandidates(
            day,
            near.map { it.scheduled(if (it.id in linked) listOf(it.day) else emptyList()) },
            calendar,
        )
        val byId = near.associateBy { it.id }
        return open.mapNotNull { byId[it.id] }
    }

    /** iOS `sessionTitle(_:)`: the template's current name, or the session's own when it has none (or it is gone). */
    suspend fun title(session: SessionEntity): String {
        val id = session.templateID ?: return session.name
        return database.templateDao().get(id)?.name ?: session.name
    }

    // ---- Writes ----

    /**
     * SessionEditorView `save`: one session per day of [days] (one day, or the days of a repeat). With a
     * [template] the session takes its name and ID; without one, [name] trimmed and capped. Refused as a whole
     * when the sessions would go over [Schedule.maxSessions].
     */
    suspend fun add(
        days: List<CalendarDay>,
        name: String = "",
        minuteOfDay: Int? = null,
        template: TemplateEntity? = null,
        coachName: String? = null,
    ): AddResult = database.withTransaction {
        if (dao.count() + days.size > maxSessions) return@withTransaction AddResult.LimitReached
        val at = now()
        val created = days.map { day ->
            SessionEntity.create(
                day = day,
                name = template?.name ?: name.trim().cappedName,
                minuteOfDay = minuteOfDay,
                templateID = template?.id,
                coachName = coachName,
                now = at,
            )
        }
        dao.insertAll(created)
        AddResult.Added(created)
    }

    /**
     * iOS `Session.edit(_:)`: a change by the user; moves `updatedAt`, so the latest edit wins when copies
     * merge (TECH T13). Returns the stored session, or null when it is gone.
     */
    suspend fun edit(id: UUID, change: (SessionEntity) -> SessionEntity): SessionEntity? = database.withTransaction {
        val session = dao.get(id) ?: return@withTransaction null
        val edited = session.edited(now(), change)
        dao.update(edited)
        edited
    }

    /** iOS `session.day = …`: moves the session to [day]. */
    suspend fun move(id: UUID, day: CalendarDay): SessionEntity? = edit(id) { it.copy(dayKey = day.key) }

    /**
     * iOS `keepSessionNames(of:)`: before a template is deleted its sessions keep its name, and its ID to pick
     * it up again when it comes back (SPEC D26).
     */
    suspend fun keepNames(of: TemplateEntity) = dao.keepNames(of.id, of.name)

    /** Counts [workoutId] for [sessionId] ("Count it?", linking from the record), or for none with null. */
    suspend fun link(workoutId: UUID, sessionId: UUID?) = workouts.setSession(workoutId, sessionId)

    /**
     * iOS `deleteSessions(_:)`: deleting a session leaves its workouts as they are; they just lose the
     * "Session" line (their sessionID points nowhere, SPEC D26).
     */
    suspend fun delete(ids: Collection<UUID>) {
        if (ids.isEmpty()) return
        // In chunks: up to Schedule.maxSessions IDs (see MAX_BOUND_IDS).
        database.withTransaction {
            for (chunk in ids.toSet().chunked(MAX_BOUND_IDS)) dao.deleteByIds(chunk)
        }
    }

    companion object {
        /** iOS `Session.date(ofMinute:)`: today at [minute] in [calendar], for a time picker. */
        fun date(ofMinute: Int, calendar: CoreCalendar = CoreCalendar.current(), now: Instant = Instant.now()): Instant =
            calendar.startOfDay(now).atZone(calendar.zone).plusMinutes(ofMinute.toLong()).toInstant()
    }
}
