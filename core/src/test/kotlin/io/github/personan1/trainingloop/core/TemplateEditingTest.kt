package io.github.personan1.trainingloop.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import java.util.UUID

class TemplateEditingTest {
    private val squat = uuid()
    private val pullUp = uuid()
    private val deadlift = uuid()

    private fun plain(exerciseID: UUID, sets: Int = 3, reps: Int = 10, rest: Int = 90): TemplateExercise =
        TemplateExercise(exerciseID = exerciseID, sets = List(sets) { PlannedSet(reps = reps) }, restSeconds = rest)

    private fun TemplateItem.supersetOrFail(): TemplateSuperset =
        (this as? TemplateItem.Superset)?.superset ?: fail("no superset")

    @Test
    fun mergeNeighboursIntoSuperset() {
        val a = plain(squat); val b = plain(pullUp); val c = plain(deadlift)
        var definition = TemplateDefinition(
            items = listOf(TemplateItem.Exercise(a), TemplateItem.Exercise(b), TemplateItem.Exercise(c)),
        )
        definition = definition.mergeIntoSuperset(setOf(a.id, b.id), restWithinSeconds = 30, restAfterSeconds = 90)
        assertEquals(2, definition.items.size)
        val superset = definition.items[0].supersetOrFail()
        assertEquals(listOf(a.id, b.id), superset.exercises.map { it.id })
        assertEquals(30, superset.restWithinSeconds)
        assertEquals(listOf(squat, pullUp, deadlift), definition.exerciseIDs)
    }

    @Test
    fun mergeRejectsGapsSingleItemsAndWholeSupersets() {
        val a = plain(squat); val b = plain(pullUp); val c = plain(deadlift)
        var definition = TemplateDefinition(
            items = listOf(TemplateItem.Exercise(a), TemplateItem.Exercise(b), TemplateItem.Exercise(c)),
        )
        assertEquals(
            MergeError.NotContiguous,
            assertFailsWith<MergeError> {
                definition.mergeIntoSuperset(setOf(a.id, c.id), restWithinSeconds = 0, restAfterSeconds = 0)
            },
        )
        assertEquals(
            MergeError.NotContiguous,
            assertFailsWith<MergeError> {
                definition.mergeIntoSuperset(setOf(a.id), restWithinSeconds = 0, restAfterSeconds = 0)
            },
        )
        definition = definition.mergeIntoSuperset(setOf(a.id, b.id), restWithinSeconds = 0, restAfterSeconds = 0)
        val supersetID = definition.items[0].id
        assertEquals(
            MergeError.AlreadySuperset,
            assertFailsWith<MergeError> {
                definition.mergeIntoSuperset(setOf(supersetID), restWithinSeconds = 0, restAfterSeconds = 0)
            },
        )
    }

    @Test
    fun mergeAddsToAnExistingSupersetKeepingItsRests() {
        val a = plain(squat); val b = plain(pullUp); val c = plain(deadlift)
        val superset = TemplateSuperset(exercises = listOf(a, b), restWithinSeconds = 15, restAfterSeconds = 120)
        var definition = TemplateDefinition(items = listOf(TemplateItem.Superset(superset), TemplateItem.Exercise(c)))
        definition = definition.mergeIntoSuperset(setOf(superset.id, c.id), restWithinSeconds = 30, restAfterSeconds = 90)
        assertEquals(1, definition.items.size)
        val merged = definition.items[0].supersetOrFail()
        assertEquals(superset.id, merged.id)
        assertEquals(3, merged.exercises.size)
        assertEquals(120, merged.restAfterSeconds)
    }

    @Test
    fun mergeBySelectedExercisesTakesWholeSupersets() {
        val a = plain(squat); val b = plain(pullUp); val c = plain(deadlift)
        val superset = TemplateSuperset(exercises = listOf(a, b), restWithinSeconds = 15, restAfterSeconds = 120)
        var definition = TemplateDefinition(items = listOf(TemplateItem.Superset(superset), TemplateItem.Exercise(c)))
        assertEquals(
            MergeError.AlreadySuperset,
            assertFailsWith<MergeError> {
                definition.mergeExercisesIntoSuperset(setOf(a.id, b.id), restWithinSeconds = 0, restAfterSeconds = 0)
            },
        )
        definition = definition.mergeExercisesIntoSuperset(setOf(b.id, c.id), restWithinSeconds = 30, restAfterSeconds = 90)
        assertEquals(1, definition.items.size)
        assertEquals(listOf(a.id, b.id, c.id), definition.exercises.map { it.id })
        assertEquals(superset.id, definition.supersetID(containing = c.id))
    }

    @Test
    fun appendToSuperset() {
        val a = plain(squat); val b = plain(pullUp); val c = plain(deadlift)
        val superset = TemplateSuperset(exercises = listOf(a, b), restWithinSeconds = 15, restAfterSeconds = 120)
        var definition = TemplateDefinition(items = listOf(TemplateItem.Superset(superset)))
        definition = definition.appendExercises(listOf(c), toSuperset = superset.id)
        assertEquals(1, definition.items.size)
        assertEquals(listOf(a.id, b.id, c.id), definition.exercises.map { it.id })
    }

    @Test
    fun dragReordersInsideASuperset() {
        val a = plain(squat); val b = plain(pullUp); val c = plain(deadlift)
        val superset = TemplateSuperset(exercises = listOf(a, b), restWithinSeconds = 15, restAfterSeconds = 120)
        var definition = TemplateDefinition(items = listOf(TemplateItem.Superset(superset), TemplateItem.Exercise(c)))
        definition = definition.moveExercises(fromOffsets = setOf(1), toOffset = 0)
        val moved = definition.items[0].supersetOrFail()
        assertEquals(superset.id, moved.id)
        assertEquals(listOf(b.id, a.id), moved.exercises.map { it.id })
        assertEquals(120, moved.restAfterSeconds)
        assertEquals(TemplateItem.Exercise(c), definition.items[1])
    }

    @Test
    fun dragOutOfAndIntoASuperset() {
        val a = plain(squat); val b = plain(pullUp); val c = plain(deadlift)
        val superset = TemplateSuperset(exercises = listOf(a, b), restWithinSeconds = 15, restAfterSeconds = 120)
        var out = TemplateDefinition(items = listOf(TemplateItem.Superset(superset), TemplateItem.Exercise(c)))
        out = out.moveExercises(fromOffsets = setOf(1), toOffset = 3)
        assertEquals(listOf(TemplateItem.Exercise(a), TemplateItem.Exercise(c), TemplateItem.Exercise(b)), out.items)

        var into = TemplateDefinition(items = listOf(TemplateItem.Superset(superset), TemplateItem.Exercise(c)))
        into = into.moveExercises(fromOffsets = setOf(2), toOffset = 1)
        assertEquals(1, into.items.size)
        assertEquals(listOf(a.id, c.id, b.id), into.exercises.map { it.id })

        // Next to a superset but not inside it: stays plain.
        var beside = TemplateDefinition(items = listOf(TemplateItem.Exercise(c), TemplateItem.Superset(superset)))
        beside = beside.moveExercises(fromOffsets = setOf(0), toOffset = 3)
        assertEquals(listOf(TemplateItem.Superset(superset), TemplateItem.Exercise(c)), beside.items)
    }

    @Test
    fun takeOutGoesRightAfterTheSuperset() {
        val a = plain(squat); val b = plain(pullUp); val c = plain(deadlift)
        val superset = TemplateSuperset(exercises = listOf(a, b, c), restWithinSeconds = 15, restAfterSeconds = 120)
        var definition = TemplateDefinition(items = listOf(TemplateItem.Superset(superset)))
        definition = definition.takeOutOfSuperset(a.id)
        assertEquals(2, definition.items.size)
        assertEquals(listOf(b.id, c.id, a.id), definition.exercises.map { it.id })
        definition = definition.takeOutOfSuperset(b.id)
        assertEquals(
            listOf(TemplateItem.Exercise(c), TemplateItem.Exercise(b), TemplateItem.Exercise(a)),
            definition.items,
        )
    }

    @Test
    fun splitAndRemoveUnwrapSupersets() {
        val a = plain(squat); val b = plain(pullUp); val c = plain(deadlift)
        val superset = TemplateSuperset(exercises = listOf(a, b, c), restWithinSeconds = 15, restAfterSeconds = 90)
        var definition = TemplateDefinition(items = listOf(TemplateItem.Superset(superset)))
        definition = definition.removeExercise(c.id)
        definition = definition.removeExercise(b.id)
        assertEquals(listOf<TemplateItem>(TemplateItem.Exercise(a)), definition.items)

        var other = TemplateDefinition(items = listOf(TemplateItem.Superset(superset)))
        other = other.splitSuperset(superset.id)
        assertEquals(
            listOf(TemplateItem.Exercise(a), TemplateItem.Exercise(b), TemplateItem.Exercise(c)),
            other.items,
        )
    }

    @Test
    fun duplicateStaysInsideTheSuperset() {
        val a = plain(squat); val b = plain(pullUp)
        val superset = TemplateSuperset(exercises = listOf(a, b), restWithinSeconds = 15, restAfterSeconds = 90)
        var definition = TemplateDefinition(items = listOf(TemplateItem.Superset(superset)))
        definition = definition.duplicateExercise(a.id)
        assertEquals(1, definition.items.size)
        assertEquals(listOf(squat, squat, pullUp), definition.exerciseIDs)
        assertEquals(3, definition.exercises.map { it.id }.toSet().size)
    }

    @Test
    fun replaceConvertsSetsToTheNewType() {
        var set = PlannedSet(reps = 8, weightKg = 20.0)
        val a = TemplateExercise(exerciseID = squat, sets = listOf(set, set), restSeconds = 60)
        var definition = TemplateDefinition(items = listOf(TemplateItem.Exercise(a)))
        definition = definition.replaceExercise(a.id, pullUp, Measure.Time)
        set = PlannedSet(seconds = 45, weightKg = 20.0)
        assertEquals(pullUp, definition.exercises[0].exerciseID)
        assertEquals(listOf(set, set), definition.exercises[0].sets)
    }

    @Test
    fun estimateCountsSetsAndRestsButNotTheLastRest() {
        // 3 sets × 40 s + 3 × 60 s rest − last 60 s = 240 s.
        val single = TemplateDefinition(items = listOf(TemplateItem.Exercise(plain(squat, rest = 60))))
        assertEquals(240, single.estimatedSeconds)
        assertEquals(4, single.estimatedMinutes)

        // Rounds: 4, 4, 2 sets → (2 + 2 + 1 + 1) × 40 = 240; within: 1+1+0+0 → 30 s; after: 4 × 90 − last 90.
        val superset = TemplateSuperset(
            exercises = listOf(plain(squat, sets = 4), plain(pullUp, sets = 2)),
            restWithinSeconds = 15,
            restAfterSeconds = 90,
        )
        val definition = TemplateDefinition(items = listOf(TemplateItem.Superset(superset)))
        assertEquals(6, definition.setCount)
        assertEquals(6 * 40 + 2 * 15 + 3 * 90, definition.estimatedSeconds)
        assertNull(TemplateDefinition().estimatedMinutes)
    }

    @Test
    fun setsSummaryShowsRanges() {
        assertEquals(SetsSummary.Value.Reps(8..8), SetsSummary(listOf(PlannedSet(reps = 8), PlannedSet(reps = 8))).value)
        assertEquals(SetsSummary.Value.Reps(10..12), SetsSummary(listOf(PlannedSet(reps = 12), PlannedSet(reps = 10))).value)
        assertEquals(SetsSummary.Value.Seconds(45..45), SetsSummary(listOf(PlannedSet(seconds = 45))).value)
        assertNull(SetsSummary(listOf(PlannedSet())).value)
    }

    @Test
    fun uniqueTemplateNames() {
        assertEquals("New Workout", TemplateNaming.unique("New Workout", among = listOf("Legs")))
        assertEquals(
            "New Workout 3",
            TemplateNaming.unique("New Workout", among = listOf("new workout", "New Workout 2")),
        )
        // A full-length name is cut to make room for the number.
        val long = "a".repeat(Limits.maxNameLength)
        val unique = TemplateNaming.unique(long, among = listOf(long))
        assertEquals(Limits.maxNameLength, unique.graphemeCount)
        assertTrue(unique.endsWith(" 2"))
    }

    @Test
    fun weightInputRoundsToQuarterAndCaps() {
        assertEquals(62.5, WeightInput.kilograms("62,6", WeightUnit.Kg))
        assertNull(WeightInput.kilograms(" ", WeightUnit.Kg))
        assertNull(WeightInput.kilograms("abc", WeightUnit.Kg))
        assertEquals(999.75, WeightInput.kilograms("5000", WeightUnit.Kg))
        val pounds = WeightInput.kilograms("135", WeightUnit.Lb)!!
        assertEquals(135.0, WeightInput.displayValue(pounds, WeightUnit.Lb))
    }

    /** Swift `Double(String)` reads hex without a binary exponent, but only after a lowercase "0x". */
    @Test
    fun weightInputReadsHexLikeSwift() {
        val kg = WeightUnit.Kg
        assertEquals(16.0, WeightInput.kilograms("0x10", kg))
        assertEquals(1.5, WeightInput.kilograms("0x1.8", kg))
        assertEquals(1.5, WeightInput.kilograms("+0x1.8", kg))
        assertEquals(1.5, WeightInput.kilograms("0x1,8", kg))
        assertEquals(16.0, WeightInput.kilograms("0x10.", kg))
        assertEquals(0.5, WeightInput.kilograms("0x.8", kg))
        assertEquals(29.0, WeightInput.kilograms("0x1d", kg))
        assertEquals(31.0, WeightInput.kilograms("0x1f", kg))
        assertEquals(4.0, WeightInput.kilograms("0x1P2", kg))
        assertEquals(4.0, WeightInput.kilograms("0x1p+2", kg))
        // 0x1.8e1 = 1.554931640625, rounded to a quarter.
        assertEquals(1.5, WeightInput.kilograms("0x1.8e1", kg))
        assertNull(WeightInput.kilograms("0X10", kg))
        assertNull(WeightInput.kilograms("0X1P2", kg))
        assertNull(WeightInput.kilograms("0x", kg))
        assertNull(WeightInput.kilograms("0xp0", kg))
        assertNull(WeightInput.kilograms("0x-1", kg))
        assertNull(WeightInput.kilograms("0x1p2f", kg))
        assertNull(WeightInput.kilograms("0x1p2d", kg))
        assertNull(WeightInput.kilograms("-0x10", kg))
    }

    @Test
    fun newExerciseHasOneSet() {
        assertEquals(
            listOf(PlannedSet(reps = 10)),
            TemplateExercise.new(exerciseID = uuid(), measure = Measure.Reps, restSeconds = 60).sets,
        )
        assertEquals(1, ActiveWorkout.newExercise(uuid(), restSeconds = 60, previous = emptyList()).sets.size)
    }
}
