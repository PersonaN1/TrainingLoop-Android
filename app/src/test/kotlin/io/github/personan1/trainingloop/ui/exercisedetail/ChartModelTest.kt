package io.github.personan1.trainingloop.ui.exercisedetail

import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.ExerciseStats
import io.github.personan1.trainingloop.core.ExerciseStats.Metric
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.data.TEST_SDK
import io.github.personan1.trainingloop.data.day
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The chart's data mapping (iOS ExerciseStatsParts): periods, scales, marks, selection and texts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class ChartModelTest {
    private val utc = ZoneOffset.UTC
    private val resources: Resources get() = ApplicationProvider.getApplicationContext<android.content.Context>().resources

    /** 14 October 2026, 15:00 UTC. */
    private val now: Instant = ZonedDateTime.of(2026, 10, 14, 15, 0, 0, 0, utc).toInstant()

    private fun stats(vararg sessions: Pair<Instant, List<PlannedSet>>) =
        ExerciseStats(sessions.map { ExerciseStats.Session(it.first, it.second) })

    private fun weight(kg: Double, reps: Int = 5) = listOf(PlannedSet(reps = reps, weightKg = kg))

    private fun data(
        stats: ExerciseStats,
        period: ChartPeriod,
        metric: Metric = Metric.BestWeight,
        metrics: List<Metric> = listOf(Metric.BestWeight, Metric.Volume),
        timed: Boolean = false,
        seconds: Int? = null,
    ) = ChartData(stats, metrics, metric, period, timed, seconds, now, utc)

    // ---- Periods ----

    @Test
    fun periodStarts() {
        assertEquals(ZonedDateTime.of(2026, 10, 8, 0, 0, 0, 0, utc).toInstant(), ChartPeriod.Week.start(now, utc))
        assertEquals(ZonedDateTime.of(2026, 9, 14, 15, 0, 0, 0, utc).toInstant(), ChartPeriod.Month.start(now, utc))
        assertEquals(ZonedDateTime.of(2026, 7, 14, 15, 0, 0, 0, utc).toInstant(), ChartPeriod.ThreeMonths.start(now, utc))
        assertEquals(ZonedDateTime.of(2025, 10, 14, 15, 0, 0, 0, utc).toInstant(), ChartPeriod.Year.start(now, utc))
        assertNull(ChartPeriod.All.start(now, utc))
    }

    @Test
    fun periodKeepsItsPointsAndCountsTheChangeFromTheOneBefore() {
        val s = stats(day(1) to weight(60.0), day(9) to weight(70.0), day(12) to weight(65.0))
        val week = data(s, ChartPeriod.Week)
        assertEquals(listOf(1, 2), week.points.map { it.session })
        assertEquals(0, week.before?.session)
        assertEquals(0, week.changeBase?.session)
        // The axis runs from the period's start to the end of today.
        assertEquals(ChartPeriod.Week.start(now, utc), week.dateStart)
        assertEquals(ZonedDateTime.of(2026, 10, 15, 0, 0, 0, 0, utc).toInstant(), week.dateEnd)

        val all = data(s, ChartPeriod.All)
        assertEquals(3, all.points.size)
        assertNull(all.before)
        // Without a point before the period the change counts from the first one.
        assertEquals(0, all.changeBase?.session)
        assertEquals(day(1), all.dateStart)
        // The record is the peak.
        assertEquals(listOf(false, true, false), all.points.map { it.isRecord })
    }

    @Test
    fun aSinglePointHasNoChange() {
        val single = data(stats(day(12) to weight(60.0)), ChartPeriod.All)
        assertNull(single.changeBase)
    }

    @Test
    fun aMetricMissingFromTheChoicesFallsBackToTheFirst() {
        val s = stats(day(12) to listOf(PlannedSet(reps = 10)))
        val d = data(s, ChartPeriod.All, metric = Metric.BestWeight, metrics = listOf(Metric.MaxReps, Metric.TotalReps))
        assertEquals(Metric.MaxReps, d.shownMetric)
        assertEquals(10.0, d.points.single().value)
    }

    @Test
    fun timedChartsShowOneSetTimeAndDropSetVolumeWithoutWeight() {
        val s = stats(
            day(10) to listOf(PlannedSet(reps = 20, seconds = 60), PlannedSet(reps = 30, seconds = 90)),
            day(12) to listOf(PlannedSet(reps = 25, seconds = 60), PlannedSet(reps = 8, seconds = 30, weightKg = 16.0)),
        )
        val metrics = listOf(Metric.BestSetVolume, Metric.MaxReps)
        // Nothing chosen: the most done time (60 s), done without weight, so its chart is reps.
        val d = data(s, ChartPeriod.All, metric = Metric.BestSetVolume, metrics = metrics, timed = true)
        assertEquals(60, d.shownSeconds)
        assertEquals(listOf(Metric.MaxReps), d.shownMetrics)
        assertEquals(listOf(20.0, 25.0), d.points.map { it.value })
        assertEquals(listOf(PlannedSet(reps = 25, seconds = 60)), d.sessionSets(d.points.last()))

        // A weighted time keeps its set volume.
        val weighted = data(s, ChartPeriod.All, metric = Metric.BestSetVolume, metrics = metrics, timed = true, seconds = 30)
        assertEquals(30, weighted.shownSeconds)
        assertEquals(Metric.BestSetVolume, weighted.shownMetric)
        assertEquals(listOf(128.0), weighted.points.map { it.value })

        // A chosen time the period doesn't have: the period's most done one.
        val gone = data(s, ChartPeriod.All, metrics = metrics, timed = true, seconds = 45)
        assertEquals(60, gone.shownSeconds)
    }

    @Test
    fun timedChartWithoutTimesInThePeriodIsEmpty() {
        val s = stats(day(1) to listOf(PlannedSet(reps = 20, seconds = 60)))
        val d = data(s, ChartPeriod.Week, metric = Metric.MaxReps, metrics = listOf(Metric.MaxReps), timed = true)
        assertTrue(d.times.isEmpty())
        assertNull(d.shownSeconds)
        assertTrue(d.points.isEmpty())
    }

    // ---- Scales ----

    @Test
    fun yAxisRoundsToNiceSteps() {
        // The App Store chart: 60 to 82.5 kg gives 50…90 by 10.
        val axis = YAxis(listOf(60.0, 82.5), whole = false)
        assertEquals(50.0, axis.lower)
        assertEquals(90.0, axis.upper)
        assertEquals(listOf(50.0, 60.0, 70.0, 80.0, 90.0), axis.marks)
    }

    @Test
    fun yAxisCentresAFlatLineAndKeepsCountsWhole() {
        val flat = YAxis(listOf(5.0), whole = true)
        assertEquals(listOf(3.0, 4.0, 5.0, 6.0, 7.0), flat.marks)
        val counts = YAxis(listOf(1.0, 2.0), whole = true)
        assertTrue(counts.marks.all { it == Math.floor(it) })
        assertTrue(counts.lower >= 0)
        val steps = YAxis(listOf(1.0, 7.0), whole = true)
        assertEquals(listOf(0.0, 2.0, 4.0, 6.0, 8.0), steps.marks)
    }

    @Test
    fun niceStepIsOneTwoOrFiveTimesAPowerOfTen() {
        assertEquals(1.0, YAxis.niceStep(0.0))
        assertEquals(2.0, YAxis.niceStep(1.3))
        assertEquals(5.0, YAxis.niceStep(4.2))
        assertEquals(10.0, YAxis.niceStep(7.3))
        assertEquals(500.0, YAxis.niceStep(320.0))
    }

    @Test
    fun poundsAreChartedInPounds() {
        val d = data(stats(day(12) to weight(100.0)), ChartPeriod.All)
        val axis = d.yAxis(WeightUnit.Lb)
        assertTrue(axis.upper > 220.0, "100 kg is about 220 lb")
        assertEquals(100.0, Metric.BestWeight.display(100.0, WeightUnit.Kg))
        assertEquals(10.0, Metric.MaxReps.display(10.0, WeightUnit.Lb))
    }

    @Test
    fun tonnesOnlyForKilogramVolumesFromATonne() {
        val big = data(stats(day(12) to weight(100.0, reps = 10), day(13) to weight(50.0)), ChartPeriod.All, metric = Metric.Volume)
        assertTrue(big.tonnes(WeightUnit.Kg))
        assertTrue(!big.tonnes(WeightUnit.Lb))
        val small = data(stats(day(12) to weight(50.0)), ChartPeriod.All, metric = Metric.Volume)
        assertTrue(!small.tonnes(WeightUnit.Kg))
    }

    @Test
    fun geometryMapsDatesAndValuesBothWays() {
        val g = ChartGeometry(10f, 0f, 110f, 100f, day(1), day(11), lower = 50.0, upper = 90.0)
        assertEquals(10f, g.x(day(1)))
        assertEquals(60f, g.x(day(6)), 0.001f)
        assertEquals(110f, g.x(day(11)))
        assertEquals(100f, g.y(50.0))
        assertEquals(0f, g.y(90.0))
        assertEquals(50f, g.y(70.0))
        assertEquals(day(6), g.dateAt(60f))
        // Outside the plot: clamped to the axis.
        assertEquals(day(1), g.dateAt(-40f))
        assertEquals(day(11), g.dateAt(500f))
    }

    // ---- Marks ----

    @Test
    fun threeMonthsAreLabelledOnMonthStarts() {
        val d = data(stats(day(1) to weight(60.0)), ChartPeriod.ThreeMonths)
        val marks = d.xMarks().map { it.date.atZone(utc).toLocalDate().toString() }
        assertEquals(listOf("2026-08-01", "2026-09-01", "2026-10-01"), marks)
    }

    @Test
    fun aWeekIsLabelledEveryOtherDayAndTodayAtTheEnd() {
        val d = data(stats(day(12) to weight(60.0)), ChartPeriod.Week)
        val marks = d.xMarks()
        assertEquals(
            listOf("2026-10-08T12:00Z", "2026-10-10T12:00Z", "2026-10-12T12:00Z"),
            marks.dropLast(1).map { it.date.atZone(utc).toString() },
        )
        assertTrue(marks.last().atEnd)
        assertEquals(d.dateEnd, marks.last().date)
        assertEquals(now, marks.last().labelDate)
    }

    @Test
    fun automaticMarksStayFew() {
        for (period in listOf(ChartPeriod.Month, ChartPeriod.Year)) {
            val d = data(stats(day(1) to weight(60.0)), period)
            val marks = d.xMarks()
            assertTrue(marks.size in 2..4, "$period: ${marks.size}")
            assertTrue(marks.all { it.date >= d.dateStart && it.date <= d.dateEnd })
        }
        val years = automaticMarks(day(1).minusSeconds(86_400L * 365 * 7), day(1), utc)
        assertTrue(years.size in 2..4)
        assertTrue(years.all { it.date.atZone(utc).dayOfYear == 1 })
    }

    @Test
    fun labelsStayInsideThePlot() {
        assertEquals(0f, clampLabel(center = 5f, width = 40f, minX = 0f, maxX = 100f))
        assertEquals(60f, clampLabel(center = 95f, width = 40f, minX = 0f, maxX = 100f))
        assertEquals(30f, clampLabel(center = 50f, width = 40f, minX = 0f, maxX = 100f))
    }

    // ---- Selection ----

    @Test
    fun selectionPicksTheNearestPointAndASecondTapLetsGo() {
        val points = data(stats(day(1) to weight(60.0), day(5) to weight(65.0), day(9) to weight(70.0)), ChartPeriod.All).points
        assertEquals(1, ChartSelection.nearest(points, day(6))?.session)
        assertEquals(2, ChartSelection.nearest(points, day(30))?.session)
        assertNull(ChartSelection.nearest(points, null))
        assertNull(ChartSelection.nearest(emptyList(), day(1)))

        val first = ChartSelection.tap(points, selected = null, tapped = day(4))
        assertEquals(day(4), first)
        // Near the same workout again: deselects.
        assertNull(ChartSelection.tap(points, selected = first, tapped = day(5)))
        // Another workout: moves there.
        assertEquals(day(8), ChartSelection.tap(points, selected = first, tapped = day(8)))
    }

    // ---- Line ----

    @Test
    fun monotoneLineDoesNotOvershoot() {
        val xs = floatArrayOf(0f, 10f, 20f, 30f, 40f)
        val ys = floatArrayOf(100f, 80f, 80f, 50f, 60f)
        val m = monotoneTangents(xs, ys)
        // A flat stretch stays flat, and a turn has a level tangent.
        assertEquals(0f, m[1])
        assertEquals(0f, m[2])
        assertEquals(0f, m[3])
        // Falling into the first point: a falling tangent.
        assertTrue(m[0] < 0f)
        assertTrue(monotoneTangents(floatArrayOf(0f), floatArrayOf(1f)).single() == 0f)
        // Steep then flat: limited so the curve stays between its points.
        val steep = monotoneTangents(floatArrayOf(0f, 1f, 2f), floatArrayOf(0f, 100f, 101f))
        assertTrue(steep[1] <= 3 * 100f && steep[1] <= 3 * 1f + 1e-3f)
    }

    // ---- Texts ----

    @Test
    fun metricTexts() {
        assertEquals("80 kg", DetailFormat.metricText(resources, Metric.BestWeight, 80.0, WeightUnit.Kg))
        assertEquals("2,640 kg", DetailFormat.metricText(resources, Metric.Volume, 2640.0, WeightUnit.Kg))
        assertEquals("no weight", DetailFormat.volume(resources, 0.0, WeightUnit.Kg))
        assertEquals("15 reps", DetailFormat.metricText(resources, Metric.MaxReps, 15.0, WeightUnit.Kg))
        assertEquals("1:30", DetailFormat.metricText(resources, Metric.MaxSeconds, 90.0, WeightUnit.Kg))
        assertEquals("2.4 t", DetailFormat.axisText(resources, Metric.Volume, 2400.0, WeightUnit.Kg, tonnes = true))
        assertEquals("3 t", DetailFormat.axisText(resources, Metric.Volume, 3000.0, WeightUnit.Kg, tonnes = true))
        assertEquals("800 kg", DetailFormat.axisText(resources, Metric.Volume, 800.0, WeightUnit.Kg, tonnes = false))
        assertEquals("▲ 7.5 kg", DetailFormat.changeText(resources, Metric.BestWeight, 7.5, WeightUnit.Kg))
        assertEquals("▼ 3 reps", DetailFormat.changeText(resources, Metric.TotalReps, -3.0, WeightUnit.Kg))
        assertNull(DetailFormat.changeText(resources, Metric.BestWeight, 0.0, WeightUnit.Kg))
        assertEquals("▲ 7.5 kg over 3 months", DetailFormat.periodChange(resources, ChartPeriod.ThreeMonths, "▲ 7.5 kg"))
        assertEquals(93.3, DetailFormat.rounded1(93.333))
    }

    @Test
    fun weightedRepsTilesInDesignOrder() {
        val s = stats(day(1) to weight(60.0, reps = 8), day(5) to weight(82.5, reps = 8))
        val tiles = recordTiles(resources, TileExercise(Measure.Reps, true, Equipment.Barbell), s, WeightUnit.Kg, now, utc)
        assertEquals(listOf("Best Weight", "Est. 1RM", "Workout Volume", "Max Reps", "Workouts"), tiles.map { it.title })
        assertEquals("82.5 kg × 8", tiles[0].value)
        assertEquals("≈ 104.5 kg", tiles[1].value)
        assertTrue(tiles[1].info)
        assertEquals("82.5 kg × 8 · ${tiles[0].caption}", tiles[1].caption)
        assertEquals("660 kg", tiles[2].value)
        assertEquals("2", tiles[4].value)
        assertTrue(tiles[4].caption.startsWith("since "))
    }

    @Test
    fun timedTilesAreTheMostDoneTimesShortestFirst() {
        val s = stats(
            day(1) to listOf(PlannedSet(reps = 20, seconds = 60), PlannedSet(reps = 30, seconds = 90)),
            day(2) to listOf(PlannedSet(reps = 22, seconds = 60), PlannedSet(reps = 10, seconds = 30)),
            day(3) to listOf(PlannedSet(reps = 21, seconds = 60), PlannedSet(reps = 5, seconds = 20), PlannedSet(reps = 31, seconds = 90)),
        )
        val tiles = recordTiles(resources, TileExercise(Measure.RepsAndTime, false, Equipment.Bodyweight), s, WeightUnit.Kg, now, utc)
        // Most done: 60 s (3), 90 s (2), then 30 s and 20 s once each, the later (20 s) first.
        assertEquals(listOf("20 s", "60 s", "1:30", "Workouts"), tiles.map { it.title })
        assertEquals("22", tiles[1].value)
        assertTrue(recordTiles(resources, TileExercise(Measure.Reps, true, Equipment.Barbell), stats(), WeightUnit.Kg).isEmpty())
    }
}
