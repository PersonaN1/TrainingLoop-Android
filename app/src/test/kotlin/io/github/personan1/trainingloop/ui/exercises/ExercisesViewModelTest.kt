package io.github.personan1.trainingloop.ui.exercises

import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.ExerciseFilter
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.MuscleGroup
import io.github.personan1.trainingloop.data.AppSettingsValues
import io.github.personan1.trainingloop.data.ExerciseEntity
import io.github.personan1.trainingloop.data.ExerciseRepository
import io.github.personan1.trainingloop.data.MergeProblem
import io.github.personan1.trainingloop.data.RepositoryHarness
import io.github.personan1.trainingloop.data.TEST_SDK
import io.github.personan1.trainingloop.data.customExercise
import io.github.personan1.trainingloop.core.WeightUnit
import java.util.Locale
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Exercises tab: catalog lines, filter, "+", merging (iOS ExercisesView; SPEC D8, D24). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class ExercisesViewModelTest {
    private lateinit var h: RepositoryHarness
    private val settings = MutableStateFlow(AppSettingsValues())
    private var inWorkout: Set<UUID> = emptySet()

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

    private fun withViewModel(
        exercises: ExerciseRepository = h.exercises,
        block: suspend (ExercisesViewModel) -> Unit,
    ) = runBlocking {
        val viewModel = ExercisesViewModel(exercises, h.history, settings, { it in inWorkout }, { Locale.ENGLISH })
        val collector = launch(Dispatchers.Default) { viewModel.state.collect {} }
        try {
            withTimeout(TIMEOUT_MS) { block(viewModel) }
        } finally {
            collector.cancel()
        }
    }

    private suspend fun insert(exercise: ExerciseEntity) = exercise.also { h.db.exerciseDao().insert(it) }

    private suspend fun ExercisesViewModel.awaitNames(vararg names: String) =
        state.first { state -> state.sections?.flatMap { it.exercises }?.map { it.name } == names.toList() }

    @Test
    fun showsVisibleExercisesWithTheirLines() = withViewModel { viewModel ->
        val squat = h.exercise("Squat")
        insert(customExercise("Hidden").copy(isHidden = true))
        insert(customExercise("Archived").copy(isArchived = true))
        h.addWorkout(1, squat.id, 80.0, reps = 6)
        h.addWorkout(2, squat.id, 70.0, reps = 8)
        viewModel.refreshSummaries()

        val state = viewModel.state.first { it.summaries[squat.id]?.workoutCount == 2 }
        assertEquals(listOf("Squat"), state.sections?.flatMap { it.exercises }?.map { it.name })
        assertEquals(1, state.exerciseCount)
        val line = state.summary(squat)
        assertEquals(io.github.personan1.trainingloop.core.ExerciseSummary.Best.Weight(80.0, 6), line.best)
    }

    @Test
    fun onlyDoneUsesTheSummaries() = withViewModel { viewModel ->
        val squat = h.exercise("Squat")
        h.exercise("Lunge")
        h.addWorkout(1, squat.id, 80.0)
        viewModel.refreshSummaries()
        viewModel.state.first { it.summaries[squat.id] != null }

        viewModel.setFilter(ExerciseFilter(onlyDone = true))
        viewModel.awaitNames("Squat")
        viewModel.setSearch("lun")
        viewModel.setFilter(ExerciseFilter())
        viewModel.awaitNames("Lunge")
    }

    @Test
    fun weightUnitFollowsSettings() = withViewModel { viewModel ->
        viewModel.state.first { it.weightUnit == WeightUnit.Kg }
        settings.value = AppSettingsValues(weightUnit = WeightUnit.Lb)
        viewModel.state.first { it.weightUnit == WeightUnit.Lb }
    }

    @Test
    fun newExerciseStartsWithTheFiltersGroupAndEquipment() = withViewModel { viewModel ->
        assertEquals(
            io.github.personan1.trainingloop.ui.navigation.ExerciseEditorTarget.New(MuscleGroup.FullBody, Equipment.Bodyweight),
            viewModel.newExerciseTarget(),
        )
        viewModel.setFilter(ExerciseFilter(group = MuscleGroup.Back, equipment = Equipment.Band))
        val target = assertNotNull(viewModel.newExerciseTarget())
        assertEquals(MuscleGroup.Back, target.primaryGroup)
        assertEquals(Equipment.Band, target.equipment)
    }

    @Test
    fun newExerciseIsRefusedAtTheLimit() {
        val limited = ExerciseRepository(h.db, h.recount, maxCustomExercises = 1)
        withViewModel(limited) { viewModel ->
            h.exercise("Squat")
            assertNull(viewModel.newExerciseTarget())
            viewModel.state.first { it.limitReached }
            viewModel.dismissLimit()
            viewModel.state.first { !it.limitReached }
        }
    }

    @Test
    fun mergeAsksWhichToKeepAndMovesTheHistory() = withViewModel { viewModel ->
        val a = h.exercise("A")
        val b = h.exercise("B")
        h.addWorkout(1, a.id, 50.0)
        h.addWorkout(2, a.id, 55.0)
        h.addWorkout(3, b.id, 60.0)
        viewModel.awaitNames("A", "B")

        viewModel.startSelecting()
        viewModel.toggleSelected(a.id)
        viewModel.startMerge()
        assertNull(viewModel.state.value.merging)
        viewModel.toggleSelected(b.id)
        viewModel.state.first { it.selection.selected.size == 2 }
        viewModel.startMerge()
        val pair = viewModel.state.first { it.merging != null }.merging!!
        assertEquals(listOf("A" to 2, "B" to 1), listOf(pair.first.name to pair.firstCount, pair.second.name to pair.secondCount))

        viewModel.merge(other = b.id, kept = a.id)
        val state = viewModel.state.first { it.sections?.flatMap { s -> s.exercises }?.map { e -> e.name } == listOf("A") }
        h.recount.finish()
        assertEquals(false, state.selection.active)
        assertNull(state.merging)
        viewModel.state.first { it.summaries[a.id]?.workoutCount == 3 }
    }

    @Test
    fun mergeIsRefusedForDifferentMeasuresAndTheRunningWorkout() = withViewModel { viewModel ->
        val reps = h.exercise("Reps")
        val time = insert(
            ExerciseEntity.custom("Plank", Measure.Time, weighted = false, primaryGroup = MuscleGroup.Abs, equipment = Equipment.Bodyweight),
        )
        val other = h.exercise("Other")
        viewModel.awaitNames("Other", "Reps", "Plank")

        viewModel.startSelecting()
        viewModel.toggleSelected(reps.id)
        viewModel.toggleSelected(time.id)
        viewModel.state.first { it.selection.selected.size == 2 }
        viewModel.startMerge()
        assertEquals(MergeProblem.Measure, viewModel.state.first { it.refusal != null }.refusal?.problem)
        viewModel.dismissRefusal()

        inWorkout = setOf(other.id)
        viewModel.toggleSelected(time.id)
        viewModel.toggleSelected(other.id)
        viewModel.state.first { it.selection.selected == setOf(reps.id, other.id) }
        viewModel.startMerge()
        assertEquals(MergeProblem.InWorkout, viewModel.state.first { it.refusal != null }.refusal?.problem)
    }

    @Test
    fun mergeFindsAnExerciseHiddenBySearch() = withViewModel { viewModel ->
        val bench = h.exercise("Bench Press")
        val row = h.exercise("Barbell Row")
        viewModel.awaitNames("Barbell Row", "Bench Press")

        viewModel.startSelecting()
        viewModel.toggleSelected(bench.id)
        viewModel.setSearch("row")
        viewModel.awaitNames("Barbell Row")
        viewModel.toggleSelected(row.id)
        viewModel.state.first { it.selection.selected.size == 2 }
        viewModel.startMerge()
        val pair = viewModel.state.first { it.merging != null }.merging!!
        assertEquals(setOf(bench.id, row.id), setOf(pair.first.id, pair.second.id))
    }

    @Test
    fun selectionDropsExercisesThatAreGone() = withViewModel { viewModel ->
        val a = h.exercise("A")
        h.exercise("B")
        viewModel.awaitNames("A", "B")
        viewModel.startSelecting()
        viewModel.toggleSelected(a.id)
        viewModel.state.first { a.id in it.selection.selected }
        h.exercises.delete(a.id)
        viewModel.state.first { it.selection.active && it.selection.selected.isEmpty() }
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
