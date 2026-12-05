package io.github.personan1.trainingloop.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class ExampleTemplatesTest {
    private val templates = ExampleTemplates.all(ExampleTemplates.Names(fullBody = "A", legsAndPullUps = "B", homeNoEquipment = "C"))

    private fun keys(definition: TemplateDefinition): List<String> {
        val byID = BuiltinExercises.all.associate { it.exerciseID to it.key }
        return definition.exerciseIDs.map { byID[it] ?: "?" }
    }

    @Test
    fun threeTemplatesInOrder() {
        assertEquals(listOf("A", "B", "C"), templates.map { it.name })
        assertEquals(listOf("fullBody", "legsAndPullUps", "homeNoEquipment"), templates.map { it.key })
    }

    /** Two builds of one example get new element IDs but the same content (TECH T13). */
    @Test
    fun copiesHaveSameContent() {
        val again = ExampleTemplates.all(ExampleTemplates.Names(fullBody = "A", legsAndPullUps = "B", homeNoEquipment = "C"))
        for ((first, second) in templates.zip(again)) {
            assertNotEquals(second.definition, first.definition)
            assertTrue(first.definition.hasSameContent(second.definition))
        }
        assertFalse(templates[0].definition.hasSameContent(templates[1].definition))
        var edited = again[1].definition
        val item = edited.items[0]
        if (item is TemplateItem.Superset) {
            val superset = item.superset.copy(restAfterSeconds = 120)
            edited = edited.copy(items = edited.items.toMutableList().also { it[0] = TemplateItem.Superset(superset) })
        }
        assertFalse(templates[1].definition.hasSameContent(edited))
    }

    @Test
    fun fullBody() {
        assertEquals(
            listOf("barbell_back_squat", "barbell_bench_press", "barbell_row", "overhead_press", "plank"),
            keys(templates[0].definition),
        )
    }

    @Test
    fun legsAndPullUpsSuperset() {
        val definition = templates[1].definition
        assertEquals(listOf("barbell_back_squat", "pull_up", "romanian_deadlift"), keys(definition))
        val first = definition.items.firstOrNull() as? TemplateItem.Superset ?: fail("Expected a superset first")
        val superset = first.superset
        assertEquals(30, superset.restWithinSeconds)
        assertEquals(90, superset.restAfterSeconds)
        assertTrue(superset.exercises.all { it.sets.size == 4 })
    }

    @Test
    fun homeNoEquipment() {
        val definition = templates[2].definition
        assertEquals(listOf("push_up", "air_squat", "crunch", "burpee", "plank"), keys(definition))
        val first = definition.items.firstOrNull() as? TemplateItem.Superset ?: fail("Expected a superset first")
        assertTrue(first.superset.exercises.all { it.sets.size == 3 })
    }

    /** Without weights (D18), and sets match the exercise's measure. */
    @Test
    fun setsMatchMeasureAndHaveNoWeight() {
        val byID = BuiltinExercises.all.associateBy { it.exerciseID }
        for (template in templates) {
            for (exercise in template.definition.exercises) {
                val measure = byID[exercise.exerciseID]?.measure
                for (set in exercise.sets) {
                    assertEquals(null, set.weightKg)
                    assertEquals(measure == Measure.Reps, set.reps != null)
                    assertEquals(measure == Measure.Time, set.seconds != null)
                }
            }
        }
    }
}
