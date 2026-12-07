package io.github.personan1.trainingloop.ui.exercises

import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.ExerciseFilter
import io.github.personan1.trainingloop.core.MuscleGroup
import io.github.personan1.trainingloop.data.ExerciseRepository
import io.github.personan1.trainingloop.data.RepositoryHarness
import io.github.personan1.trainingloop.data.TEST_SDK
import io.github.personan1.trainingloop.ui.navigation.ExercisePickerMode
import java.util.Locale
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The exercise picker (iOS ExercisePickerView, DESIGN V6). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class ExercisePickerViewModelTest {
    private lateinit var h: RepositoryHarness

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

    private fun withPicker(
        mode: ExercisePickerMode = ExercisePickerMode.Add,
        exercises: ExerciseRepository = h.exercises,
        block: suspend (ExercisePickerViewModel) -> Unit,
    ) = runBlocking {
        val viewModel = ExercisePickerViewModel(mode, exercises) { Locale.ENGLISH }
        val collector = launch(Dispatchers.Default) { viewModel.state.collect {} }
        try {
            withTimeout(TIMEOUT_MS) { block(viewModel) }
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun keepsTheOrderExercisesWereTicked() = withPicker { picker ->
        val a = h.exercise("A")
        val b = h.exercise("B")
        val c = h.exercise("C")
        picker.state.first { it.sections?.flatMap { s -> s.exercises }?.size == 3 }
        picker.toggle(c.id)
        picker.toggle(a.id)
        picker.toggle(b.id)
        picker.toggle(a.id)
        // Wait for the exact pick: "two picked" also matches the intermediate [C, A].
        picker.state.first { it.picked == listOf(c.id, b.id) }
    }

    @Test
    fun createdExerciseComesBackTickedInAddMode() = withPicker { picker ->
        val a = h.exercise("A")
        picker.toggle(a.id)
        picker.setSearch("  Face Pull ")
        picker.setFilter(ExerciseFilter(group = MuscleGroup.Back, equipment = Equipment.Band))
        picker.createExercise()
        val editor = assertNotNull(picker.state.first { it.editor != null }.editor)
        assertEquals("Face Pull", editor.target.name)
        assertEquals(MuscleGroup.Back, editor.target.primaryGroup)
        assertEquals(Equipment.Band, editor.target.equipment)

        val created = UUID.randomUUID()
        assertNull(picker.created(created))
        val state = picker.state.first { it.editor == null && it.search.isEmpty() }
        assertEquals(listOf(a.id, created), state.picked)
    }

    @Test
    fun eachCreateGetsItsOwnEditor() = withPicker { picker ->
        picker.createExercise()
        val first = picker.state.first { it.editor != null }.editor!!
        picker.closeEditor()
        picker.createExercise()
        val second = picker.state.first { it.editor != null && it.editor != first }.editor!!
        assertNotEquals(first.viewModelKey, second.viewModelKey)
    }

    @Test
    fun createdExerciseIsThePickInReplaceMode() = withPicker(ExercisePickerMode.Replace) { picker ->
        picker.createExercise()
        picker.state.first { it.editor != null }
        val created = UUID.randomUUID()
        assertEquals(listOf(created), picker.created(created))
    }

    @Test
    fun createIsRefusedAtTheLimit() {
        val limited = ExerciseRepository(h.db, h.recount, maxCustomExercises = 1)
        withPicker(exercises = limited) { picker ->
            h.exercise("A")
            picker.createExercise()
            val state = picker.state.first { it.limitReached }
            assertNull(state.editor)
        }
    }

    @Test
    fun resetStartsClean() = withPicker { picker ->
        val a = h.exercise("A")
        // Wait for A to load, so the clean state below can't be the empty first load.
        picker.state.first { it.sections?.flatMap { s -> s.exercises }?.size == 1 }
        picker.toggle(a.id)
        picker.setSearch("x")
        picker.setFilter(ExerciseFilter(onlyCustom = true))
        picker.reset()
        val state = picker.state.first { it.sections?.flatMap { s -> s.exercises }?.size == 1 && it.picked.isEmpty() && it.search.isEmpty() && !it.filter.isActive }
        assertEquals(listOf("A"), state.sections?.flatMap { it.exercises }?.map { it.name })
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
