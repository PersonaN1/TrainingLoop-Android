package io.github.personan1.trainingloop.ui.exercises

import io.github.personan1.trainingloop.core.BuiltinExercises
import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.ExerciseName
import io.github.personan1.trainingloop.core.Limits
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.Muscle
import io.github.personan1.trainingloop.core.MuscleGroup
import io.github.personan1.trainingloop.data.ExerciseEntity
import io.github.personan1.trainingloop.data.ExerciseRepository
import io.github.personan1.trainingloop.data.RepositoryHarness
import io.github.personan1.trainingloop.data.TEST_SDK
import io.github.personan1.trainingloop.ui.navigation.ExerciseEditorTarget
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The custom and built-in exercise editors (iOS ExerciseEditorView, BuiltinExerciseEditorView; SPEC D8, D15). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class ExerciseEditorViewModelTest {
    private lateinit var h: RepositoryHarness
    private var inWorkout: Set<UUID> = emptySet()
    private var refits = 0

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        h = RepositoryHarness()
    }

    @AfterTest
    fun tearDown() {
        h.close()
        Dispatchers.resetMain()
    }

    private fun editor(target: ExerciseEditorTarget, exercises: ExerciseRepository = h.exercises) =
        ExerciseEditorViewModel(target, exercises, { it in inWorkout }, { refits++ })

    private fun test(block: suspend () -> Unit) = runBlocking { withTimeout(TIMEOUT_MS) { block() } }

    private suspend fun ExerciseEditorViewModel.loaded() = state.first { it.loaded }

    @Test
    fun newStartsWithTheGivenGroupEquipmentAndName() = test {
        val viewModel = editor(ExerciseEditorTarget.New(MuscleGroup.Back, Equipment.Band, "  Face pull "))
        val state = viewModel.loaded()
        assertTrue(state.isNew)
        assertEquals("Face pull", state.fields.name)
        assertEquals(MuscleGroup.Back, state.fields.primaryGroup)
        assertEquals(Equipment.Band, state.fields.equipment)
        assertEquals(Measure.Reps, state.fields.measure)
        assertTrue(state.fields.weighted)
        assertFalse(state.hasChanges)
        assertTrue(state.canSave)
    }

    @Test
    fun nameMustBeFilledAndFree() = test {
        h.exercise("Squat")
        val viewModel = editor(ExerciseEditorTarget.New())
        viewModel.loaded()
        viewModel.state.first { it.otherNames.isNotEmpty() }
        assertEquals(ExerciseName.Problem.Empty, viewModel.state.value.nameProblem)
        assertFalse(viewModel.state.value.canSave)

        viewModel.setName(" squat ")
        assertEquals(ExerciseName.Problem.Duplicate, viewModel.state.value.nameProblem)
        assertFalse(viewModel.state.value.canSave)

        // A built-in exercise's name clashes in either language.
        h.db.exerciseDao().insert(ExerciseEntity.builtin(BuiltinExercises.exercise("barbell_back_squat")!!))
        viewModel.setName("Присед со штангой")
        viewModel.state.first { it.nameProblem == ExerciseName.Problem.Duplicate }

        viewModel.setName("Box Squat")
        assertNull(viewModel.state.value.nameProblem)
        assertTrue(viewModel.state.value.canSave)
        assertTrue(viewModel.state.value.hasChanges)
    }

    @Test
    fun nameAndNoteAreCappedWhileTyping() = test {
        val viewModel = editor(ExerciseEditorTarget.New())
        viewModel.loaded()
        viewModel.setName("x".repeat(Limits.maxNameLength + 5))
        viewModel.setNote("n".repeat(Limits.maxNoteLength + 5))
        assertEquals(Limits.maxNameLength, viewModel.state.value.fields.name.length)
        assertEquals(Limits.maxNoteLength, viewModel.state.value.fields.note.length)
    }

    @Test
    fun saveStoresTheExerciseAndReportsItsId() = test {
        val viewModel = editor(ExerciseEditorTarget.New())
        viewModel.loaded()
        viewModel.setName("Plank")
        viewModel.setMeasure(Measure.Time)
        viewModel.setWeighted(false)
        viewModel.setPrimaryGroup(MuscleGroup.Abs)
        viewModel.setEquipment(Equipment.Bodyweight)
        viewModel.toggleMuscle(Muscle.Obliques)
        viewModel.toggleMuscle(Muscle.RectusAbs)
        viewModel.toggleMuscle(Muscle.Obliques)
        viewModel.setBySide(true)
        viewModel.setNote("  Elbows under shoulders \n")
        viewModel.save()

        val id = viewModel.saved.first()
        val stored = assertNotNull(h.exercises.get(id))
        assertEquals("Plank", stored.name)
        assertEquals(Measure.Time, stored.measure)
        assertFalse(stored.weighted)
        assertEquals(MuscleGroup.Abs, stored.primaryGroup)
        assertEquals(listOf(Muscle.RectusAbs), stored.muscles)
        assertTrue(stored.bySide)
        assertEquals("Elbows under shoulders", stored.note)
        assertTrue(stored.isCustom)
        assertEquals(1, refits)
        assertFalse(viewModel.state.value.hasChanges)
    }

    @Test
    fun editLoadsTheExerciseAndKeepsItsOwnName() = test {
        val squat = h.exercise("Squat")
        val viewModel = editor(ExerciseEditorTarget.Edit(squat.id))
        val state = viewModel.loaded()
        assertFalse(state.isNew)
        assertEquals("Squat", state.fields.name)
        assertEquals(MuscleGroup.Legs, state.fields.primaryGroup)
        assertNull(state.measureLock)
        assertNull(viewModel.state.first { it.otherNames.isEmpty() }.nameProblem)

        viewModel.setName("Back Squat")
        viewModel.save()
        assertEquals(squat.id, viewModel.saved.first())
        assertEquals("Back Squat", h.exercises.get(squat.id)?.name)
    }

    @Test
    fun typeIsLockedByHistory() = test {
        val squat = h.exercise("Squat")
        h.addWorkout(1, squat.id, 80.0)
        val viewModel = editor(ExerciseEditorTarget.Edit(squat.id))
        assertEquals(MeasureLock.History, viewModel.loaded().measureLock)
        viewModel.setMeasure(Measure.Time)
        assertEquals(Measure.Reps, viewModel.state.value.fields.measure)
    }

    @Test
    fun typeIsLockedByTheRunningWorkout() = test {
        val squat = h.exercise("Squat")
        inWorkout = setOf(squat.id)
        val viewModel = editor(ExerciseEditorTarget.Edit(squat.id))
        assertEquals(MeasureLock.Workout, viewModel.loaded().measureLock)
        viewModel.setMeasure(Measure.Time)
        viewModel.save()
        viewModel.saved.first()
        assertEquals(Measure.Reps, h.exercises.get(squat.id)?.measure)
    }

    @Test
    fun copyTakesEverythingButTheName() = test {
        val squat = h.exercise("Squat").copy(note = "Low bar", bySide = true).withMuscles(listOf(Muscle.Glutes))
        h.db.exerciseDao().update(squat)
        val viewModel = editor(ExerciseEditorTarget.Copy(squat.id, "Squat (2)"))
        val state = viewModel.loaded()
        assertTrue(state.isNew)
        assertEquals("Squat (2)", state.fields.name)
        assertEquals("Low bar", state.fields.note)
        assertEquals(setOf(Muscle.Glutes), state.fields.muscles)
        assertTrue(state.fields.bySide)
        viewModel.save()
        val id = viewModel.saved.first()
        assertTrue(id != squat.id)
        assertEquals(2, h.exercises.getAll().size)
    }

    @Test
    fun saveAtTheLimitShowsTheAlert() = test {
        val limited = ExerciseRepository(h.db, h.recount, maxCustomExercises = 1)
        h.exercise("Squat")
        val viewModel = editor(ExerciseEditorTarget.New(name = "Lunge"), limited)
        viewModel.loaded()
        viewModel.save()
        viewModel.state.first { it.limitReached && !it.saving }
        viewModel.dismissLimit()
        assertFalse(viewModel.state.value.limitReached)
        assertEquals(0, refits)
    }

    @Test
    fun builtinEditorChangesMusclesSidesAndNote() = test {
        val builtin = BuiltinExercises.exercise("barbell_back_squat")!!
        h.db.exerciseDao().insert(ExerciseEntity.builtin(builtin))
        val viewModel = BuiltinExerciseEditorViewModel(builtin.exerciseID, h.exercises) { refits++ }
        val state = viewModel.state.first { it.exercise != null }
        assertEquals(setOf(Muscle.Quads, Muscle.Glutes), state.muscles)
        assertFalse(state.hasChanges)

        viewModel.toggleMuscle(Muscle.Glutes)
        viewModel.toggleMuscle(Muscle.Adductors)
        viewModel.setBySide(true)
        viewModel.setNote(" Belt ")
        assertTrue(viewModel.state.value.hasChanges)
        viewModel.save()
        viewModel.closed.first()

        val stored = assertNotNull(h.exercises.get(builtin.exerciseID))
        assertEquals(listOf(Muscle.Quads, Muscle.Adductors), stored.muscles)
        assertTrue(stored.bySide)
        assertEquals("Belt", stored.note)
        assertEquals(Measure.Reps, stored.measure)
        assertEquals(1, refits)
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
