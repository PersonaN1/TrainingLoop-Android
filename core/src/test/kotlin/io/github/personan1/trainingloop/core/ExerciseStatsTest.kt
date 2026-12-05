package io.github.personan1.trainingloop.core

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExerciseStatsTest {
    private fun day(n: Int): Instant = date(n * 86_400L)
    private fun set(kg: Double?, reps: Int): PlannedSet = PlannedSet(reps = reps, weightKg = kg)

    private val bench: ExerciseStats
        get() = ExerciseStats(
            sessions = listOf(
                // Out of order on purpose: sessions are sorted by date.
                ExerciseStats.Session(date = day(3), sets = listOf(set(80.0, 3), set(70.0, 6))),
                ExerciseStats.Session(date = day(1), sets = listOf(set(60.0, 10), set(70.0, 5))),
                ExerciseStats.Session(date = day(2), sets = listOf(set(70.0, 5), set(70.0, 5))),
            ),
        )

    @Test
    fun pointsFollowTheDatesAndMarkRecords() {
        val weight = bench.points(ExerciseStats.Metric.BestWeight)
        assertEquals(listOf(70.0, 70.0, 80.0), weight.map { it.value })
        // Only the peak is the record.
        assertEquals(listOf(false, false, true), weight.map { it.isRecord })

        val volume = bench.points(ExerciseStats.Metric.Volume)
        assertEquals(listOf(950.0, 700.0, 660.0), volume.map { it.value })
        assertEquals(listOf(true, false, false), volume.map { it.isRecord })
    }

    @Test
    fun onlyThePeakIsARecordAfterADip() {
        // Progress, peak, dip, progress again: one record, the earliest of equal peaks.
        val stats = ExerciseStats(
            sessions = listOf(60.0, 70.0, 80.0, 65.0, 75.0, 80.0).mapIndexed { day, kg ->
                ExerciseStats.Session(date = day(day), sets = listOf(set(kg, 5)))
            },
        )
        assertEquals(
            listOf(false, false, true, false, false, false),
            stats.points(ExerciseStats.Metric.BestWeight).map { it.isRecord },
        )
    }

    @Test
    fun tilesComeFromRealSets() {
        val stats = bench
        assertEquals(ExerciseStats.Highlight(value = 80.0, set = set(80.0, 3), date = day(3)), stats.bestWeight)
        // Epley: 80 × 3 → 88 beats 70 × 6 → 84 and 60 × 10 → 80.
        assertEquals(80 * (1 + 3.0 / 30), stats.estimatedMax?.value)
        assertEquals(ExerciseStats.Highlight(value = 950.0, set = null, date = day(1)), stats.bestVolume)
        assertEquals(10.0, stats.maxReps?.value)
        assertNull(stats.maxSeconds)
        assertEquals(3, stats.workoutCount)
    }

    @Test
    fun bestWeightForRepsCountsSetsWithAtLeastThatManyReps() {
        val best = bench.bestWeightForReps.map { Triple(it.reps, it.best.value, it.best.date) }
        assertEquals(listOf(1, 3, 5, 8, 10), best.map { it.first })
        assertEquals(listOf(80.0, 80.0, 70.0, 60.0, 60.0), best.map { it.second })
        // Of equal weights the earliest set holds it.
        assertEquals(day(1), best[2].third)
    }

    @Test
    fun equalWeightsGoToMoreReps() {
        val stats = ExerciseStats(
            sessions = listOf(
                ExerciseStats.Session(date = day(1), sets = listOf(set(100.0, 3))),
                ExerciseStats.Session(date = day(2), sets = listOf(set(100.0, 5))),
            ),
        )
        assertEquals(set(100.0, 5), stats.bestWeight?.set)
    }

    @Test
    fun metricsFollowTheExerciseKind() {
        assertEquals(
            listOf(ExerciseStats.Metric.BestWeight, ExerciseStats.Metric.Volume),
            ExerciseStats.Metric.available(measure = Measure.Reps, weighted = true),
        )
        assertEquals(
            listOf(ExerciseStats.Metric.MaxReps, ExerciseStats.Metric.TotalReps),
            ExerciseStats.Metric.available(measure = Measure.Reps, weighted = false),
        )
        assertEquals(
            listOf(ExerciseStats.Metric.MaxSeconds),
            ExerciseStats.Metric.available(measure = Measure.Time, weighted = false),
        )
    }

    @Test
    fun withoutWeightRepsAndTotals() {
        val stats = ExerciseStats(
            sessions = listOf(
                ExerciseStats.Session(date = day(1), sets = listOf(set(null, 15), set(null, 12))),
                ExerciseStats.Session(date = day(2), sets = listOf(set(null, 18), set(null, 10))),
            ),
        )
        assertEquals(listOf(15.0, 18.0), stats.points(ExerciseStats.Metric.MaxReps).map { it.value })
        assertEquals(listOf(false, true), stats.points(ExerciseStats.Metric.MaxReps).map { it.isRecord })
        assertEquals(listOf(27.0, 28.0), stats.points(ExerciseStats.Metric.TotalReps).map { it.value })
        assertTrue(stats.points(ExerciseStats.Metric.BestWeight).isEmpty())
        assertNull(stats.bestWeight)
        assertNull(stats.estimatedMax)
        assertFalse(stats.hasWeight)
        assertTrue(bench.hasWeight)
    }

    @Test
    fun timedSets() {
        val stats = ExerciseStats(
            sessions = listOf(
                ExerciseStats.Session(date = day(1), sets = listOf(PlannedSet(seconds = 45), PlannedSet(seconds = 60))),
                ExerciseStats.Session(date = day(2), sets = listOf(PlannedSet(seconds = 75))),
            ),
        )
        assertEquals(listOf(60.0, 75.0), stats.points(ExerciseStats.Metric.MaxSeconds).map { it.value })
        assertEquals(listOf(false, true), stats.points(ExerciseStats.Metric.MaxSeconds).map { it.isRecord })
        assertEquals(ExerciseStats.Highlight(value = 75.0, set = PlannedSet(seconds = 75), date = day(2)), stats.maxSeconds)
    }
}
