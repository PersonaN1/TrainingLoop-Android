package io.github.personan1.trainingloop.core

import java.util.UUID
import kotlin.math.max

/** What a record is kept for (CONTEXT: Personal record, SPEC D10). The estimated 1RM never is. */
sealed interface RecordMetric {
    /** The heaviest set at any reps. */
    data object Weight : RecordMetric

    /** The heaviest set with at least this many reps. */
    data class WeightForReps(val reps: Int) : RecordMetric

    /** The most reps in a set without weight. */
    data object Reps : RecordMetric

    /** The longest set on time. */
    data object Seconds : RecordMetric

    /** The most weight × reps of one exercise in one workout. */
    data object Volume : RecordMetric

    /** Reps in a set time (D27): the most reps of a set without weight in this many seconds. */
    data class RepsIn(val seconds: Int) : RecordMetric

    /**
     * Reps in a set time with weight: the most weight × reps of one set (its better side) in this
     * many seconds.
     */
    data class SetVolumeIn(val seconds: Int) : RecordMetric

    /** The order of lines on the summary. */
    val rank: Int
        get() = when (this) {
            Weight -> 0
            is WeightForReps -> reps
            Reps -> 100
            Seconds -> 101
            Volume -> 102
            is RepsIn -> 1_000 + seconds
            is SetVolumeIn -> 100_000 + seconds
        }

    companion object {
        val repTargets: List<Int> = listOf(1, 3, 5, 8, 10)

        /** The values one set reaches, on its better side (D23); volume is per workout, so it isn't here. */
        fun values(set: PlannedSet): Map<RecordMetric, Double> {
            // Reps in a set time: sets of another time don't compare, and the time is no record (D27).
            // A split set ran for one time; a side missing a value still counts only here.
            val setSeconds = set.seconds
            if (set.isRepsInTime && setSeconds != null) {
                val values = LinkedHashMap<RecordMetric, Double>()
                for (side in set.sides) {
                    val reps = side.reps ?: continue
                    if (reps <= 0) continue
                    val time = side.seconds ?: setSeconds
                    val weight = side.weightKg ?: 0.0
                    val metric: RecordMetric = if (weight > 0) SetVolumeIn(seconds = time) else RepsIn(seconds = time)
                    val value = if (weight > 0) weight * reps.toDouble() else reps.toDouble()
                    values[metric] = max(values[metric] ?: 0.0, value)
                }
                return values
            }
            val values = LinkedHashMap<RecordMetric, Double>()
            for (side in set.sides) {
                for ((metric, value) in sideValues(side)) {
                    values[metric] = values[metric]?.let { max(it, value) } ?: value
                }
            }
            return values
        }

        private fun sideValues(set: PlannedSet): Map<RecordMetric, Double> {
            val values = LinkedHashMap<RecordMetric, Double>()
            val weight = set.weightKg
            val reps = set.reps
            if (weight != null && weight > 0) {
                values[Weight] = weight
                if (reps != null) {
                    for (target in repTargets) if (reps >= target) values[WeightForReps(target)] = weight
                }
            } else if (reps != null && reps > 0) {
                values[Reps] = reps.toDouble()
            }
            val seconds = set.seconds
            if (seconds != null && seconds > 0) values[Seconds] = seconds.toDouble()
            return values
        }
    }
}

/**
 * An exercise's best values so far. A metric with no earlier value can't be beaten:
 * the first workout of an exercise sets no records.
 *
 * A mutable class, as Swift's struct with `mutating` members; equal when the values are.
 */
class PersonalBests() {
    private val bests = LinkedHashMap<RecordMetric, Double>()

    val values: Map<RecordMetric, Double> get() = bests.toMap()

    /** From history: each element is one workout's sets of the exercise. */
    constructor(workouts: List<List<PlannedSet>>) : this() {
        for (sets in workouts) {
            for (set in sets) add(set)
            addVolume(volume(sets))
        }
    }

    /** Takes a set in; returns the metrics it beat. */
    fun add(set: PlannedSet): Set<RecordMetric> {
        val beaten = LinkedHashSet<RecordMetric>()
        for ((metric, value) in RecordMetric.values(set)) {
            val best = bests[metric]
            if (best != null && value > best) beaten.add(metric)
            bests[metric] = max(best ?: 0.0, value)
        }
        return beaten
    }

    /** Takes one workout's volume in; true when it beat the best. */
    fun addVolume(volume: Double): Boolean {
        if (volume <= 0) return false
        val best = bests[RecordMetric.Volume]
        bests[RecordMetric.Volume] = max(best ?: 0.0, volume)
        if (best == null) return false
        // Sums of the same sets in another order may differ in the last bits of a Double.
        return volume > best + 1e-6
    }

    /** Takes one workout's sets of the exercise in, in the order they were done, and returns its records. */
    fun take(sets: List<PlannedSet>): ExerciseWorkoutRecords {
        val setIndices = LinkedHashSet<Int>()
        val lines = mutableListOf<ExerciseWorkoutRecords.Line>()
        // The last set to beat each metric holds it.
        val holders = HashMap<RecordMetric, Int>()
        val metricOrder = mutableListOf<RecordMetric>()
        // A metric this workout is the first to reach has nothing earlier to beat, even when a later
        // set of the workout tops an earlier one.
        val before = values
        for ((index, set) in sets.withIndex()) {
            val beaten = add(set).filter { before[it] != null }
            if (beaten.isNotEmpty()) setIndices.add(index)
            for (metric in beaten.sortedBy { it.rank }) {
                if (holders[metric] == null) metricOrder.add(metric)
                holders[metric] = index
            }
        }
        val volume = volume(sets)
        val volumeBeaten = addVolume(volume)

        for (metric in metricOrder) {
            val holder = holders[metric] ?: continue
            if (metric is RecordMetric.WeightForReps) {
                if (holders[RecordMetric.Weight] == holder) continue
                val more = holders.any { (other, index) ->
                    other is RecordMetric.WeightForReps && other.reps > metric.reps && index == holder
                }
                if (more) continue
            }
            lines.add(ExerciseWorkoutRecords.Line(metric = metric, setIndex = holder))
        }
        if (volumeBeaten) {
            lines.add(ExerciseWorkoutRecords.Line(metric = RecordMetric.Volume, volumeKg = volume))
        }
        return ExerciseWorkoutRecords(setIndices = setIndices, lines = lines)
    }

    override fun equals(other: Any?): Boolean = other is PersonalBests && other.bests == bests

    override fun hashCode(): Int = bests.hashCode()

    override fun toString(): String = "PersonalBests(values=$bests)"

    companion object {
        internal fun volume(sets: List<PlannedSet>): Double = sets.fold(0.0) { sum, set -> sum + set.volumeKg }

        /** Each workout's records, in order: a workout's sets beat the bests of the workouts before it. */
        fun records(workouts: List<List<PlannedSet>>): List<ExerciseWorkoutRecords> {
            val bests = PersonalBests()
            return workouts.map { bests.take(it) }
        }
    }
}

/** The records of a workout in progress: 🏆 at the sets during it, a list on the summary (D10, DESIGN V8). */
data class WorkoutRecords(
    /** Sets that beat a record when they were ticked. */
    val setIDs: Set<UUID> = emptySet(),
    /**
     * One line per record, in workout order: the final value of each metric. Records of one set are
     * folded: "Weight" covers its rep records, and of those only the most reps stays.
     */
    val records: List<Record> = emptyList(),
) {
    data class Record(
        val exerciseID: UUID,
        val metric: RecordMetric,
        /** The set behind it; null for volume. */
        val set: PlannedSet?,
        /** The exercise's volume in this workout, for [RecordMetric.Volume]. */
        val volumeKg: Double?,
    )
}

/**
 * The records one workout of an exercise set, folded as on the summary screen: "Weight" covers the
 * set's rep records, and of those only the most reps stays (DESIGN V8).
 */
data class ExerciseWorkoutRecords(
    /** Sets that beat a record when they were done. */
    val setIndices: Set<Int> = emptySet(),
    val lines: List<Line> = emptyList(),
) {
    data class Line(
        val metric: RecordMetric,
        /** Index of the set behind it in the workout's sets; null for volume. */
        val setIndex: Int? = null,
        /** The exercise's volume in this workout, for [RecordMetric.Volume]. */
        val volumeKg: Double? = null,
    )

    val isEmpty: Boolean get() = lines.isEmpty()
}

/** [history] holds each exercise's earlier workouts, as in `PersonalBests(workouts)`. */
fun ActiveWorkout.records(history: Map<UUID, List<List<PlannedSet>>>): WorkoutRecords {
    val setIDs = LinkedHashSet<UUID>()
    val records = mutableListOf<WorkoutRecords.Record>()
    val exercises = items.flatMap { it.exercises }
    val exerciseIDs = exercises.map { it.exerciseID }.distinct()
    for (exerciseID in exerciseIDs) {
        val bests = PersonalBests(workouts = history[exerciseID].orEmpty())
        val done = exercises.filter { it.exerciseID == exerciseID }
            .flatMap { it.sets }
            .filter { it.isDone }
            .sortedBy { it.doneAt!! }
        val exerciseRecords = bests.take(done.map { it.value })
        for (index in exerciseRecords.setIndices) setIDs.add(done[index].id)
        records += exerciseRecords.lines.map { line ->
            WorkoutRecords.Record(
                exerciseID = exerciseID,
                metric = line.metric,
                set = line.setIndex?.let { done[it].value },
                volumeKg = line.volumeKg,
            )
        }
    }
    return WorkoutRecords(setIDs = setIDs, records = records)
}
