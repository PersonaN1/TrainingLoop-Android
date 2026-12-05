package io.github.personan1.trainingloop.ui.workout

import android.content.Context
import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import io.github.personan1.trainingloop.core.ActiveWorkout
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.RecordMetric
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.core.WorkoutRecords
import io.github.personan1.trainingloop.data.TEST_SDK
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class WorkoutFormatTest {
    private val resources: Resources get() = ApplicationProvider.getApplicationContext<Context>().resources

    private fun exercise(vararg sets: ActiveWorkout.SetRow) =
        ActiveWorkout.Exercise(exerciseID = UUID.randomUUID(), restSeconds = 60, sets = sets.toList())

    private fun row(planned: PlannedSet, previous: PlannedSet? = null, done: Boolean = false): ActiveWorkout.SetRow {
        val row = ActiveWorkout.SetRow(planned = planned, previous = previous)
        return if (done) row.copy(doneAt = Instant.EPOCH) else row
    }

    @Test
    fun clocks() {
        assertEquals("1:30", WorkoutFormat.restTime(90.0))
        // Counts down whole seconds: 89.2 s left still reads 1:30.
        assertEquals("1:30", WorkoutFormat.restTime(89.2))
        assertEquals("0:00", WorkoutFormat.restTime(0.0))
        assertEquals("0:45", WorkoutFormat.setTimerTime(44.5))
        // Past zero a set on time counts on with "+".
        assertEquals("+0:03", WorkoutFormat.setTimerTime(-3.2))
        val start = Instant.parse("2026-10-05T10:00:00Z")
        assertEquals("0:00", WorkoutFormat.elapsed(start, start.minusSeconds(5)))
        assertEquals("12:05", WorkoutFormat.elapsed(start, start.plusSeconds(725)))
        assertEquals("1:02:05", WorkoutFormat.elapsed(start, start.plusSeconds(3725)))
    }

    @Test
    fun durations() {
        assertEquals("45 min", WorkoutFormat.duration(resources, 45 * 60 + 30))
        assertTrue(WorkoutFormat.duration(resources, 3600 + 5 * 60).startsWith("1 hr"))
    }

    @Test
    fun volumeTotals() {
        assertEquals("950 kg", WorkoutFormat.totalVolume(resources, 950.0, WeightUnit.Kg))
        assertEquals("36.4 t", WorkoutFormat.totalVolume(resources, 36_400.0, WeightUnit.Kg))
        assertEquals("1 t", WorkoutFormat.totalVolume(resources, 1_000.0, WeightUnit.Kg))
        assertEquals("2,205 lb", WorkoutFormat.totalVolume(resources, 1_000.0, WeightUnit.Lb))
    }

    @Test
    fun volumeCountsTickedSetsAndBothSides() {
        val single = ActiveWorkout.Item.Exercise(
            exercise(row(PlannedSet(reps = 5, weightKg = 100.0), done = true), row(PlannedSet(reps = 5, weightKg = 100.0))),
        )
        val sides = ActiveWorkout.Item.Exercise(
            exercise(ActiveWorkout.SetRow(planned = PlannedSet(reps = 10, weightKg = 10.0), previous = null, doneAt = Instant.EPOCH, bySide = true)),
        )
        val workout = ActiveWorkout(name = "W", startedAt = Instant.EPOCH, items = listOf(single, sides))
        assertEquals(500.0 + 200.0, WorkoutFormat.volume(workout.doneItems))
    }

    @Test
    fun lastTimeColumn() {
        val unit = WeightUnit.Kg
        assertEquals("–", WorkoutFormat.lastTime(resources, row(PlannedSet(reps = 5)), SetSide.Whole, true, unit))
        assertEquals("60 × 8", WorkoutFormat.lastTime(resources, row(PlannedSet(), PlannedSet(reps = 8, weightKg = 60.0)), SetSide.Whole, true, unit))
        assertEquals("× 8", WorkoutFormat.lastTime(resources, row(PlannedSet(), PlannedSet(reps = 8)), SetSide.Whole, false, unit))
        assertEquals("45 s", WorkoutFormat.lastTime(resources, row(PlannedSet(), PlannedSet(seconds = 45)), SetSide.Whole, false, unit))
        assertEquals("25/60 s", WorkoutFormat.lastTime(resources, row(PlannedSet(), PlannedSet(reps = 25, seconds = 60)), SetSide.Whole, false, unit))
        assertEquals(
            "24 × 8\n20 s",
            WorkoutFormat.lastTime(resources, row(PlannedSet(), PlannedSet(reps = 8, seconds = 20, weightKg = 24.0)), SetSide.Whole, true, unit),
        )
        // A split set last time: each line shows its own side.
        val split = PlannedSet(reps = 10, weightKg = 12.0, right = PlannedSet.Side(reps = 8, weightKg = 12.0))
        assertEquals("12 × 10", WorkoutFormat.lastTime(resources, row(PlannedSet(), split), SetSide.Left, true, unit))
        assertEquals("12 × 8", WorkoutFormat.lastTime(resources, row(PlannedSet(), split), SetSide.Right, true, unit))
    }

    @Test
    fun updatingOneSideKeepsTheOther() {
        val entered = PlannedSet(reps = 10, weightKg = 12.0, right = PlannedSet.Side(reps = 8, weightKg = 12.0))
        val left = WorkoutFormat.updateEntered(entered, SetSide.Left) { it.copy(reps = 11) }
        assertEquals(11, left.reps)
        assertEquals(PlannedSet.Side(reps = 8, weightKg = 12.0), left.right)
        val right = WorkoutFormat.updateEntered(entered, SetSide.Right) { it.copy(weightKg = 14.0) }
        assertEquals(10, right.reps)
        assertEquals(PlannedSet.Side(reps = 8, weightKg = 14.0), right.right)
        // Nothing typed on the right yet: only the changed field.
        val fresh = WorkoutFormat.updateEntered(PlannedSet(bothSides = true), SetSide.Right) { it.copy(reps = 9) }
        assertEquals(PlannedSet.Side(reps = 9), fresh.right)
    }

    @Test
    fun narrowColumnsOnlyForThreeFields() {
        assertTrue(WorkoutFormat.isNarrow(Measure.RepsAndTime, weighted = true))
        assertFalse(WorkoutFormat.isNarrow(Measure.RepsAndTime, weighted = false))
        assertFalse(WorkoutFormat.isNarrow(Measure.Reps, weighted = true))
    }

    @Test
    fun supersetRoundFollowsTheNextSet() {
        val a = exercise(row(PlannedSet(reps = 5), done = true), row(PlannedSet(reps = 5)), row(PlannedSet(reps = 5)))
        val b = exercise(row(PlannedSet(reps = 5), done = true), row(PlannedSet(reps = 5)), row(PlannedSet(reps = 5)))
        val superset = ActiveWorkout.Item.Superset(ActiveWorkout.Superset(exercises = listOf(a, b), restWithinSeconds = 0, restAfterSeconds = 90))
        val workout = ActiveWorkout(name = "W", startedAt = Instant.EPOCH, items = listOf(superset))
        assertEquals(2 to 3, WorkoutFormat.supersetRound(workout, 0))
        val done = workout.copy(items = listOf(ActiveWorkout.Item.Superset(superset.superset.copy(
            exercises = listOf(a, b).map { e -> e.copy(sets = e.sets.map { it.copy(doneAt = Instant.EPOCH) }) },
        ))))
        assertEquals(3 to 3, WorkoutFormat.supersetRound(done, 0))
        assertNull(WorkoutFormat.nextText(resources, done, io.github.personan1.trainingloop.ui.common.ExerciseLookup.Empty))
    }

    @Test
    fun recordTexts() {
        val record = WorkoutRecords.Record(UUID.randomUUID(), RecordMetric.Weight, PlannedSet(reps = 5, weightKg = 100.0), null)
        assertEquals("100 kg × 5", WorkoutFormat.recordValue(resources, record, WeightUnit.Kg))
        assertEquals("Weight for 5 reps", WorkoutFormat.metricTitle(resources, RecordMetric.WeightForReps(5)))
        assertEquals("In 60 s", WorkoutFormat.metricTitle(resources, RecordMetric.RepsIn(60)))
    }

    @Test
    fun orderRowsMarkSupersetEnds() {
        val a = exercise(row(PlannedSet(reps = 5)))
        val b = exercise(row(PlannedSet(reps = 5)))
        val c = exercise(row(PlannedSet(reps = 5)))
        val superset = ActiveWorkout.Superset(exercises = listOf(b, c), restWithinSeconds = 0, restAfterSeconds = 90)
        val rows = WorkoutOrderRow.rows(listOf(ActiveWorkout.Item.Exercise(a), ActiveWorkout.Item.Superset(superset)))
        assertEquals(listOf(a.id, b.id, c.id), rows.map { it.exercise.id })
        assertNull(rows[0].supersetId)
        assertEquals(superset.id, rows[1].supersetId)
        assertTrue(rows[1].isFirst && !rows[1].isLast)
        assertTrue(rows[2].isLast)
    }

    @Test
    @Config(qualifiers = "ru")
    fun russianPlurals() {
        assertEquals(
            "Осталось 1 место: удалите старые записи или выгрузите их текстом.",
            resources.getQuantityString(io.github.personan1.trainingloop.R.plurals.workout_places_left, 1, 1),
        )
        assertTrue(resources.getQuantityString(io.github.personan1.trainingloop.R.plurals.workout_places_left, 5, 5).startsWith("Осталось 5 мест:"))
    }

    @Test
    fun centringTheNextSet() {
        // Fully in the band from 100 to 900: no scroll.
        assertEquals(null, WorkoutFormat.centringScroll(200f, 260f, 100f, 900f))
        // Below the bottom panel: its middle goes to the band's middle (500).
        assertEquals(470f, WorkoutFormat.centringScroll(940f, 1000f, 100f, 900f))
        // Partly under the top bar: centred too, scrolling back.
        assertEquals(-410f, WorkoutFormat.centringScroll(40f, 140f, 100f, 900f))
        // Taller than the band: its top goes to the band's top.
        assertEquals(900f, WorkoutFormat.centringScroll(1000f, 2000f, 100f, 900f))
    }

    @Test
    fun orderProgressIsDoneOfAll() {
        val exercise = exercise(row(PlannedSet(reps = 5), done = true), row(PlannedSet(reps = 5)), row(PlannedSet(reps = 5)))
        assertEquals("1/3", WorkoutFormat.orderProgress(resources, exercise))
        assertEquals("0/0", WorkoutFormat.orderProgress(resources, exercise()))
    }
}
