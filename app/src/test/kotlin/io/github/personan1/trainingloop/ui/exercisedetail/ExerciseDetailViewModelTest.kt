package io.github.personan1.trainingloop.ui.exercisedetail

import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.ExerciseStats.Metric
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.MuscleGroup
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.data.AppSettingsValues
import io.github.personan1.trainingloop.data.ExerciseEntity
import io.github.personan1.trainingloop.data.ExerciseRepository
import io.github.personan1.trainingloop.data.RepositoryHarness
import io.github.personan1.trainingloop.data.TEST_SDK
import io.github.personan1.trainingloop.data.contents
import io.github.personan1.trainingloop.data.day
import io.github.personan1.trainingloop.data.insertFinishedWorkout
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The exercise screen's state and catalog actions (iOS ExerciseDetailView). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class ExerciseDetailViewModelTest {
    private lateinit var h: RepositoryHarness
    private val settings = MutableStateFlow(AppSettingsValues(weightUnit = WeightUnit.Lb))
    private var inWorkout = false

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        h = RepositoryHarness()
    }

    @AfterTest
    fun tearDown() {
        h.close()
        Dispatchers.resetMain()
    }

    /** Room emits on its own threads: wait in real time, not the test's virtual time. */
    private suspend fun <T> realTimeout(block: suspend () -> T): T =
        withContext(Dispatchers.Default) { withTimeout(5_000) { block() } }

    private fun viewModel(id: UUID, exercises: ExerciseRepository = h.exercises) =
        ExerciseDetailViewModel(id, exercises, h.history, settings, inWorkout = { inWorkout })

    private suspend fun ExerciseDetailViewModel.loaded(): ExerciseDetailUiState {
        load()
        awaitLoad()
        return realTimeout { state.first { it.exercise is ExerciseLoad.Loaded && it.history.workouts != null } }
    }

    @Test
    fun readsTheHistoryAndStatsWithTheChosenUnit() = runTest {
        val squat = h.exercise()
        h.addWorkout(1, squat.id, 60.0)
        h.addWorkout(3, squat.id, 70.0)
        val vm = viewModel(squat.id)
        val state = vm.loaded()
        assertEquals(2, state.history.workouts?.size)
        assertEquals(2, state.history.stats.workoutCount)
        assertEquals(WeightUnit.Lb, state.unit)
        assertEquals(listOf(Metric.BestWeight, Metric.Volume), state.metrics)
        assertEquals(ChartPeriod.ThreeMonths, state.choice.period)

        vm.selectPeriod(ChartPeriod.Year)
        vm.selectMetric(Metric.Volume)
        assertEquals(ChartChoice(Metric.Volume, ChartPeriod.Year), vm.chartChoice.value)
    }

    @Test
    fun aWeightedExerciseDoneWithoutWeightChartsReps() = runTest {
        val pushUp = ExerciseEntity.custom("Push-up", Measure.Reps, weighted = true, primaryGroup = MuscleGroup.Chest, equipment = Equipment.Bodyweight)
        h.db.exerciseDao().insert(pushUp)
        h.db.insertFinishedWorkout(day(2), contents(pushUp.id, weightKg = 0.0, reps = 20))
        val vm = viewModel(pushUp.id)
        val state = vm.loaded()
        assertEquals(listOf(Metric.MaxReps, Metric.TotalReps), state.metrics)
        // The default "Weight" isn't among them: the first one is chosen.
        assertEquals(Metric.MaxReps, vm.chartChoice.value.metric)
    }

    @Test
    fun aMissingExerciseIsReported() = runTest {
        val vm = viewModel(UUID.randomUUID())
        val state = realTimeout { vm.state.first { it.exercise != ExerciseLoad.Loading } }
        assertEquals(ExerciseLoad.Missing, state.exercise)
    }

    @Test
    fun duplicateOffersAFreeNameOrTheLimit() = runTest {
        val squat = h.exercise()
        val copy = assertIs<DuplicateResult.Copy>(viewModel(squat.id).duplicate())
        assertEquals(squat.id, copy.sourceId)
        assertEquals("Squat (2)", copy.name)

        val full = ExerciseRepository(h.db, h.recount, maxCustomExercises = 1)
        assertEquals(DuplicateResult.LimitReached, viewModel(squat.id, full).duplicate())
        assertNull(viewModel(UUID.randomUUID()).duplicate())
    }

    @Test
    fun deleteArchivesAnExerciseWithHistoryAndDeletesAnUnusedOne() = runTest {
        val used = h.exercise("Squat")
        h.addWorkout(1, used.id, 60.0)
        val unused = h.exercise("Lunge")

        val usedVm = viewModel(used.id)
        assertTrue(usedVm.keepsRecords())
        usedVm.remove(Removal.Archive).join()
        assertTrue(usedVm.leaving)
        assertEquals(true, h.exercises.get(used.id)?.isArchived)

        val unusedVm = viewModel(unused.id)
        assertEquals(false, unusedVm.keepsRecords())
        // The running workout keeps it too.
        inWorkout = true
        assertTrue(unusedVm.keepsRecords())
        inWorkout = false
        unusedVm.remove(Removal.Delete).join()
        assertNull(h.exercises.get(unused.id))
    }

    @Test
    fun hideHidesABuiltin() = runTest {
        val squat = h.exercise()
        viewModel(squat.id).remove(Removal.Hide).join()
        assertEquals(true, h.exercises.get(squat.id)?.isHidden)
    }
}
