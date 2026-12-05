package io.github.personan1.trainingloop.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HistorySummaryTest {
    private val calendar: CoreCalendar = calendar("UTC", DayOfWeek.MONDAY)

    /** Swift test helper `date(_:_:hour:)`: a day of 2026 in [calendar]. */
    private fun date(month: Int, day: Int, hour: Int = 18): Instant =
        LocalDateTime.of(2026, month, day, hour, 0).atZone(calendar.zone).toInstant()

    // Friday, 16 October 2026.
    private val now: Instant get() = date(10, 16, hour = 20)

    @Test
    fun monthTotalsAndWeeklyBars() {
        val workouts = listOf(
            WorkoutFacts(startedAt = date(9, 29), durationSeconds = 3000, volumeKg = 1000.0, setsByGroup = mapOf(MuscleGroup.Back to 5)),
            WorkoutFacts(startedAt = date(10, 1), durationSeconds = 2400, volumeKg = 2000.0, setsByGroup = mapOf(MuscleGroup.Legs to 6)),
            WorkoutFacts(
                startedAt = date(10, 14), durationSeconds = 1800, volumeKg = 500.0,
                setsByGroup = mapOf(MuscleGroup.Legs to 4, MuscleGroup.Chest to 3),
            ),
        )
        val summary = HistorySummary(workouts = workouts, period = SummaryPeriod.Month, now = now, calendar = calendar)
        assertEquals(2, summary.workoutCount)
        assertEquals(4200, summary.totalSeconds)
        assertEquals(2500.0, summary.volumeKg)
        // Weeks starting 28 Sep, 5 Oct, 12 Oct; the first one also counts its September workout.
        assertEquals(listOf(3000.0, 0.0, 500.0), summary.buckets.map { it.volumeKg })
        assertEquals(listOf(MuscleGroup.Legs, MuscleGroup.Chest), summary.setsByGroup.map { it.group })
        assertEquals(10, summary.setsByGroup.firstOrNull()?.sets)
        assertTrue(summary.trainingDays.contains(calendar.startOfDay(date(9, 29))))
    }

    @Test
    fun weekBarsAreDaysUpToToday() {
        assertEquals(5, SummaryPeriod.Week.buckets(now = now, calendar = calendar).size)
        assertEquals(10, SummaryPeriod.Year.buckets(now = now, calendar = calendar).size)
    }

    @Test
    fun weekStreakSkipsAnEmptyCurrentWeek() {
        val dates = listOf(date(10, 1), date(10, 7), date(9, 22))
        // This week (12–18 Oct) has nothing yet: weeks of 5 Oct and 28 Sep count; 21 Sep's week too.
        assertEquals(3, HistorySummary.weekStreak(dates, now = now, calendar = calendar))
        assertEquals(4, HistorySummary.weekStreak(dates + date(10, 13), now = now, calendar = calendar))
        assertEquals(0, HistorySummary.weekStreak(listOf(date(9, 1)), now = now, calendar = calendar))
    }

    @Test
    fun weekStreakAcrossAClockChangeAtMidnight() {
        // Chile moves its clocks forward at midnight: the week of 6 September 2026 starts at 01:00.
        val calendar = calendar("America/Santiago", DayOfWeek.SUNDAY)
        fun at(month: Int, day: Int): Instant = LocalDateTime.of(2026, month, day, 12, 0).atZone(calendar.zone).toInstant()
        val dates = listOf(8 to 17, 8 to 24, 8 to 31, 9 to 7).map { (month, day) -> at(month, day) }
        val now = at(9, 8)
        assertEquals(4, HistorySummary.weekStreak(dates, now = now, calendar = calendar))
    }

    @Test
    fun volumeNeedsWeightAndReps() {
        assertEquals(480.0, WorkoutVolume.of(weightKg = 60.0, reps = 8))
        assertEquals(0.0, WorkoutVolume.of(weightKg = null, reps = 8))
        assertEquals(0.0, WorkoutVolume.of(weightKg = 20.0, reps = null))
    }
}
