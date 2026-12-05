package io.github.personan1.trainingloop.core

import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

class TemplateDefinitionTest {
    private val squat = uuid()
    private val pullUp = uuid()
    private val deadlift = uuid()

    private val example = TemplateDefinition(
        items = listOf(
            TemplateItem.Superset(
                TemplateSuperset(
                    exercises = listOf(
                        TemplateExercise(exerciseID = squat, sets = listOf(PlannedSet(reps = 8, weightKg = 62.5)), restSeconds = 90),
                        TemplateExercise(exerciseID = pullUp, sets = listOf(PlannedSet(reps = 6)), restSeconds = 90),
                    ),
                    restWithinSeconds = 30,
                    restAfterSeconds = 90,
                ),
            ),
            TemplateItem.Exercise(
                TemplateExercise(
                    exerciseID = deadlift,
                    sets = listOf(PlannedSet(reps = 5), PlannedSet(reps = 5)),
                    restSeconds = 120,
                ),
            ),
        ),
    )

    @Test
    fun roundTripsThroughJSON() {
        val data = example.toJson()
        assertEquals(example, TemplateDefinition.fromJson(data))
    }

    @Test
    fun listsExercisesInOrderIncludingSupersetMembers() {
        assertEquals(listOf(squat, pullUp, deadlift), example.exerciseIDs)
    }

    /** The stored format must stay readable after refactors: decode a literal, not just our own output. */
    @Test
    fun decodesStoredFormat() {
        val json = """
        {"items":[
          {"kind":"exercise","exercise":{"id":"00000000-0000-0000-0000-000000000001",
            "exerciseID":"00000000-0000-0000-0000-0000000000AA",
            "sets":[{"seconds":60},{"reps":10,"weightKg":20.5}],"restSeconds":60}},
          {"kind":"superset","superset":{"id":"00000000-0000-0000-0000-000000000002",
            "exercises":[],"restWithinSeconds":30,"restAfterSeconds":90}}
        ]}
        """
        val definition = TemplateDefinition.fromJson(json)
        val exercise = (definition.items[0] as? TemplateItem.Exercise)?.exercise
        val superset = (definition.items[1] as? TemplateItem.Superset)?.superset
        if (exercise == null || superset == null) fail("Unexpected items: ${definition.items}")
        assertEquals(listOf(PlannedSet(seconds = 60), PlannedSet(reps = 10, weightKg = 20.5)), exercise.sets)
        assertEquals(60, exercise.restSeconds)
        assertEquals(30, superset.restWithinSeconds)
        assertEquals(90, superset.restAfterSeconds)
    }

    @Test
    fun replacingExerciseIDReachesSupersets() {
        val old = uuid()
        val new = uuid()
        val other = uuid()
        val single = TemplateExercise(exerciseID = old, sets = listOf(PlannedSet(reps = 5, weightKg = 60.0)), restSeconds = 120)
        val inSuperset = TemplateExercise(exerciseID = old, sets = listOf(PlannedSet(reps = 8)), restSeconds = 0)
        val untouched = TemplateExercise(exerciseID = other, sets = listOf(PlannedSet(reps = 10)), restSeconds = 0)
        val definition = TemplateDefinition(
            items = listOf(
                TemplateItem.Exercise(single),
                TemplateItem.Superset(
                    TemplateSuperset(exercises = listOf(untouched, inSuperset), restWithinSeconds = 30, restAfterSeconds = 90),
                ),
            ),
        )
        val replaced = definition.replacingExerciseID(old, new)
        assertEquals(listOf(new, other, new), replaced.exerciseIDs)
        assertEquals(definition.exercises.map { it.sets }, replaced.exercises.map { it.sets })
        assertEquals(definition.exercises.map { it.id }, replaced.exercises.map { it.id })
    }
}

/** Kotlin-only checks of the Swift `Codable` wire format the ports rely on. */
class TemplateDefinitionFormatTest {
    @Test
    fun writesSwiftKeysAndOmitsNil() {
        val id = UUID.fromString("00000000-0000-0000-0000-0000000000aa")
        val definition = TemplateDefinition(
            items = listOf(
                TemplateItem.Exercise(
                    TemplateExercise(id = id, exerciseID = id, sets = listOf(PlannedSet(reps = 5)), restSeconds = 60),
                ),
            ),
        )
        assertEquals(
            """{"items":[{"kind":"exercise","exercise":{"id":"00000000-0000-0000-0000-0000000000AA",""" +
                """"exerciseID":"00000000-0000-0000-0000-0000000000AA","sets":[{"reps":5,"bothSides":false}],""" +
                """"restSeconds":60}}]}""",
            definition.toJson(),
        )
    }

    @Test
    fun rightSideMeansBothSides() {
        val set = CoreJson.decodeFromString(PlannedSet.serializer(), """{"reps":10,"right":{"reps":9}}""")
        assertEquals(PlannedSet(reps = 10, bothSides = true, right = PlannedSet.Side(reps = 9)), set)
        assertEquals(true, set.bothSides)
    }

    /** Swift `Hashable` compares weights as numbers: -0.0 and 0.0 are one value ("-0" is a valid weight). */
    @Test
    fun negativeZeroWeightEqualsZero() {
        // Swift returns -0.0 as well; it is only ever compared as a number.
        val negative = WeightInput.kilograms("-0", WeightUnit.Kg)
        assertEquals(true, negative == 0.0)
        val a = PlannedSet(reps = 5, weightKg = -0.0, right = PlannedSet.Side(reps = 5, weightKg = -0.0))
        val b = PlannedSet(reps = 5, weightKg = 0.0, right = PlannedSet.Side(reps = 5, weightKg = 0.0))
        assertEquals(PlannedSet.Side(weightKg = 0.0), PlannedSet.Side(weightKg = -0.0))
        assertEquals(PlannedSet.Side(weightKg = 0.0).hashCode(), PlannedSet.Side(weightKg = -0.0).hashCode())
        assertEquals(b, a)
        assertEquals(b.hashCode(), a.hashCode())
        assertEquals(1, setOf(a, b).size)
        assertEquals(1, setOf(PlannedSet(weightKg = -0.0), PlannedSet(weightKg = 0.0)).size)
        val id = UUID.randomUUID()
        fun definition(set: PlannedSet) = TemplateDefinition(
            items = listOf(TemplateItem.Exercise(TemplateExercise(exerciseID = id, sets = listOf(set), restSeconds = 60))),
        )
        assertEquals(true, definition(a).hasSameContent(definition(b)))
    }
}
