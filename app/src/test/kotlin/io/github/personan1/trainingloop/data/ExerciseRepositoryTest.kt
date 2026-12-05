package io.github.personan1.trainingloop.data

import io.github.personan1.trainingloop.core.BuiltinExercises
import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.ExerciseName
import io.github.personan1.trainingloop.core.Limits
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.Muscle
import io.github.personan1.trainingloop.core.MuscleGroup
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.core.TemplateExercise
import io.github.personan1.trainingloop.core.TemplateItem
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Custom exercises (D8, D15) and merging two exercises into one (iOS ExerciseMergeTests, SPEC D24). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class ExerciseRepositoryTest {
    private lateinit var h: RepositoryHarness
    private val workouts get() = h.db.workoutDao()

    @BeforeTest
    fun setUp() {
        h = RepositoryHarness()
    }

    @AfterTest
    fun tearDown() = h.close()

    private suspend fun builtin(): ExerciseEntity {
        val builtin = BuiltinExercises.all.first { it.measure == Measure.Reps }
        return ExerciseEntity.builtin(builtin).also { h.db.exerciseDao().insert(it) }
    }

    private suspend fun template(exerciseID: java.util.UUID): TemplateEntity =
        assertNotNull(h.templates.save(null, "Legs", contents(exerciseID, 50.0, sets = 2), "New Workout"))

    private suspend fun entries(id: java.util.UUID): Int = workouts.recordCountsOf(listOf(id)).size

    private suspend fun sets(id: java.util.UUID): Int = workouts.setsOfExercise(id).size

    // ---- ExerciseMergeTests ----

    @Test
    fun customMovesIntoBuiltin() = runTest {
        val custom = h.exercise("My Squat").copy(note = "Feet wide").also { h.db.exerciseDao().update(it) }
        val catalog = builtin().copy(note = "Slow down").also { h.db.exerciseDao().update(it) }
        h.addWorkout(1, custom.id, 60.0, sets = 3)
        h.addWorkout(3, catalog.id, 50.0)
        val template = template(custom.id)

        h.exercises.merge(custom.id, catalog.id)
        h.recount.finish()

        assertEquals(0, entries(custom.id))
        assertEquals(0, sets(custom.id))
        assertEquals(2, entries(catalog.id))
        assertEquals(4, sets(catalog.id))
        assertEquals(listOf(catalog.id), h.templates.get(template.id)?.definition?.exerciseIDs)
        assertEquals("Slow down\n\nFeet wide", h.exercises.get(catalog.id)?.note)
        assertEquals(listOf(catalog.id), h.exercises.getAll().map { it.id })
        assertEquals(2, h.exercises.workoutCount(catalog.id))
    }

    @Test
    fun builtinIsHiddenNotDeleted() = runTest {
        val custom = h.exercise("My Squat")
        val catalog = builtin()
        h.addWorkout(1, catalog.id, 60.0)

        h.exercises.merge(catalog.id, custom.id)
        h.recount.finish()

        val hidden = assertNotNull(h.exercises.get(catalog.id))
        assertTrue(hidden.isHidden)
        assertEquals(0, entries(catalog.id))
        assertEquals(1, entries(custom.id))
    }

    @Test
    fun recordsCountOverTheJoinedHistory() = runTest {
        val first = h.exercise("Squat A")
        val second = h.exercise("Squat B")
        val early = h.addWorkout(1, first.id, 60.0)
        val late = h.addWorkout(3, second.id, 70.0)
        assertEquals(0, h.recordCount(early.id))
        assertEquals(0, h.recordCount(late.id))

        h.exercises.merge(second.id, first.id)
        h.recount.finish()

        assertEquals(0, h.recordCount(early.id))
        assertTrue(h.recordCount(late.id) > 0)
    }

    @Test
    fun bothInOneWorkoutKeepRecordsOnFirstEntry() = runTest {
        val first = h.exercise("Squat A")
        val second = h.exercise("Squat B")
        h.addWorkout(1, first.id, 50.0)
        val contents = TemplateDefinition(
            listOf(
                TemplateItem.Exercise(TemplateExercise(exerciseID = first.id, sets = listOf(PlannedSet(reps = 5, weightKg = 60.0)), restSeconds = 90)),
                TemplateItem.Exercise(TemplateExercise(exerciseID = second.id, sets = listOf(PlannedSet(reps = 5, weightKg = 65.0)), restSeconds = 90)),
            ),
        )
        val both = h.workouts.saveRecord(null, "Both", "", day(3), 3600, contents, TemplateDefinition())
        h.recount.finish()

        h.exercises.merge(second.id, first.id)
        h.recount.finish()

        val ordered = h.record(both.id).orderedEntries.map { it.entry }
        assertEquals(listOf(first.id, first.id), ordered.map { it.exerciseID })
        assertTrue(ordered[0].recordCount > 0)
        assertEquals(0, ordered[1].recordCount)
    }

    @Test
    fun differentMeasuresCantMerge() = runTest {
        val squat = h.exercise("Squat")
        val plank = ExerciseEntity.custom("Plank", Measure.Time, false, MuscleGroup.Abs, Equipment.Bodyweight)
        assertEquals(MergeProblem.Measure, h.exercises.mergeProblem(squat, plank) { false })
        val squat2 = h.exercise("Squat 2")
        assertNull(h.exercises.mergeProblem(squat, squat2) { false })
        assertEquals(MergeProblem.InWorkout, h.exercises.mergeProblem(squat, squat2) { it == squat2.id })
    }

    @Test
    fun mergingIntoItselfChangesNothing() = runTest {
        val squat = h.exercise()
        h.exercises.merge(squat.id, squat.id)
        assertNotNull(h.exercises.get(squat.id))
    }

    // ---- Custom exercises ----

    @Test
    fun savesNewCustomExerciseCleaned() = runTest {
        val fields = ExerciseFields(
            name = "  Front   squat ",
            measure = Measure.Reps,
            weighted = true,
            primaryGroup = MuscleGroup.Legs,
            muscles = setOf(Muscle.entries.last(), Muscle.entries.first()),
            equipment = Equipment.Barbell,
            note = " Deep \n",
        )
        val saved = assertIs<ExerciseSaveResult.Saved>(h.exercises.saveCustom(null, fields)).exercise
        val stored = assertNotNull(h.exercises.get(saved.id))
        assertEquals("Front squat", stored.name)
        assertEquals("Deep", stored.note)
        assertEquals(MuscleGroup.Legs, stored.primaryGroup)
        assertEquals(Equipment.Barbell, stored.equipment)
        assertEquals(setOf(Muscle.entries.last(), Muscle.entries.first()), stored.muscles.toSet())
        assertTrue(stored.isCustom)
    }

    @Test
    fun namesMustBeUniqueAcrossBuiltinNames() = runTest {
        val catalog = builtin()
        val squat = h.exercise("Squat")
        assertEquals(
            ExerciseSaveResult.NameProblem(ExerciseName.Problem.Duplicate),
            h.exercises.saveCustom(null, ExerciseFields(name = " squat")),
        )
        assertEquals(
            ExerciseSaveResult.NameProblem(ExerciseName.Problem.Duplicate),
            h.exercises.saveCustom(null, ExerciseFields(name = catalog.name(languageCode = "ru"))),
        )
        assertEquals(
            ExerciseSaveResult.NameProblem(ExerciseName.Problem.Empty),
            h.exercises.saveCustom(null, ExerciseFields(name = "  ")),
        )
        // Its own name is no clash.
        assertIs<ExerciseSaveResult.Saved>(h.exercises.saveCustom(squat.id, ExerciseFields.of(squat, "SQUAT")))
        assertEquals("Squat (2)", h.exercises.copyName(squat))
    }

    @Test
    fun customLimitRefusesNewOnes() = runTest {
        h.close()
        h = RepositoryHarness()
        val limited = ExerciseRepository(h.db, h.recount, maxCustomExercises = 1)
        assertTrue(limited.canAddCustom())
        assertIs<ExerciseSaveResult.Saved>(limited.saveCustom(null, ExerciseFields(name = "One")))
        assertFalse(limited.canAddCustom())
        assertEquals(ExerciseSaveResult.LimitReached, limited.saveCustom(null, ExerciseFields(name = "Two")))
        assertEquals(Limits.maxCustomExercises, 1000)
    }

    @Test
    fun measureIsLockedOnceInHistory() = runTest {
        val squat = h.exercise()
        val timed = ExerciseFields.of(squat).copy(measure = Measure.Time)
        assertEquals(Measure.Reps, (h.exercises.saveCustom(squat.id, timed, measureLocked = true) as ExerciseSaveResult.Saved).exercise.measure)
        assertEquals(Measure.Time, (h.exercises.saveCustom(squat.id, timed) as ExerciseSaveResult.Saved).exercise.measure)

        val bench = h.exercise("Bench")
        h.addWorkout(1, bench.id, 60.0)
        val saved = h.exercises.saveCustom(bench.id, ExerciseFields.of(bench).copy(measure = Measure.Time))
        assertEquals(Measure.Reps, (saved as ExerciseSaveResult.Saved).exercise.measure)
    }

    @Test
    fun keepsRecordsWhenUsed() = runTest {
        val squat = h.exercise()
        assertFalse(h.exercises.keepsRecords(squat.id, inWorkout = false))
        assertTrue(h.exercises.keepsRecords(squat.id, inWorkout = true))
        template(squat.id)
        assertTrue(h.exercises.isInTemplate(squat.id))
        assertTrue(h.exercises.keepsRecords(squat.id, inWorkout = false))

        val bench = h.exercise("Bench")
        h.addWorkout(1, bench.id, 60.0)
        assertTrue(h.exercises.hasHistory(bench.id))
        h.exercises.setArchived(bench.id, true)
        assertTrue(h.exercises.get(bench.id)!!.isArchived)

        val row = h.exercise("Row")
        h.exercises.delete(row.id)
        assertNull(h.exercises.get(row.id))
    }

    @Test
    fun builtinEditorChangesMusclesSidesAndNote() = runTest {
        val catalog = builtin()
        val updated = assertNotNull(h.exercises.updateBuiltin(catalog.id, setOf(Muscle.entries.first()), bySide = true, note = " Slow "))
        assertEquals(listOf(Muscle.entries.first()), updated.muscles)
        assertTrue(updated.bySide)
        assertEquals("Slow", h.exercises.get(catalog.id)?.note)
        h.exercises.setHidden(catalog.id, true)
        assertTrue(h.exercises.get(catalog.id)!!.isHidden)
    }
}
