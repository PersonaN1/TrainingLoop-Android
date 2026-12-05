package io.github.personan1.trainingloop.core

import java.time.Instant
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** Reps in a set time over a long generated history, checked against a plain recount (SPEC D27). */
class RepsInTimeStressTest {
    private companion object {
        val day: Instant = date(1_800_000_000)

        /**
         * `count` workouts every 1–3 days: 1–5 sets each, times rotating with a long tail, some with a
         * kettlebell, some split by side, some with a side left empty.
         */
        fun history(seed: ULong, count: Int, weighted: Boolean, split: Boolean): List<ExerciseStats.Session> {
            val random = Generator(seed)
            val times = listOf(60, 60, 60, 45, 45, 30, 30, 90, 120, 20, 15, 1, 3599)
            var date = day
            return (0 until count).map {
                date = date.plusSeconds(random.next(1..3) * 86_400L)
                val sets = (0 until random.next(1..5)).map {
                    val seconds = times[random.next(0..times.size - 1)]
                    val reps = if (random.chance(3)) 0 else random.next(1..60)
                    val kg: Double? = if (weighted && random.chance(70)) (random.next(2..12) * 4).toDouble() else null
                    if (!(split && random.chance(30))) {
                        PlannedSet(reps = reps, seconds = seconds, weightKg = kg)
                    } else {
                        val rightReps: Int? = if (random.chance(15)) null else random.next(1..60)
                        val rightSeconds: Int? = if (random.chance(15)) null else seconds
                        PlannedSet(
                            reps = reps, seconds = seconds, weightKg = kg,
                            right = PlannedSet.Side(reps = rightReps, seconds = rightSeconds, weightKg = kg),
                        )
                    }
                }
                ExerciseStats.Session(date = date, sets = sets)
            }
        }

        // MARK: The plain recount

        /** The best of each per-time metric in one workout, on the better side. */
        fun bests(sets: List<PlannedSet>): Map<RecordMetric, Double> {
            val result = mutableMapOf<RecordMetric, Double>()
            for (set in sets) {
                for (side in set.sides) {
                    val reps = side.reps ?: continue
                    if (reps <= 0) continue
                    val seconds = side.seconds ?: set.seconds!!
                    val kg = side.weightKg ?: 0.0
                    val metric: RecordMetric = if (kg > 0) RecordMetric.SetVolumeIn(seconds) else RecordMetric.RepsIn(seconds)
                    result[metric] = max(result[metric] ?: 0.0, if (kg > 0) kg * reps else reps.toDouble())
                }
            }
            return result
        }

        fun volume(sets: List<PlannedSet>): Double =
            sets.flatMap { it.sides }.fold(0.0) { sum, side -> sum + (side.weightKg ?: 0.0) * (side.reps ?: 0) }
    }

    /** A fixed pseudo-random sequence, so a failure repeats. */
    private class Generator(var state: ULong) {
        fun next(range: IntRange): Int {
            state = state * 6_364_136_223_846_793_005uL + 1_442_695_040_888_963_407uL
            return range.first + ((state shr 33) % (range.last - range.first + 1).toULong()).toInt()
        }

        fun chance(percent: Int): Boolean = next(0..99) < percent
    }

    private data class Args(val seed: ULong, val weighted: Boolean, val split: Boolean)

    /** Swift parameterised test: one run per argument triple. */
    @Test
    fun recordsMatchARecount() {
        for (args in listOf(Args(1uL, false, false), Args(2uL, true, false), Args(3uL, false, true), Args(4uL, true, true), Args(5uL, true, true))) {
            val sessions = history(args.seed, count = 300, weighted = args.weighted, split = args.split)
            val records = PersonalBests.records(sessions.map { it.sets })
            val before = mutableMapOf<RecordMetric, Double>()
            var bestVolume: Double? = null
            var recordCount = 0
            for ((index, session) in sessions.withIndex()) {
                val workout = bests(session.sets)
                val expected = workout.filter { (metric, value) -> before[metric]?.let { value > it } ?: false }.keys
                val lines = records[index].lines.filter { it.metric != RecordMetric.Volume }
                assertEquals(expected, lines.map { it.metric }.toSet(), "$args workout $index")
                assertEquals(expected.size, lines.size)
                // The set behind each line reached the workout's best of it.
                for (line in lines) {
                    val set = session.sets[line.setIndex!!]
                    assertEquals(workout[line.metric], RecordMetric.values(set)[line.metric])
                }
                // Never a record of another measure.
                for (line in records[index].lines) {
                    when (line.metric) {
                        is RecordMetric.RepsIn, is RecordMetric.SetVolumeIn, RecordMetric.Volume -> Unit
                        else -> fail("unexpected ${line.metric} in workout $index")
                    }
                }
                val volume = volume(session.sets)
                val volumeRecord = volume > 0 && bestVolume?.let { volume > it + 1e-6 } == true
                assertEquals(volumeRecord, records[index].lines.any { it.metric == RecordMetric.Volume }, "$args volume $index")
                if (volume > 0) bestVolume = max(bestVolume ?: 0.0, volume)
                for ((metric, value) in workout) before[metric] = max(before[metric] ?: 0.0, value)
                recordCount += lines.size
            }
            // The data is meant to break records now and then, not never.
            assertTrue(recordCount > 10, "$args")
        }
    }

    /** Swift parameterised test: seeds 11, 12, 13. */
    @Test
    fun chartAndTimesMatchARecount() {
        for (seed in listOf(11uL, 12uL, 13uL)) {
            val sessions = history(seed, count = 200, weighted = true, split = true)
            val stats = ExerciseStats(sessions = sessions)
            val allTimes = sessions.flatMap { session -> session.sets.mapNotNull { it.seconds } }.toSet()
            val times = stats.times()
            assertEquals(allTimes, times.map { it.seconds }.toSet())

            for (time in times) {
                val ofTime = stats.sessions.filter { session -> session.sets.any { it.seconds == time.seconds } }
                assertEquals(ofTime.size, time.workoutCount)
                assertEquals(ofTime.lastOrNull()?.date, time.lastDate)
                val sides = ofTime.flatMap { session -> session.sets.filter { it.seconds == time.seconds }.flatMap { it.sides } }
                val volumes = sides.map { (it.weightKg ?: 0.0) * (it.reps ?: 0) }
                assertEquals(volumes.any { it > 0 }, time.isVolume)
                val best = if (time.isVolume) volumes.max() else (sides.mapNotNull { it.reps }.maxOrNull() ?: 0).toDouble()
                assertEquals(best, time.best.value, "seed $seed: ${time.seconds} s")

                // One point per workout of the time, the most reps of it; the first peak is the record.
                val points = stats.points(ExerciseStats.Metric.MaxReps, seconds = time.seconds)
                val expected = ofTime.mapNotNull { session ->
                    val reps = session.sets.filter { it.seconds == time.seconds }.flatMap { it.sides }.mapNotNull { it.reps }.maxOrNull() ?: 0
                    if (reps > 0) reps.toDouble() else null
                }
                assertEquals(expected, points.map { it.value })
                val peak = expected.maxOrNull()
                if (peak != null) {
                    assertEquals(listOf(peak), points.filter { it.isRecord }.map { it.value })
                    assertEquals(expected.indexOf(peak), points.indexOfFirst { it.isRecord })
                }
            }
            // Most done first, of equals the latest, then the shortest.
            for ((lhs, rhs) in times.zipWithNext()) {
                val order = compareBy<ExerciseStats.TimeBest>({ it.workoutCount }, { it.lastDate }, { -it.seconds })
                assertTrue(order.compare(lhs, rhs) > 0, "seed $seed: $lhs before $rhs")
            }
            // A period keeps its own counts.
            val since = stats.sessions[stats.sessions.size - 20].date
            for (time in stats.times(since = since)) {
                assertEquals(
                    stats.sessions.takeLast(20).count { session -> session.sets.any { it.seconds == time.seconds } },
                    time.workoutCount,
                )
            }
            assertNull(stats.estimatedMax)
        }
    }

    /** Swift parameterised test: seeds 21–24. */
    @Test
    fun catalogPicksTheChartsFirstTime() {
        for (seed in listOf(21uL, 22uL, 23uL, 24uL)) {
            val sessions = history(seed, count = 80, weighted = seed % 2uL == 0uL, split = false)
            val performed = sessions.flatMap { session ->
                session.sets.map {
                    PerformedSet(reps = it.reps, seconds = it.seconds, weightKg = it.weightKg, workoutStartedAt = session.date)
                }
            }
            val summary = ExerciseSummary(sets = performed, measure = Measure.RepsAndTime)
            val first = ExerciseStats(sessions = sessions).times()[0]
            val best = summary.best as? ExerciseSummary.Best.RepsIn ?: fail("no best")
            assertEquals(first.seconds, best.seconds)
            assertEquals(sessions.size, summary.workoutCount)
            if (first.isVolume) {
                assertEquals(first.best.value, (best.kg ?: 0.0) * best.reps)
            } else {
                assertEquals(first.best.value, best.reps.toDouble())
            }
        }
    }

    // MARK: Edge cases

    @Test
    fun firstWorkoutAndNewTimeSetNoRecords() {
        val records = PersonalBests.records(
            listOf(
                listOf(PlannedSet(reps = 20, seconds = 60), PlannedSet(reps = 25, seconds = 60)),
                // 45 s is new: nothing to beat yet.
                listOf(PlannedSet(reps = 30, seconds = 45), PlannedSet(reps = 21, seconds = 60)),
                listOf(PlannedSet(reps = 31, seconds = 45), PlannedSet(reps = 25, seconds = 60), PlannedSet(reps = 26, seconds = 60)),
            ),
        )
        assertTrue(records[0].isEmpty)
        assertTrue(records[1].isEmpty)
        assertEquals(listOf<RecordMetric>(RecordMetric.RepsIn(seconds = 45), RecordMetric.RepsIn(seconds = 60)), records[2].lines.map { it.metric })
        assertEquals(listOf<Int?>(0, 2), records[2].lines.map { it.setIndex })
        assertEquals(setOf(0, 2), records[2].setIndices)
    }

    @Test
    fun aTieIsNoRecord() {
        val records = PersonalBests.records(listOf(listOf(PlannedSet(reps = 25, seconds = 60)), listOf(PlannedSet(reps = 25, seconds = 60))))
        assertTrue(records[1].isEmpty)
    }

    @Test
    fun zeroRepsAndZeroWeight() {
        assertTrue(RecordMetric.values(PlannedSet(reps = 0, seconds = 60)).isEmpty())
        assertTrue(RecordMetric.values(PlannedSet(reps = 0, seconds = 60, weightKg = 16.0)).isEmpty())
        assertEquals(
            mapOf<RecordMetric, Double>(RecordMetric.RepsIn(seconds = 60) to 20.0),
            RecordMetric.values(PlannedSet(reps = 20, seconds = 60, weightKg = 0.0)),
        )
        val stats = ExerciseStats(sessions = listOf(ExerciseStats.Session(date = day, sets = listOf(PlannedSet(reps = 0, seconds = 60)))))
        assertTrue(stats.points(ExerciseStats.Metric.MaxReps, seconds = 60).isEmpty())
        assertNull(stats.times().firstOrNull()?.best?.set)
    }

    @Test
    fun splitSideWithoutAValueStaysInItsTime() {
        // The right side lost its time, or has no reps: still reps at 60 s, never max time or max reps.
        val noTime = PlannedSet(reps = 20, seconds = 60, right = PlannedSet.Side(reps = 24, seconds = null))
        assertEquals(mapOf<RecordMetric, Double>(RecordMetric.RepsIn(seconds = 60) to 24.0), RecordMetric.values(noTime))
        val noReps = PlannedSet(reps = 20, seconds = 60, right = PlannedSet.Side(reps = null, seconds = 60))
        assertEquals(mapOf<RecordMetric, Double>(RecordMetric.RepsIn(seconds = 60) to 20.0), RecordMetric.values(noReps))
        val weighted = PlannedSet(
            reps = 20, seconds = 60, weightKg = 16.0,
            right = PlannedSet.Side(reps = 18, seconds = 60, weightKg = 20.0),
        )
        assertEquals(mapOf<RecordMetric, Double>(RecordMetric.SetVolumeIn(seconds = 60) to 360.0), RecordMetric.values(weighted))
    }

    @Test
    fun withAndWithoutWeightAtOneTime() {
        val records = PersonalBests.records(
            listOf(
                listOf(PlannedSet(reps = 30, seconds = 60), PlannedSet(reps = 25, seconds = 60, weightKg = 16.0)),
                // More reps without the kettlebell, a heavier set with it.
                listOf(PlannedSet(reps = 32, seconds = 60), PlannedSet(reps = 22, seconds = 60, weightKg = 20.0)),
            ),
        )
        assertEquals(
            setOf(RecordMetric.RepsIn(seconds = 60), RecordMetric.SetVolumeIn(seconds = 60), RecordMetric.Volume),
            records[1].lines.map { it.metric }.toSet(),
        )
        val stats = ExerciseStats(
            sessions = listOf(
                ExerciseStats.Session(
                    date = day,
                    sets = listOf(PlannedSet(reps = 30, seconds = 60), PlannedSet(reps = 25, seconds = 60, weightKg = 16.0)),
                ),
            ),
        )
        // The tile and chart of a weighted time show the set's volume.
        assertTrue(stats.times()[0].isVolume)
        assertEquals(400.0, stats.times()[0].best.value)
        assertEquals(listOf(400.0), stats.points(ExerciseStats.Metric.BestSetVolume, seconds = 60).map { it.value })
        assertEquals(listOf(30.0), stats.points(ExerciseStats.Metric.MaxReps, seconds = 60).map { it.value })
    }

    @Test
    fun workoutVolumeAddsEveryTime() {
        val records = PersonalBests.records(
            listOf(
                listOf(PlannedSet(reps = 25, seconds = 60, weightKg = 16.0)),
                // Less per set, more in all: only the workout's volume.
                listOf(PlannedSet(reps = 15, seconds = 30, weightKg = 16.0), PlannedSet(reps = 12, seconds = 30, weightKg = 16.0)),
            ),
        )
        assertEquals(listOf<RecordMetric>(RecordMetric.Volume), records[1].lines.map { it.metric })
        assertEquals(432.0, records[1].lines[0].volumeKg)
    }

    @Test
    fun manyTimesStayApart() {
        val seconds = listOf(10, 15, 20, 30, 40, 45, 60, 75, 90, 120)
        val sessions = seconds.mapIndexed { index, time ->
            ExerciseStats.Session(
                date = day.plusSeconds(index * 86_400L),
                sets = List(index % 3 + 1) { PlannedSet(reps = 10 + index, seconds = time) },
            )
        } + ExerciseStats.Session(date = day.plusSeconds(20 * 86_400L), sets = listOf(PlannedSet(reps = 5, seconds = 15)))
        val stats = ExerciseStats(sessions = sessions)
        // 15 s twice; the rest once, latest first.
        assertEquals(listOf(15, 120, 90, 75, 60, 45, 40, 30, 20, 10), stats.times().map { it.seconds })
        assertEquals(11.0, stats.times().firstOrNull()?.best?.value)
        // Each time is its own line.
        for (time in seconds) {
            assertEquals(if (time == 15) 2 else 1, stats.points(ExerciseStats.Metric.MaxReps, seconds = time).size)
        }
        assertTrue(stats.times(since = day.plusSeconds(30 * 86_400L)).isEmpty())
    }

    @Test
    fun extremeTimes() {
        val bests = PersonalBests(workouts = listOf(listOf(PlannedSet(reps = 1, seconds = 1)), listOf(PlannedSet(reps = 999, seconds = 3599))))
        assertEquals(setOf<RecordMetric>(RecordMetric.RepsIn(seconds = 1)), bests.add(PlannedSet(reps = 2, seconds = 1)))
        assertTrue(bests.add(PlannedSet(reps = 999, seconds = 3599)).isEmpty())
        // Ranks keep their order on the summary: reps first, weighted after, each by time.
        assertTrue(RecordMetric.RepsIn(seconds = 3599).rank < RecordMetric.SetVolumeIn(seconds = 1).rank)
        assertTrue(RecordMetric.Volume.rank < RecordMetric.RepsIn(seconds = 1).rank)
    }

    @Test
    fun templateFromAWorkoutPlansTheTime() {
        // Mixed times saved from a workout: the card shows the time range.
        val summary = SetsSummary(listOf(PlannedSet(reps = 25, seconds = 45), PlannedSet(reps = 22, seconds = 60), PlannedSet(seconds = 30)))
        assertEquals(SetsSummary.Value.Seconds(30..60), summary.value)
    }
}
