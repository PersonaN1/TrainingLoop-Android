package io.github.personan1.trainingloop.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant

/** A finished workout as the history summary needs it (SPEC D11). */
data class WorkoutFacts(
    val startedAt: Instant,
    val durationSeconds: Int,
    val volumeKg: Double,
    /** Sets per primary muscle group (SPEC D9). */
    val setsByGroup: Map<MuscleGroup, Int> = emptyMap(),
    /** Sets per target muscle: a set counts for each target muscle of its exercise. */
    val setsByMuscle: Map<Muscle, Int> = emptyMap(),
)

// `WorkoutVolume` of the Swift file lives in WorkoutVolume.kt.

/** "Week / Month / Year" in the summary (DESIGN V9): the current calendar period. */
@Serializable
enum class SummaryPeriod(val rawValue: String) {
    @SerialName("week") Week("week"),
    @SerialName("month") Month("month"),
    @SerialName("year") Year("year"),
    ;

    private val component: CoreCalendar.Unit
        get() = when (this) {
            Week -> CoreCalendar.Unit.WeekOfYear
            Month -> CoreCalendar.Unit.Month
            Year -> CoreCalendar.Unit.Year
        }

    /** The bars of the volume chart: days of the week, weeks touching the month, months of the year. */
    private val bucketComponent: CoreCalendar.Unit
        get() = when (this) {
            Week -> CoreCalendar.Unit.Day
            Month -> CoreCalendar.Unit.WeekOfYear
            Year -> CoreCalendar.Unit.Month
        }

    fun interval(containing: Instant, calendar: CoreCalendar): DateInterval = calendar.interval(component, containing)

    /** Buckets up to the one containing [now]; later ones would only be empty. */
    fun buckets(now: Instant, calendar: CoreCalendar): List<DateInterval> {
        val period = interval(containing = now, calendar = calendar)
        var bucket = calendar.interval(bucketComponent, period.start)
        val result = mutableListOf<DateInterval>()
        while (bucket.start <= now && bucket.start < period.end) {
            result.add(bucket)
            bucket = calendar.interval(bucketComponent, bucket.end)
        }
        return result
    }

    companion object {
        fun fromRawValue(rawValue: String): SummaryPeriod? = entries.firstOrNull { it.rawValue == rawValue }
    }
}

/** The history summary for the current period (SPEC D11, DESIGN V9). */
class HistorySummary(workouts: List<WorkoutFacts>, period: SummaryPeriod, now: Instant, calendar: CoreCalendar) {
    data class Bucket(val interval: DateInterval, val volumeKg: Double)

    /** Swift's `(group: MuscleGroup, sets: Int)` tuple of [setsByGroup]. */
    data class GroupSets(val group: MuscleGroup, val sets: Int)

    /** Swift's `(muscle: Muscle, sets: Int)` tuple of [setsByMuscle]. */
    data class MuscleSets(val muscle: Muscle, val sets: Int)

    val interval: DateInterval = period.interval(containing = now, calendar = calendar)
    val workoutCount: Int
    val totalSeconds: Int
    val volumeKg: Double
    val buckets: List<Bucket>

    /** Most sets first; groups without sets are left out. */
    val setsByGroup: List<GroupSets>

    /** Most sets first; muscles without sets are left out. */
    val setsByMuscle: List<MuscleSets>

    /** Start of every day with a workout, in the whole history: the calendar may show another month. */
    val trainingDays: Set<Instant>
    val weekStreak: Int

    init {
        val inPeriod = workouts.filter { interval.start <= it.startedAt && it.startedAt < interval.end }
        workoutCount = inPeriod.size
        totalSeconds = inPeriod.sumOf { it.durationSeconds }
        volumeKg = inPeriod.fold(0.0) { sum, workout -> sum + workout.volumeKg }
        buckets = period.buckets(now = now, calendar = calendar).map { bucket ->
            val volume = workouts.filter { bucket.start <= it.startedAt && it.startedAt < bucket.end }
                .fold(0.0) { sum, workout -> sum + workout.volumeKg }
            Bucket(interval = bucket, volumeKg = volume)
        }
        val groups = HashMap<MuscleGroup, Int>()
        for (workout in inPeriod) for ((group, sets) in workout.setsByGroup) groups.merge(group, sets, Int::plus)
        setsByGroup = MuscleGroup.entries.mapNotNull { group ->
            groups[group]?.let { if (it > 0) GroupSets(group = group, sets = it) else null }
        }.sortedByDescending { it.sets }
        val muscles = HashMap<Muscle, Int>()
        for (workout in inPeriod) for ((muscle, sets) in workout.setsByMuscle) muscles.merge(muscle, sets, Int::plus)
        setsByMuscle = Muscle.entries.mapNotNull { muscle ->
            muscles[muscle]?.let { if (it > 0) MuscleSets(muscle = muscle, sets = it) else null }
        }.sortedByDescending { it.sets }
        trainingDays = workouts.map { calendar.startOfDay(it.startedAt) }.toSet()
        weekStreak = Companion.weekStreak(workouts.map { it.startedAt }, now = now, calendar = calendar)
    }

    companion object {
        /** Weeks in a row with a workout, up to this week. A week without one yet doesn't break the streak. */
        fun weekStreak(dates: List<Instant>, now: Instant, calendar: CoreCalendar): Int {
            val weeks = dates.map { calendar.interval(CoreCalendar.Unit.WeekOfYear, it).start }.toSet()
            var week = calendar.interval(CoreCalendar.Unit.WeekOfYear, now).start
            if (week !in weeks) week = previousWeek(week, calendar)
            var count = 0
            while (week in weeks) {
                count += 1
                week = previousWeek(week, calendar)
            }
            return count
        }

        /**
         * The start of the week before: found from the instant before, since a week shifted back by seven days
         * may start at 01:00 when a clock change falls on midnight.
         */
        private fun previousWeek(start: Instant, calendar: CoreCalendar): Instant =
            calendar.interval(CoreCalendar.Unit.WeekOfYear, start.minusSeconds(1)).start
    }
}
