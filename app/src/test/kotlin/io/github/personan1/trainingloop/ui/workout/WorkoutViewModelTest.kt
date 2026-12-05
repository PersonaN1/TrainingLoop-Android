package io.github.personan1.trainingloop.ui.workout

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.data.TEST_SDK
import io.github.personan1.trainingloop.data.TrainingLoopDatabase
import io.github.personan1.trainingloop.data.closeAndDrain
import io.github.personan1.trainingloop.data.inMemoryDatabase
import io.github.personan1.trainingloop.workout.Fixture
import io.github.personan1.trainingloop.workout.definition
import io.github.personan1.trainingloop.workout.single
import io.github.personan1.trainingloop.workout.superset
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The workout screen's own state over a real [io.github.personan1.trainingloop.workout.WorkoutController]. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class WorkoutViewModelTest {
    private lateinit var db: TrainingLoopDatabase
    private val store = ViewModelStore()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = inMemoryDatabase()
    }

    @AfterTest
    fun tearDown() {
        store.clear()
        db.closeAndDrain()
        Dispatchers.resetMain()
    }

    private inline fun <reified T : ViewModel> create(noinline make: () -> T): T =
        ViewModelProvider.create(store, viewModelFactory { initializer { make() } })[T::class.java.name + store.keys().size, T::class]

    private fun TestScope.fixture() = Fixture(this, db)

    private fun Fixture.viewModel() = create { WorkoutViewModel(controller, exercises, settings) }

    /** Squat 2 × 60 kg × 5 and Bench 1 × 40 kg × 8, started. */
    private suspend fun Fixture.start() {
        val squat = exercise("Squat")
        val bench = exercise("Bench")
        val template = template(
            definition(
                single(squat.id, PlannedSet(reps = 5, weightKg = 60.0), PlannedSet(reps = 5, weightKg = 60.0)),
                single(bench.id, PlannedSet(reps = 8, weightKg = 40.0)),
            ),
        )
        assertTrue(controller.start(template))
    }

    @Test
    fun finishWithNothingTickedAsksToDiscard() = runTest {
        val f = fixture()
        f.start()
        val vm = f.viewModel()
        vm.finish()
        assertTrue(vm.ui.value.confirmingFinish)
        assertNull(f.state.finishingAt)
        vm.dismissFinishConfirmation()
        assertFalse(vm.ui.value.confirmingFinish)
        vm.finish()
        vm.discard()
        assertFalse(vm.ui.value.confirmingFinish)
        assertNull(f.state.workout)
    }

    @Test
    fun finishWithATickOpensTheSummary() = runTest {
        val f = fixture()
        f.start()
        val vm = f.viewModel()
        f.controller.toggle(f.sets()[0].id)
        vm.finish()
        assertFalse(vm.ui.value.confirmingFinish)
        assertNotNull(f.state.finishingAt)
    }

    @Test
    fun theRestOpensFullScreenOnlyWhileItRuns() = runTest {
        val f = fixture()
        f.start()
        val vm = f.viewModel()
        vm.expandRest()
        assertFalse(vm.ui.value.restExpanded)
        f.controller.toggle(f.sets()[0].id)
        assertNotNull(f.state.rest)
        vm.expandRest()
        assertTrue(vm.ui.value.restExpanded)
        // The rest ended: the next one starts in the panel again.
        f.controller.skipRest()
        assertFalse(vm.ui.value.restExpanded)
    }

    @Test
    fun collapsedExercisesAndPickerResetForANewWorkout() = runTest {
        val f = fixture()
        f.start()
        val vm = f.viewModel()
        val id = f.workout.items[0].exercises[0].id
        vm.collapse(id)
        vm.openPicker(WorkoutPickerTarget.Add)
        assertEquals(setOf(id), vm.ui.value.collapsed)
        vm.expand(id)
        assertTrue(vm.ui.value.collapsed.isEmpty())
        vm.collapse(id)
        f.controller.discard()
        f.start()
        assertEquals(WorkoutScreenUi(), vm.ui.value)
    }

    @Test
    fun onlyTheCommentFieldHidesThePanels() = runTest {
        val f = fixture()
        f.start()
        val vm = f.viewModel()
        val (squat, bench) = f.workout.items.map { it.exercises[0].id }
        vm.setCommentFocused(squat, true)
        assertEquals(squat, vm.ui.value.commentFocused)
        // Focus moves to another comment: the new one gains it before or after the old one loses it.
        vm.setCommentFocused(bench, true)
        vm.setCommentFocused(squat, false)
        assertEquals(bench, vm.ui.value.commentFocused)
        vm.setCommentFocused(bench, false)
        assertNull(vm.ui.value.commentFocused)
    }

    @Test
    fun pickerAddsAndReplacesExercises() = runTest {
        val f = fixture()
        f.start()
        val vm = f.viewModel()
        val row = f.exercise("Row")
        vm.openPicker(WorkoutPickerTarget.Add)
        vm.pick(listOf(row.id))
        assertNull(vm.ui.value.picker)
        f.controller.state.first { it.workout?.items?.size == 3 }
        assertEquals(row.id, f.workout.items[2].exercises[0].exerciseID)

        val press = f.exercise("Press")
        val bench = f.workout.items[1].exercises[0]
        vm.openPicker(WorkoutPickerTarget.Replace(bench.id))
        assertIs<WorkoutPickerTarget.Replace>(vm.ui.value.picker)
        vm.pick(listOf(press.id))
        f.controller.state.first { state -> state.workout?.items?.get(1)?.exercises?.get(0)?.exerciseID == press.id }

        // Cancelled: nothing changes.
        vm.openPicker(WorkoutPickerTarget.Add)
        vm.pick(emptyList())
        assertNull(vm.ui.value.picker)
        assertEquals(3, f.workout.items.size)
    }

    @Test
    fun changeOrderMovesByStepAndByDrag() = runTest {
        val f = fixture()
        f.start()
        val vm = f.viewModel()
        val (squat, bench) = f.workout.items.map { it.exercises[0].id }
        vm.startReordering()
        assertTrue(vm.ui.value.reordering)
        vm.moveRowBy(squat, 1)
        assertEquals(listOf(bench, squat), f.workout.items.map { it.exercises[0].id })
        // Out of range: nothing.
        vm.moveRowBy(squat, 1)
        assertEquals(listOf(bench, squat), f.workout.items.map { it.exercises[0].id })

        vm.dragRow(squat, bench)
        assertEquals(listOf(squat, bench), vm.orderRows(f.workout, vm.ui.value.dragOrder).map { it.exercise.id })
        // The workout changes only on drop.
        assertEquals(listOf(bench, squat), f.workout.items.map { it.exercises[0].id })
        vm.finishDrag()
        assertNull(vm.ui.value.dragOrder)
        assertEquals(listOf(squat, bench), f.workout.items.map { it.exercises[0].id })
        vm.stopReordering()
        assertFalse(vm.ui.value.reordering)
    }

    @Test
    fun droppingBetweenASupersetJoinsIt() = runTest {
        val f = fixture()
        val a = f.exercise("A")
        val b = f.exercise("B")
        val c = f.exercise("C")
        assertTrue(f.controller.start(f.template(definition(single(c.id, PlannedSet(reps = 5)), superset(a.id, b.id)))))
        val vm = f.viewModel()
        val ids = WorkoutOrderRow.rows(f.workout.items).map { it.exercise.id }
        vm.dragRow(ids[0], ids[1])
        vm.finishDrag()
        val items = f.workout.items
        assertEquals(1, items.size)
        assertEquals(listOf(a.id, c.id, b.id), items[0].exercises.map { it.exerciseID })
    }

    @Test
    fun collapsingTheWorkoutKeepsItRunning() = runTest {
        val f = fixture()
        f.start()
        val vm = f.viewModel()
        assertTrue(f.state.isPresented)
        vm.collapseWorkout()
        assertFalse(f.state.isPresented)
        assertNotNull(f.state.workout)
    }
}
