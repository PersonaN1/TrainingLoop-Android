package io.github.personan1.trainingloop.ui.settings

import io.github.personan1.trainingloop.core.BuiltinExercises
import io.github.personan1.trainingloop.data.ExerciseEntity
import io.github.personan1.trainingloop.data.RepositoryHarness
import io.github.personan1.trainingloop.data.TEST_SDK
import io.github.personan1.trainingloop.data.customExercise
import io.github.personan1.trainingloop.data.day
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings → Hidden Exercises and Archive (iOS HiddenExercisesView, ArchivedExercisesView; SPEC D8). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class RestoreExercisesViewModelTest {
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

    private fun withViewModel(kind: RestoreKind, block: suspend (RestoreExercisesViewModel) -> Unit) = runBlocking {
        val viewModel = RestoreExercisesViewModel(kind, h.exercises) { Locale.ENGLISH }
        val collector = launch(Dispatchers.Default) { viewModel.rows.collect {} }
        try {
            withTimeout(10_000) { block(viewModel) }
        } finally {
            collector.cancel()
        }
    }

    private suspend fun RestoreExercisesViewModel.awaitNames(vararg names: String) =
        rows.filterNotNull().first { rows -> rows.map { it.name } == names.toList() }

    @Test
    fun hiddenListsOnlyHiddenBuiltinsAndShowBringsThemBack() = withViewModel(RestoreKind.Hidden) { viewModel ->
        val (first, second) = BuiltinExercises.all.take(2).map { ExerciseEntity.builtin(it, day(1)).copy(isHidden = true) }
        h.db.exerciseDao().insert(first)
        h.db.exerciseDao().insert(second)
        h.db.exerciseDao().insert(customExercise("Custom").copy(isHidden = true))
        val sorted = listOf(first.name, second.name).sortedWith(String.CASE_INSENSITIVE_ORDER)

        viewModel.awaitNames(*sorted.toTypedArray())

        viewModel.restore(first.id).join()
        viewModel.awaitNames(second.name)
        assertFalse(h.db.exerciseDao().getAll().single { it.id == first.id }.isHidden)
    }

    @Test
    fun archiveListsArchivedCustomsByNameAndRestoreBringsThemBack() = withViewModel(RestoreKind.Archived) { viewModel ->
        val row10 = customExercise("Row 10").copy(isArchived = true)
        h.db.exerciseDao().insert(row10)
        h.db.exerciseDao().insert(customExercise("row 2").copy(isArchived = true))
        h.db.exerciseDao().insert(customExercise("Ábs").copy(isArchived = true))
        h.db.exerciseDao().insert(customExercise("Not archived"))

        viewModel.awaitNames("Ábs", "row 2", "Row 10")

        viewModel.restore(row10.id).join()
        viewModel.awaitNames("Ábs", "row 2")
        assertEquals(false, h.db.exerciseDao().getAll().single { it.id == row10.id }.isArchived)
    }

    @Test
    fun emptyListsAreEmptyNotLoading() = withViewModel(RestoreKind.Archived) { viewModel ->
        assertEquals(emptyList(), viewModel.rows.filterNotNull().first())
    }
}
