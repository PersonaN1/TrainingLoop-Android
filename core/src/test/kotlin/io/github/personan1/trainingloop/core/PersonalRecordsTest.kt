package io.github.personan1.trainingloop.core

import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PersonalRecordsTest {
    private val bench = uuid()
    private val pullUp = uuid()
    private val start = date(1_800_000_000)

    private fun workout(sets: Map<UUID, List<PlannedSet>>): ActiveWorkout {
        var workout = ActiveWorkout(name = "Test", startedAt = start)
        for ((id, values) in sets.entries.sortedBy { it.key.toString().uppercase() }) {
            var exercise = ActiveWorkout.newExercise(id, restSeconds = 60, previous = emptyList(), defaultSets = values.size)
            exercise = exercise.copy(
                sets = exercise.sets.mapIndexed { index, row ->
                    row.copy(entered = values[index], doneAt = start.plusSeconds(index * 60L))
                },
            )
            workout = workout.copy(items = workout.items + ActiveWorkout.Item.Exercise(exercise))
        }
        return workout
    }

    @Test
    fun sameVolumeInAnotherOrderIsNoRecord() {
        // Pound weights: the same sums in another order differ in the last bits.
        val sets = listOf(45.359237 * 1.5, 45.359237 * 2.25, 45.359237 * 3.75).map { PlannedSet(reps = 7, weightKg = it) }
        val bests = PersonalBests(workouts = listOf(sets.reversed()))
        val isRecord = bests.addVolume(PersonalBests.volume(sets))
        assertFalse(isRecord)
    }

    @Test
    fun firstTimeSetsNoRecords() {
        val records = workout(mapOf(bench to listOf(PlannedSet(reps = 5, weightKg = 100.0)))).records(history = emptyMap())
        assertTrue(records.setIDs.isEmpty())
        assertTrue(records.records.isEmpty())
    }

    @Test
    fun heavierSetIsOneWeightLine() {
        val history = mapOf(bench to listOf(listOf(PlannedSet(reps = 5, weightKg = 90.0))))
        val workout = workout(mapOf(bench to listOf(PlannedSet(reps = 5, weightKg = 95.0), PlannedSet(reps = 5, weightKg = 100.0))))
        val records = workout.records(history = history)
        // Both sets beat the weight at the time they were ticked; the list keeps the final one.
        assertEquals(2, records.setIDs.size)
        assertEquals(listOf<RecordMetric>(RecordMetric.Weight, RecordMetric.Volume), records.records.map { it.metric })
        assertEquals(PlannedSet(reps = 5, weightKg = 100.0), records.records[0].set)
        assertEquals(975.0, records.records[1].volumeKg)
    }

    @Test
    fun repRecordShowsTheMostReps() {
        // Best ever 100 × 1; now 90 × 8 beats 3, 5 and 8 reps but not the weight, and the volume (720 > 700).
        val history = mapOf(bench to listOf(listOf(PlannedSet(reps = 1, weightKg = 100.0), PlannedSet(reps = 10, weightKg = 60.0))))
        val records = workout(mapOf(bench to listOf(PlannedSet(reps = 8, weightKg = 90.0)))).records(history = history)
        assertEquals(listOf(RecordMetric.WeightForReps(8), RecordMetric.Volume), records.records.map { it.metric })
    }

    @Test
    fun bodyweightCountsReps() {
        val history = mapOf(pullUp to listOf(listOf(PlannedSet(reps = 10))))
        val records = workout(mapOf(pullUp to listOf(PlannedSet(reps = 12)))).records(history = history)
        assertEquals(listOf<RecordMetric>(RecordMetric.Reps), records.records.map { it.metric })
    }

    @Test
    fun historyRecordsMatchTheSummary() {
        // As on the summary: the first workout sets none, the second folds weight and its rep records.
        val records = PersonalBests.records(
            listOf(
                listOf(PlannedSet(reps = 5, weightKg = 80.0)),
                listOf(PlannedSet(reps = 5, weightKg = 85.0), PlannedSet(reps = 3, weightKg = 70.0)),
                listOf(PlannedSet(reps = 5, weightKg = 85.0)),
            ),
        )
        assertEquals(listOf(0, 2, 0), records.map { it.lines.size })
        assertEquals(listOf<RecordMetric>(RecordMetric.Weight, RecordMetric.Volume), records[1].lines.map { it.metric })
        assertEquals(setOf(0), records[1].setIndices)
    }

    @Test
    fun historyRecordsCountEarlierWorkoutsOnly() {
        // A workout added before a better one: the earlier is the record, the later beats it.
        val early = listOf(PlannedSet(reps = 10))
        val late = listOf(PlannedSet(reps = 12))
        assertEquals(listOf(0, 1), PersonalBests.records(listOf(early, late)).map { it.lines.size })
        assertEquals(listOf(0, 0), PersonalBests.records(listOf(late, early)).map { it.lines.size })
    }

    @Test
    fun firstWorkoutSetsNoRecordsEvenWhenItsSetsImprove() {
        val first = listOf(PlannedSet(reps = 10, weightKg = 60.0), PlannedSet(reps = 5, weightKg = 70.0))
        val second = listOf(PlannedSet(reps = 3, weightKg = 75.0), PlannedSet(reps = 8, weightKg = 65.0))
        val records = PersonalBests.records(listOf(first, second))
        assertTrue(records[0].isEmpty)
        // 65 × 8 is the first set with 8 reps at more than 60: it beats weight for 8 reps.
        assertEquals(listOf(RecordMetric.Weight, RecordMetric.WeightForReps(8)), records[1].lines.map { it.metric })
    }
}
