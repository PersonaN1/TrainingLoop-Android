package io.github.personan1.trainingloop.ui.templates

import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.MergeError
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.core.TemplateExercise
import io.github.personan1.trainingloop.core.TemplateItem
import io.github.personan1.trainingloop.core.TemplateSuperset
import io.github.personan1.trainingloop.core.exercises
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The editor's pure editing (iOS TemplateEditorView without the views). */
class TemplateDraftTest {
    private fun exercise(sets: List<PlannedSet> = listOf(PlannedSet(reps = 5, weightKg = 60.0)), rest: Int = 90) =
        TemplateExercise(exerciseID = UUID.randomUUID(), sets = sets, restSeconds = rest)

    private fun plain(vararg exercises: TemplateExercise) =
        TemplateDefinition(items = exercises.map { TemplateItem.Exercise(it) })

    @Test
    fun pickerKeysRoundTrip() {
        val id = UUID.randomUUID()
        for (target in listOf(PickerTarget.Add, PickerTarget.AddToSuperset(id), PickerTarget.Replace(id))) {
            assertEquals(target, PickerTarget.fromRequestKey(target.requestKey))
        }
        assertNull(PickerTarget.fromRequestKey("superset:not-a-uuid"))
        assertNull(PickerTarget.fromRequestKey("other"))
        assertTrue(PickerTarget.Replace(id).isReplace)
    }

    @Test
    fun addAppendsNewExercisesWithDefaultSetAndRest() {
        val picked = listOf(PickedExercise(UUID.randomUUID(), Measure.Reps, true), PickedExercise(UUID.randomUUID(), Measure.Time, false))
        val result = TemplateDraft.apply(plain(exercise()), PickerTarget.Add, picked, defaultRestSeconds = 120)
        assertEquals(3, result.items.size)
        val added = result.exercises.drop(1)
        assertEquals(picked.map { it.id }, added.map { it.exerciseID })
        assertEquals(listOf(PlannedSet(reps = 10)), added[0].sets)
        assertEquals(listOf(PlannedSet(seconds = 45)), added[1].sets)
        assertTrue(added.all { it.restSeconds == 120 })
    }

    @Test
    fun addToSupersetAppendsInside() {
        val superset = TemplateSuperset(exercises = listOf(exercise(), exercise()), restWithinSeconds = 30, restAfterSeconds = 90)
        val definition = TemplateDefinition(items = listOf(TemplateItem.Superset(superset)))
        val picked = listOf(PickedExercise(UUID.randomUUID(), Measure.Reps, true))
        val result = TemplateDraft.apply(definition, PickerTarget.AddToSuperset(superset.id), picked, 90)
        assertEquals(1, result.items.size)
        assertEquals(3, assertIs<TemplateItem.Superset>(result.items[0]).superset.exercises.size)
    }

    @Test
    fun replaceWithUnweightedExerciseClearsWeights() {
        val item = exercise()
        val newId = UUID.randomUUID()
        val result = TemplateDraft.apply(plain(item), PickerTarget.Replace(item.id), listOf(PickedExercise(newId, Measure.Reps, false)), 90)
        val replaced = result.exercises.single()
        assertEquals(newId, replaced.exerciseID)
        assertTrue(replaced.sets.all { it.weightKg == null })

        val weighted = TemplateDraft.apply(plain(item), PickerTarget.Replace(item.id), listOf(PickedExercise(newId, Measure.Reps, true)), 90)
        assertEquals(60.0, weighted.exercises.single().sets.single().weightKg)
    }

    @Test
    fun addSetCopiesTheLastSet() {
        val item = exercise(listOf(PlannedSet(reps = 5), PlannedSet(reps = 3, weightKg = 100.0)))
        val result = TemplateDraft.addSet(plain(item), item.id, Measure.Reps)
        assertEquals(PlannedSet(reps = 3, weightKg = 100.0), result.exercises.single().sets.last())
        assertEquals(3, result.exercises.single().sets.size)
    }

    @Test
    fun deletingTheOnlySetIsRefused() {
        val item = exercise()
        val definition = plain(item)
        assertEquals(definition, TemplateDraft.setSet(definition, item.id, 0, null))

        val two = TemplateDraft.addSet(definition, item.id, Measure.Reps)
        assertEquals(1, TemplateDraft.setSet(two, item.id, 1, null).exercises.single().sets.size)
        val edited = TemplateDraft.setSet(two, item.id, 0, PlannedSet(reps = 12))
        assertEquals(PlannedSet(reps = 12), edited.exercises.single().sets[0])
        assertEquals(two, TemplateDraft.setSet(two, item.id, 5, PlannedSet(reps = 1)))
    }

    @Test
    fun restIsClampedAndPerKind() {
        val item = exercise()
        val superset = TemplateSuperset(exercises = listOf(exercise(), exercise()), restWithinSeconds = 30, restAfterSeconds = 90)
        var definition = TemplateDefinition(items = listOf(TemplateItem.Exercise(item), TemplateItem.Superset(superset)))
        definition = TemplateDraft.setRest(definition, RestKind.Exercise(item.id), 9999)
        definition = TemplateDraft.setRest(definition, RestKind.Within(superset.id), 15)
        definition = TemplateDraft.setRest(definition, RestKind.After(superset.id), -5)
        assertEquals(600, TemplateDraft.restSeconds(definition, RestKind.Exercise(item.id)))
        assertEquals(15, TemplateDraft.restSeconds(definition, RestKind.Within(superset.id)))
        assertEquals(0, TemplateDraft.restSeconds(definition, RestKind.After(superset.id)))
    }

    @Test
    fun mergeNeighboursAndExplainRefusals() {
        val a = exercise()
        val b = exercise()
        val c = exercise()
        val definition = plain(a, b, c)
        val merged = TemplateDraft.merge(definition, setOf(a.id, b.id), 90).getOrThrow()
        val superset = assertIs<TemplateItem.Superset>(merged.items[0]).superset
        assertEquals(listOf(a.id, b.id), superset.exercises.map { it.id })
        assertEquals(TemplateDraft.MERGE_REST_WITHIN_SECONDS, superset.restWithinSeconds)

        assertEquals(MergeError.NotContiguous, TemplateDraft.merge(definition, setOf(a.id, c.id), 90).exceptionOrNull())
        assertEquals(MergeError.NotContiguous, TemplateDraft.merge(definition, setOf(a.id), 90).exceptionOrNull())
        assertEquals(MergeError.AlreadySuperset, TemplateDraft.merge(merged, setOf(a.id, b.id), 90).exceptionOrNull())
    }

    @Test
    fun moveRowFollowsTheDraggedPosition() {
        val a = exercise()
        val b = exercise()
        val c = exercise()
        val definition = plain(a, b, c)
        assertEquals(listOf(b.id, c.id, a.id), TemplateDraft.moveRow(definition, a.id, 2).exercises.map { it.id })
        assertEquals(listOf(c.id, a.id, b.id), TemplateDraft.moveRow(definition, c.id, 0).exercises.map { it.id })
        assertEquals(listOf(a.id, c.id, b.id), TemplateDraft.moveRow(definition, b.id, 2).exercises.map { it.id })
        assertEquals(definition, TemplateDraft.moveRow(definition, a.id, 7))
    }

    @Test
    fun measureFallsBackToTheSets() {
        assertEquals(Measure.Time, TemplateDraft.measure(exercise(listOf(PlannedSet(seconds = 30))), null))
        assertEquals(Measure.Reps, TemplateDraft.measure(exercise(), null))
        assertEquals(Measure.RepsAndTime, TemplateDraft.measure(exercise(), Measure.RepsAndTime))
    }

    @Test
    fun flatRowsMarkSupersetEnds() {
        val superset = TemplateSuperset(exercises = listOf(exercise(), exercise(), exercise()), restWithinSeconds = 30, restAfterSeconds = 90)
        val rows = FlatExerciseRow.rows(listOf(TemplateItem.Exercise(exercise()), TemplateItem.Superset(superset)))
        assertEquals(4, rows.size)
        assertNull(rows[0].supersetId)
        assertEquals(listOf(true, false, false), rows.drop(1).map { it.isFirst })
        assertEquals(listOf(false, false, true), rows.drop(1).map { it.isLast })
        assertTrue(rows.drop(1).all { it.supersetId == superset.id })
    }

    @Test
    fun cardGroupsCutAfterSixRows() {
        val superset = TemplateSuperset(exercises = List(4) { exercise() }, restWithinSeconds = 30, restAfterSeconds = 90)
        val definition = TemplateDefinition(
            items = listOf(TemplateItem.Exercise(exercise()), TemplateItem.Exercise(exercise()), TemplateItem.Superset(superset), TemplateItem.Exercise(exercise())),
        )
        val groups = CardGroups.of(definition)
        assertEquals(listOf(1, 1, 4), groups.groups.map { it.exercises.size })
        assertEquals(1, groups.hiddenCount)
        val cut = CardGroups.of(definition, maxRows = 4)
        assertEquals(listOf(1, 1, 2), cut.groups.map { it.exercises.size })
        assertTrue(cut.groups[2].isSuperset)
        assertEquals(3, cut.hiddenCount)
    }
}
