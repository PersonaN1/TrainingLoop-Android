package io.github.personan1.trainingloop.core

import java.time.Instant

/**
 * An exercise's statistics from its history: chart points, record tiles, best weight for reps
 * (SPEC D10, DESIGN V7).
 */
class ExerciseStats(sessions: List<Session>) {
    /** One workout's sets of the exercise, in the order they were done. */
    data class Session(val date: Instant, val sets: List<PlannedSet>)

    /** What the chart shows: one value per workout. */
    enum class Metric {
        /** The heaviest real set. */
        BestWeight,

        /** Weight × reps of all sets. */
        Volume,
        MaxReps,
        TotalReps,
        MaxSeconds,

        /** Reps in a set time with weight (D27): the most weight × reps of one set, its better side. */
        BestSetVolume,
        ;

        /** The better side counts for a best, both sides for a total (D23). */
        internal fun value(sets: List<PlannedSet>): Double? {
            val sides = sets.flatMap { it.sides }
            val value: Double? = when (this) {
                BestWeight -> sides.mapNotNull { it.weightKg }.maxOrNull()
                Volume -> PersonalBests.volume(sets)
                MaxReps -> sides.mapNotNull { it.reps }.maxOrNull()?.toDouble()
                TotalReps -> sides.mapNotNull { it.reps }.sum().toDouble()
                MaxSeconds -> sides.mapNotNull { it.seconds }.maxOrNull()?.toDouble()
                BestSetVolume -> sides.map { WorkoutVolume.of(it.weightKg, it.reps) }.maxOrNull()
            }
            if (value == null || value <= 0) return null
            return value
        }

        companion object {
            /**
             * The chart's choices: weight first (V7); no 1RM chart. Reps in a set time chart one time at
             * a time (`points(metric, seconds)`), the set's volume first when weighted (D27).
             */
            fun available(measure: Measure, weighted: Boolean): List<Metric> = when (measure) {
                Measure.Time -> listOf(MaxSeconds)
                Measure.Reps -> if (weighted) listOf(BestWeight, Volume) else listOf(MaxReps, TotalReps)
                Measure.RepsAndTime -> if (weighted) listOf(BestSetVolume, MaxReps) else listOf(MaxReps)
            }
        }
    }

    data class Point(
        /** Index into [sessions]. */
        val session: Int,
        val date: Instant,
        val value: Double,
        /**
         * The all-time best of this metric (coral with 🏆): one point, the earliest of equal ones.
         * Records broken along the way stay in History.
         */
        val isRecord: Boolean,
    )

    /** A best value and where it came from. */
    data class Highlight(
        val value: Double,
        /** The set behind it; null for a workout's volume. */
        val set: PlannedSet?,
        val date: Instant,
    )

    /** Swift's `(reps: Int, best: Highlight)` tuple of [bestWeightForReps]. */
    data class WeightForReps(val reps: Int, val best: Highlight)

    /** Oldest first. */
    val sessions: List<Session> = sessions.sortedBy { it.date }

    /** Each session's records, as in History (🏆). */
    val records: List<ExerciseWorkoutRecords> = PersonalBests.records(this.sessions.map { it.sets })

    val workoutCount: Int get() = sessions.size

    /**
     * Some set was done with weight; without it a weighted exercise charts reps (push-ups with
     * optional added weight).
     */
    val hasWeight: Boolean
        get() = sessions.any { session -> session.sets.flatMap { it.sides }.any { (it.weightKg ?: 0.0) > 0 } }

    /**
     * One point per workout that has a value, oldest first; the peak is the record.
     * [seconds] keeps only the sets of that time (reps in a set time, D27).
     */
    fun points(metric: Metric, seconds: Int? = null): List<Point> {
        val points = sessions.indices.mapNotNull { index ->
            metric.value(sets(sessions[index], seconds))?.let {
                Point(session = index, date = sessions[index].date, value = it, isRecord = false)
            }
        }
        var peak: Int? = null
        for (index in points.indices) {
            if (points[index].value > (peak?.let { points[it].value } ?: 0.0) + 1e-6) peak = index
        }
        val record = peak ?: return points
        return points.mapIndexed { index, point -> if (index == record) point.copy(isRecord = true) else point }
    }

    /** The heaviest real set; of equal weights the one with more reps, then the earliest. */
    val bestWeight: Highlight?
        get() = best { set -> set.weightKg?.let { if (it > 0) it + (set.reps ?: 0).toDouble() / 10_000 else null } }
            ?.let { Highlight(value = it.set?.weightKg ?: 0.0, set = it.set, date = it.date) }

    /**
     * The highest Epley estimate ([OneRepMax]): a reference value, never a record. Reps in a set time
     * aren't estimated (D27).
     */
    val estimatedMax: Highlight?
        get() = best(sets = { !it.isRepsInTime }) { set ->
            set.weightKg?.let { weight -> set.reps?.let { OneRepMax.estimate(weightKg = weight, reps = it) } }
        }

    val maxReps: Highlight?
        get() = best { set -> set.reps?.let { if (it > 0) it.toDouble() else null } }

    val maxSeconds: Highlight?
        get() = best { set -> set.seconds?.let { if (it > 0) it.toDouble() else null } }

    /** The most volume in one workout. */
    val bestVolume: Highlight?
        get() {
            var result: Highlight? = null
            for (session in sessions) {
                val volume = PersonalBests.volume(session.sets)
                if (volume > (result?.value ?: 0.0) + 1e-6) result = Highlight(value = volume, set = null, date = session.date)
            }
            return result
        }

    /**
     * The heaviest real set with at least this many reps, for each of [RecordMetric.repTargets]
     * that has one.
     */
    val bestWeightForReps: List<WeightForReps>
        get() = RecordMetric.repTargets.mapNotNull { target ->
            best { set ->
                val weight = set.weightKg
                val reps = set.reps
                if (weight == null || weight <= 0 || reps == null || reps < target) null else weight
            }?.let { WeightForReps(reps = target, best = it) }
        }

    private fun sets(session: Session, seconds: Int?): List<PlannedSet> {
        if (seconds == null) return session.sets
        return session.sets.filter { it.seconds == seconds }
    }

    /** One time of reps in a set time (D27): how often it was done and its best set. */
    data class TimeBest(
        val seconds: Int,
        val workoutCount: Int,
        val lastDate: Instant,
        /** Reps, or weight × reps when some set of this time had weight; `set` is its better side. */
        val best: Highlight,
        val isVolume: Boolean,
    )

    /**
     * Each set time of reps in a set time, most done first, of equals the latest (D27). [since] keeps the
     * workouts from that date on, for the chart's period; records use all.
     */
    fun times(since: Instant? = null): List<TimeBest> {
        val result = HashMap<Int, TimeBest>()
        for (session in sessions) {
            if (since != null && session.date < since) continue
            val bySeconds = session.sets.filter { it.isRepsInTime }.groupBy { it.seconds ?: 0 }
            for ((seconds, sets) in bySeconds) {
                var entry = result[seconds] ?: TimeBest(
                    seconds = seconds, workoutCount = 0, lastDate = session.date,
                    best = Highlight(value = 0.0, set = null, date = session.date),
                    isVolume = false,
                )
                entry = entry.copy(workoutCount = entry.workoutCount + 1, lastDate = maxOf(entry.lastDate, session.date))
                for (side in sets.flatMap { it.sides }) {
                    val volume = WorkoutVolume.of(side.weightKg, side.reps)
                    if (volume > 0 && !entry.isVolume) {
                        entry = entry.copy(isVolume = true, best = Highlight(value = 0.0, set = null, date = session.date))
                    }
                    val value = if (entry.isVolume) volume else (side.reps ?: 0).toDouble()
                    if (value > entry.best.value) entry = entry.copy(best = Highlight(value = value, set = side, date = session.date))
                }
                result[seconds] = entry
            }
        }
        return result.values.sortedWith(
            compareByDescending<TimeBest> { it.workoutCount }.thenByDescending { it.lastDate }.thenByDescending { -it.seconds },
        )
    }

    /**
     * The set side with the highest score; the earliest wins a tie. [sets] picks whole sets: a side of a
     * split set alone may miss a value its set has.
     */
    private fun best(sets: (PlannedSet) -> Boolean = { true }, score: (PlannedSet) -> Double?): Highlight? {
        var result: Highlight? = null
        for (session in sessions) {
            for (set in session.sets.filter(sets).flatMap { it.sides }) {
                val value = score(set) ?: continue
                if (!(value > (result?.value ?: Double.NEGATIVE_INFINITY))) continue
                result = Highlight(value = value, set = set, date = session.date)
            }
        }
        return result
    }
}
