package io.github.personan1.trainingloop.core

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Sets of exercises done with both arms or legs, split into left and right when the sides differ (SPEC D23). */
class SidesTest {
    private val curl = uuid()

    private fun row(
        planned: PlannedSet = PlannedSet(),
        previous: PlannedSet? = null,
        entered: PlannedSet = PlannedSet(),
        isSplit: Boolean = true,
    ): ActiveWorkout.SetRow =
        ActiveWorkout.SetRow(planned = planned, previous = previous, entered = entered, bySide = true, isSplit = isSplit)

    private fun newWorkout(rows: List<ActiveWorkout.SetRow>): ActiveWorkout = ActiveWorkout(
        name = "W",
        startedAt = Instant.now(),
        items = listOf(ActiveWorkout.Item.Exercise(ActiveWorkout.Exercise(exerciseID = curl, restSeconds = 60, sets = rows))),
    )

    @Test
    fun sidesOfASet() {
        val set = PlannedSet(reps = 10, weightKg = 14.0, right = PlannedSet.Side(reps = 9, weightKg = 12.0))
        assertTrue(set.isSplit && set.bothSides)
        assertEquals(listOf(PlannedSet(reps = 10, weightKg = 14.0), PlannedSet(reps = 9, weightKg = 12.0)), set.sides)
        assertEquals(248.0, set.volumeKg)
        assertEquals(1, PlannedSet(reps = 5, weightKg = 100.0).sides.size)
    }

    /** One line, done by each side: volume counts both. */
    @Test
    fun bothSidesNotSplit() {
        val set = PlannedSet(reps = 10, weightKg = 14.0, bothSides = true)
        assertFalse(set.isSplit)
        assertEquals(listOf(PlannedSet(reps = 10, weightKg = 14.0), PlannedSet(reps = 10, weightKg = 14.0)), set.sides)
        assertEquals(280.0, set.volumeKg)
    }

    @Test
    fun rowOfBothSidesRecordsOneLineForBoth() {
        val set = row(previous = PlannedSet(reps = 8, weightKg = 14.0), isSplit = false)
        assertEquals(PlannedSet(reps = 8, weightKg = 14.0, bothSides = true), set.value)
        assertTrue(set.canTick(Measure.Reps))
    }

    @Test
    fun templateValueIsForBothSides() {
        val set = row(
            planned = PlannedSet(reps = 10),
            previous = PlannedSet(reps = 8, weightKg = 14.0, right = PlannedSet.Side(reps = 7, weightKg = 12.0)),
        )
        assertEquals(PlannedSet(reps = 10, weightKg = 14.0, right = PlannedSet.Side(reps = 10, weightKg = 12.0)), set.suggested)
    }

    @Test
    fun lastTimeWithoutSidesSuggestsBoth() {
        val set = row(previous = PlannedSet(reps = 8, weightKg = 14.0))
        assertEquals(PlannedSet.Side(reps = 8, weightKg = 14.0), set.suggested.right)
    }

    @Test
    fun typedSideOverSuggestion() {
        var set = row(previous = PlannedSet(reps = 8, weightKg = 14.0))
        set = set.copy(entered = set.entered.copy(right = PlannedSet.Side(weightKg = 12.0)))
        assertEquals(PlannedSet(reps = 8, weightKg = 14.0, right = PlannedSet.Side(reps = 8, weightKg = 12.0)), set.value)
    }

    @Test
    fun tickNeedsBothSides() {
        var set = row()
        set = set.copy(entered = set.entered.copy(reps = 10))
        assertFalse(set.canTick(Measure.Reps))
        set = set.copy(entered = set.entered.copy(right = PlannedSet.Side(reps = 9)))
        assertTrue(set.canTick(Measure.Reps))
    }

    @Test
    fun setWithoutSidesHasNoRight() {
        val set = ActiveWorkout.SetRow(planned = PlannedSet(), previous = PlannedSet(reps = 8, right = PlannedSet.Side(reps = 7)))
        assertEquals(PlannedSet(reps = 8), set.value)
    }

    /** Splitting starts both sides from what the set shows; joining keeps the left side. */
    @Test
    fun splitAndJoin() {
        var workout = newWorkout(listOf(row(previous = PlannedSet(reps = 8, weightKg = 14.0), isSplit = false)))
        val id = workout.items[0].exercises[0].sets[0].id
        workout = workout.setSplit(id, true)
        var set = workout.items[0].exercises[0].sets[0]
        assertTrue(set.isSplit)
        assertEquals(PlannedSet(reps = 8, weightKg = 14.0, right = PlannedSet.Side(reps = 8, weightKg = 14.0)), set.value)

        workout = workout.updateSet(id) { it.copy(entered = it.entered.copy(right = it.entered.right?.copy(reps = 6))) }
        assertEquals(14.0 * 14, workout.items[0].exercises[0].sets[0].value.volumeKg)
        workout = workout.setSplit(id, false)
        set = workout.items[0].exercises[0].sets[0]
        assertFalse(set.isSplit)
        assertEquals(PlannedSet(reps = 8, weightKg = 14.0, bothSides = true), set.value)
    }

    @Test
    fun noSplitWithoutSides() {
        var workout = newWorkout(listOf(ActiveWorkout.SetRow(planned = PlannedSet(), previous = null)))
        val id = workout.items[0].exercises[0].sets[0].id
        workout = workout.setSplit(id, true)
        assertFalse(workout.items[0].exercises[0].sets[0].isSplit)
    }

    @Test
    fun fitKeepsDoneSetsAsTheyWere() {
        var workout = newWorkout(
            listOf(
                ActiveWorkout.SetRow(planned = PlannedSet(), previous = null, entered = PlannedSet(reps = 10), doneAt = Instant.now()),
                ActiveWorkout.SetRow(planned = PlannedSet(), previous = null, entered = PlannedSet(reps = 10)),
            ),
        )
        workout = workout.fitSets { ActiveWorkout.Kind(measure = Measure.Reps, weighted = true, bySide = true) }
        var sets = workout.items[0].exercises[0].sets
        assertFalse(sets[0].bySide)
        assertTrue(sets[1].bySide && !sets[1].isSplit)
        assertEquals(0.0, sets[1].value.volumeKg)

        workout = workout.setSplit(sets[1].id, true)
        workout = workout.fitSets { ActiveWorkout.Kind(measure = Measure.Reps, weighted = true, bySide = false) }
        sets = workout.items[0].exercises[0].sets
        assertTrue(!sets[1].bySide && !sets[1].isSplit)
        assertNull(sets[1].entered.right)
    }

    @Test
    fun addedSetKeepsSides() {
        var workout = newWorkout(
            listOf(row(entered = PlannedSet(reps = 10, weightKg = 14.0, right = PlannedSet.Side(reps = 9, weightKg = 12.0)))),
        )
        workout = workout.addSet(workout.items[0].id)
        val added = workout.items[0].exercises[0].sets[1]
        assertTrue(added.bySide && added.isSplit)
        assertEquals(PlannedSet.Side(reps = 9, weightKg = 12.0), added.value.right)
    }

    @Test
    fun templateTakesTheLeftSide() {
        val workout = newWorkout(
            listOf(row(entered = PlannedSet(reps = 10, weightKg = 14.0, right = PlannedSet.Side(reps = 9, weightKg = 12.0)))),
        )
        assertEquals(listOf(PlannedSet(reps = 10, weightKg = 14.0)), workout.asTemplate.exercises[0].sets)
    }

    /** A workout file from an earlier build has no `bySide`, `isSplit` nor `bothSides`. */
    @Test
    fun decodesRowsWithoutSides() {
        val json = """{"id":"${uuid().toString().uppercase()}","planned":{},"entered":{"reps":5}}"""
        val set = CoreJson.decodeFromString(ActiveWorkout.SetRow.serializer(), json)
        assertTrue(!set.bySide && !set.isSplit)
        assertEquals(PlannedSet(reps = 5), set.entered)
    }

    @Test
    fun recordsTakeTheBetterSide() {
        val bests = PersonalBests(workouts = listOf(listOf(PlannedSet(reps = 10, weightKg = 12.0))))
        val records = bests.take(listOf(PlannedSet(reps = 10, weightKg = 12.0, right = PlannedSet.Side(reps = 10, weightKg = 14.0))))
        assertTrue(records.lines.map { it.metric }.contains(RecordMetric.Weight))
        assertEquals(14.0, bests.values[RecordMetric.Weight])
        assertEquals(260.0, bests.values[RecordMetric.Volume])
    }

    @Test
    fun statsTakeTheBetterSideAndAddBoth() {
        val stats = ExerciseStats(
            sessions = listOf(
                ExerciseStats.Session(
                    date = Instant.now(),
                    sets = listOf(PlannedSet(reps = 10, weightKg = 12.0, right = PlannedSet.Side(reps = 8, weightKg = 14.0))),
                ),
            ),
        )
        assertEquals(14.0, stats.bestWeight?.value)
        assertEquals(PlannedSet(reps = 8, weightKg = 14.0), stats.bestWeight?.set)
        assertEquals(232.0, stats.points(ExerciseStats.Metric.Volume).firstOrNull()?.value)
        assertEquals(18.0, stats.points(ExerciseStats.Metric.TotalReps).firstOrNull()?.value)
        assertEquals(10.0, stats.points(ExerciseStats.Metric.MaxReps).firstOrNull()?.value)
    }
}
