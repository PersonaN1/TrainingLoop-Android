package io.github.personan1.trainingloop.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.ScheduledSession
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * A planned workout on a date (SPEC D26): with a template or without one. Its status is computed from the
 * workouts started from it, never stored. Mirrors iOS `Session`. The schedule rules themselves live in
 * :core (`Schedule`, `ScheduledSession`); nothing else of the calendar is stored.
 */
@Entity(tableName = "session", indices = [Index("dayKey"), Index("templateID")])
data class SessionEntity(
    @PrimaryKey val id: UUID = UUID.randomUUID(),
    /** `CalendarDay.key` (yyyymmdd): the day stays the same in any time zone. */
    val dayKey: Int = 0,
    /** Minutes since midnight; null when no time is set. */
    val minuteOfDay: Int? = null,
    /** Name for a session without a template; kept when the template is deleted. */
    val name: String = "",
    /** The template it runs; kept even when no template with this ID exists (SPEC D26, TECH T13). */
    val templateID: UUID? = null,
    /** Coach who sent it; null for the user's own sessions. */
    val coachName: String? = null,
    val createdAt: Instant = Instant.now(),
    val updatedAt: Instant = Instant.now(),
) {
    val day: CalendarDay get() = CalendarDay(dayKey)

    /** iOS setter `day = …`: also moves [updatedAt]. */
    fun withDay(day: CalendarDay, now: Instant = Instant.now()): SessionEntity = copy(dayKey = day.key, updatedAt = now)

    /** iOS `edit(_:)`: a change by the user moves [updatedAt], so the latest edit wins when copies merge. */
    fun edited(now: Instant = Instant.now(), change: (SessionEntity) -> SessionEntity): SessionEntity =
        change(this).copy(updatedAt = now)

    /** The facts the schedule rules need; [workoutDays] are the days of the saved workouts linked to it. */
    fun scheduled(workoutDays: List<CalendarDay>): ScheduledSession =
        ScheduledSession(id, day, minuteOfDay, templateID, createdAt, workoutDays)

    companion object {
        fun create(
            day: CalendarDay,
            name: String,
            minuteOfDay: Int? = null,
            templateID: UUID? = null,
            coachName: String? = null,
            id: UUID = UUID.randomUUID(),
            now: Instant = Instant.now(),
        ): SessionEntity = SessionEntity(
            id = id,
            dayKey = day.key,
            minuteOfDay = minuteOfDay,
            name = name,
            templateID = templateID,
            coachName = coachName,
            createdAt = now,
            updatedAt = now,
        )

        /** Minutes since midnight of [instant] in [zone] (iOS `Session.minute(of:)`). */
        fun minute(of: Instant, zone: ZoneId = ZoneId.systemDefault()): Int {
            val time = of.atZone(zone).toLocalTime()
            return time.hour * 60 + time.minute
        }
    }
}
