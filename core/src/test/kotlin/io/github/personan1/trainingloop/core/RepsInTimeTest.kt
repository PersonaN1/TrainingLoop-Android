package io.github.personan1.trainingloop.core

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Reps in a set time and the set timer (SPEC D27). */
class RepsInTimeTest {
    private val day = date(1_800_000_000L)
    private fun date(days: Int): Instant = day.plusSeconds(days * 86_400L)

    @Test
    fun fittingKeepsBothValues() {
        val set = PlannedSet(reps = 25, seconds = 60, weightKg = 16.0)
        assertEquals(set, set.fitted(Measure.RepsAndTime, weighted = true))
        assertNull(set.fitted(Measure.Reps, weighted = true).seconds)
        assertNull(set.fitted(Measure.Time, weighted = false).reps)
        assertEquals(PlannedSet(seconds = 60), PlannedSet.default(Measure.RepsAndTime))
    }

    @Test
    fun tickNeedsRepsAndTime() {
        val timeOnly = ActiveWorkout.SetRow(planned = PlannedSet(seconds = 60), previous = null)
        assertFalse(timeOnly.canTick(Measure.RepsAndTime))
        assertTrue(timeOnly.canTick(Measure.Time))
        val both = ActiveWorkout.SetRow(planned = PlannedSet(seconds = 60), previous = PlannedSet(reps = 20, seconds = 45))
        assertTrue(both.canTick(Measure.RepsAndTime))
        assertEquals(PlannedSet(reps = 20, seconds = 60), both.value)
    }

    @Test
    fun recordsArePerTime() {
        val bests = PersonalBests(workouts = listOf(listOf(PlannedSet(reps = 25, seconds = 60), PlannedSet(reps = 22, seconds = 45))))
        // More reps in a longer time beat nothing of the shorter one.
        assertTrue(bests.add(PlannedSet(reps = 40, seconds = 90)).isEmpty())
        assertEquals(setOf<RecordMetric>(RecordMetric.RepsIn(seconds = 45)), bests.add(PlannedSet(reps = 24, seconds = 45)))
        assertTrue(bests.add(PlannedSet(reps = 25, seconds = 60)).isEmpty())
        assertNull(bests.values[RecordMetric.Seconds])
        assertNull(bests.values[RecordMetric.Reps])
    }

    @Test
    fun weightedRecordIsTheSetVolume() {
        val bests = PersonalBests(workouts = listOf(listOf(PlannedSet(reps = 25, seconds = 60, weightKg = 16.0))))
        // The same reps with a heavier kettlebell.
        assertEquals(
            setOf<RecordMetric>(RecordMetric.SetVolumeIn(seconds = 60)),
            bests.add(PlannedSet(reps = 25, seconds = 60, weightKg = 20.0)),
        )
        assertNull(bests.values[RecordMetric.Weight])
        assertEquals(500.0, bests.values[RecordMetric.SetVolumeIn(seconds = 60)])
    }

    @Test
    fun chartAndTimesByFrequency() {
        val stats = ExerciseStats(
            sessions = listOf(
                ExerciseStats.Session(date = date(0), sets = listOf(PlannedSet(reps = 18, seconds = 30))),
                ExerciseStats.Session(date = date(2), sets = listOf(PlannedSet(reps = 24, seconds = 45))),
                ExerciseStats.Session(date = date(4), sets = listOf(PlannedSet(reps = 29, seconds = 60))),
                ExerciseStats.Session(
                    date = date(7),
                    sets = listOf(PlannedSet(reps = 25, seconds = 45), PlannedSet(reps = 21, seconds = 45)),
                ),
                ExerciseStats.Session(date = date(9), sets = listOf(PlannedSet(reps = 20, seconds = 30))),
            ),
        )
        assertEquals(listOf(24.0, 25.0), stats.points(ExerciseStats.Metric.MaxReps, seconds = 45).map { it.value })
        assertEquals(true, stats.points(ExerciseStats.Metric.MaxReps, seconds = 45).lastOrNull()?.isRecord)
        val times = stats.times()
        // 45 s twice; 30 s twice too, but 30 s last — the latest wins a tie.
        assertEquals(listOf(30, 45, 60), times.map { it.seconds })
        assertEquals(20.0, times[0].best.value)
        assertEquals(listOf(1, 1, 1), stats.times(since = date(3)).map { it.workoutCount })
        assertNull(stats.estimatedMax)
    }

    @Test
    fun weightedTimeBestIsVolume() {
        val stats = ExerciseStats(
            sessions = listOf(
                ExerciseStats.Session(date = date(0), sets = listOf(PlannedSet(reps = 30, seconds = 60))),
                ExerciseStats.Session(date = date(1), sets = listOf(PlannedSet(reps = 25, seconds = 60, weightKg = 16.0))),
            ),
        )
        val best = stats.times()[0]
        assertTrue(best.isVolume)
        assertEquals(400.0, best.best.value)
        assertEquals(listOf(400.0), stats.points(ExerciseStats.Metric.BestSetVolume, seconds = 60).map { it.value })
        assertNull(stats.estimatedMax)
    }

    @Test
    fun catalogBestIsTheMostDoneTime() {
        val sets = listOf(
            PerformedSet(reps = 40, seconds = 90, workoutStartedAt = date(0)),
            PerformedSet(reps = 25, seconds = 60, workoutStartedAt = date(1)),
            PerformedSet(reps = 27, seconds = 60, workoutStartedAt = date(2)),
        )
        assertEquals(
            ExerciseSummary.Best.RepsIn(reps = 27, seconds = 60, kg = null),
            ExerciseSummary(sets = sets, measure = Measure.RepsAndTime).best,
        )
    }

    @Test
    fun setTimerElapsed() {
        val timer = ActiveWorkout.SetTimer(setID = uuid(), startedAt = day, targetSeconds = 60)
        assertEquals(48, timer.elapsedSeconds(day.plusMillis(48_400)))
        assertEquals(-12.0, timer.left(day.plusSeconds(72)))
        val stopped = timer.copy(stoppedAt = day.plusSeconds(30))
        assertEquals(30, stopped.elapsedSeconds(day.plusSeconds(100)))
    }

    @Test
    fun oldWorkoutFileHasNoTimer() {
        val workout = ActiveWorkout(name = "Old", startedAt = day)
        val json = CoreJson.parseToJsonElement(CoreJson.encodeToString(ActiveWorkout.serializer(), workout)).jsonObject
        val withoutTimer = JsonObject(json - "setTimer")
        val decoded = CoreJson.decodeFromJsonElement(ActiveWorkout.serializer(), withoutTimer)
        assertNull(decoded.setTimer)
    }
}

/** The free-standing Swift test of RepsInTimeTests.swift. */
class RepsInTimeTemplateCardTest {
    @Test
    fun templateCardShowsTheTimeOfRepsInTime() {
        // Saved from a workout: reps are the result, the card shows the planned time (D27).
        val summary = SetsSummary(listOf(PlannedSet(reps = 25, seconds = 60), PlannedSet(reps = 22, seconds = 60)))
        assertEquals(SetsSummary.Value.Seconds(60..60), summary.value)
        assertEquals(SetsSummary.Value.Reps(8..8), SetsSummary(listOf(PlannedSet(reps = 8))).value)
    }
}
