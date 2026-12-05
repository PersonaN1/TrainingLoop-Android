package io.github.personan1.trainingloop.data

import io.github.personan1.trainingloop.core.ExerciseSummary
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.core.TemplateExercise
import io.github.personan1.trainingloop.core.TemplateItem
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The History reads (iOS HistoryReaderTests) and the running workout's queries. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class HistoryRepositoryTest {
    private lateinit var h: RepositoryHarness

    @BeforeTest
    fun setUp() {
        h = RepositoryHarness()
    }

    @AfterTest
    fun tearDown() = h.close()

    @Test
    fun readsExerciseHistoryAndRecordHistory() = runTest {
        val squat = h.exercise()
        val first = h.addWorkout(1, squat.id, 60.0, sets = 2)
        h.addWorkout(3, squat.id, 70.0, sets = 3)

        val read = h.history.exerciseHistory(squat.id)
        assertEquals(listOf(day(1), day(3)), read.workouts.map { it.startedAt })
        assertEquals(first.id, read.workouts.first().workoutId)
        assertEquals(List(3) { PlannedSet(reps = 5, weightKg = 70.0) }, read.workouts.last().sets)
        assertEquals(70.0, read.stats.bestWeight?.value)

        val history = h.history.recordHistory(listOf(squat.id))
        assertEquals(2, history[squat.id]?.size)
        assertEquals(2, history[squat.id]?.first()?.size)
    }

    @Test
    fun pagesAreNewestFirst() = runTest {
        val squat = h.exercise()
        for (n in 1..5) h.db.insertFinishedWorkout(day(n), contents(squat.id, 50.0))
        h.db.insertFinishedWorkout(day(6), contents(squat.id, 50.0), isActive = true)
        assertEquals(5, h.history.count())
        assertEquals((5 downTo 1).map(::day), h.history.page(0).map { it.startedAt })
        assertEquals(emptyList(), h.history.page(1))
        assertEquals(5, h.history.observePages(1).first().size)
        assertEquals(5, h.history.observeCount().first())
    }

    @Test
    fun lastSetsComeFromTheNewestWorkoutInEntryOrder() = runTest {
        val squat = h.exercise()
        h.db.insertFinishedWorkout(day(1), contents(squat.id, 50.0, sets = 3))
        // Done twice in the newest workout: the first entry's sets, then the second's.
        val twice = TemplateDefinition(
            items = listOf(
                TemplateItem.Exercise(TemplateExercise(exerciseID = squat.id, sets = listOf(PlannedSet(reps = 5, weightKg = 60.0), PlannedSet(reps = 4, weightKg = 60.0)), restSeconds = 90)),
                TemplateItem.Exercise(TemplateExercise(exerciseID = squat.id, sets = listOf(PlannedSet(reps = 10, weightKg = 40.0)), restSeconds = 90)),
            ),
        )
        h.db.insertFinishedWorkout(day(2), twice)

        val last = h.history.lastSets(listOf(squat.id))
        assertEquals(
            listOf(PlannedSet(reps = 5, weightKg = 60.0), PlannedSet(reps = 4, weightKg = 60.0), PlannedSet(reps = 10, weightKg = 40.0)),
            last[squat.id],
        )
        val other = h.exercise("Bench")
        assertTrue(other.id !in h.history.lastSets(listOf(other.id)))
    }

    @Test
    fun weightHistoryAndCatalogSummaries() = runTest {
        val squat = h.exercise()
        val pullUp = h.exercise("Pull-up")
        h.db.insertFinishedWorkout(day(1), contents(squat.id, 80.0, reps = 3))
        h.db.insertFinishedWorkout(
            day(2),
            TemplateDefinition(listOf(TemplateItem.Exercise(TemplateExercise(exerciseID = pullUp.id, sets = listOf(PlannedSet(reps = 12)), restSeconds = 90)))),
        )
        assertEquals(setOf(squat.id), h.history.exerciseIdsWithWeightHistory(listOf(squat.id, pullUp.id)))
        assertEquals(emptySet(), h.history.exerciseIdsWithWeightHistory(emptyList()))

        val summaries = h.history.exerciseSummaries(mapOf(squat.id to Measure.Reps, pullUp.id to Measure.Reps))
        assertEquals(ExerciseSummary(1, ExerciseSummary.Best.Weight(80.0, 3)), summaries[squat.id])
        assertEquals(ExerciseSummary(1, ExerciseSummary.Best.Reps(12)), summaries[pullUp.id])
    }

    @Test
    fun recountWritesOnlyChangedCountsAndSkipsActiveWorkouts() = runTest {
        val squat = h.exercise()
        val first = h.db.insertFinishedWorkout(day(1), contents(squat.id, 60.0))
        val second = h.db.insertFinishedWorkout(day(2), contents(squat.id, 70.0))
        val running = h.db.insertFinishedWorkout(day(3), contents(squat.id, 90.0), isActive = true)

        val changes = h.recount.recordCountChanges(setOf(squat.id))
        assertEquals(setOf(h.record(second.id).orderedEntries.first().entry.id), changes.keys)

        h.recount.start(listOf(squat.id))
        h.recount.finish()
        assertEquals(0, h.recordCount(first.id))
        assertTrue(h.recordCount(second.id) > 0)
        assertEquals(0, h.recordCount(running.id))
        assertTrue(h.recount.recordCountChanges(setOf(squat.id)).isEmpty())
    }

    @Test
    fun recountAllCountsEveryExercise() = runTest {
        val squat = h.exercise()
        h.db.insertFinishedWorkout(day(1), contents(squat.id, 60.0))
        val second = h.db.insertFinishedWorkout(day(2), contents(squat.id, 70.0))
        h.recount.startAll()
        h.recount.finish()
        assertTrue(h.recordCount(second.id) > 0)
    }

    @Test
    fun failedRecountIsLoggedNotThrownAndTheNextOneRuns() = runTest {
        val uncaught = CopyOnWriteArrayList<Throwable>()
        val scope = CoroutineScope(SupervisorJob() + CoroutineExceptionHandler { _, e -> uncaught += e })
        try {
            val recount = RecordRecount(h.db, scope)
            val squat = h.exercise()
            h.db.insertFinishedWorkout(day(1), contents(squat.id, 60.0))
            val second = h.db.insertFinishedWorkout(day(2), contents(squat.id, 70.0))

            // The count's reads fail (as on a full disk or a corrupt page): the old counts stay, nothing escapes.
            val sql = h.db.openHelper.writableDatabase
            sql.execSQL("ALTER TABLE workout_set RENAME TO workout_set_gone")
            recount.start(listOf(squat.id))
            recount.finish()
            recount.refresh(listOf(squat.id))
            assertEquals(emptyList(), uncaught)
            assertTrue(scope.isActive)
            sql.execSQL("ALTER TABLE workout_set_gone RENAME TO workout_set")
            assertEquals(0, h.recordCount(second.id))

            // The chain goes on after a failed count.
            recount.start(listOf(squat.id))
            recount.finish()
            assertEquals(emptyList(), uncaught)
            assertTrue(h.recordCount(second.id) > 0)
        } finally {
            scope.cancel()
        }
    }
}
