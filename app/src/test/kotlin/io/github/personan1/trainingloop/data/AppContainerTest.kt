package io.github.personan1.trainingloop.data

import androidx.test.core.app.ApplicationProvider
import io.github.personan1.trainingloop.TrainingLoopApplication
import io.github.personan1.trainingloop.core.BuiltinExercises
import io.github.personan1.trainingloop.core.Measure
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The wiring: the application's container seeds at launch on its scope and its repositories share one database. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class AppContainerTest {
    @Test
    fun launchSeedsBuiltinsAndExamplesAndRecountRunsOnTheAppScope() = runTest {
        // Robolectric runs TrainingLoopApplication.onCreate: this is the one container the app creates.
        val container = ApplicationProvider.getApplicationContext<TrainingLoopApplication>().container
        try {
            assertEquals(false, container.initialization.await(), "a fresh install had no examples before")
            assertEquals(BuiltinExercises.all.size, container.database.exerciseDao().builtins().size)
            assertEquals(3, container.templates.count(), "the three example templates (D18)")

            val exercise = container.database.exerciseDao().builtins().first { it.weighted && it.measure == Measure.Reps }
            val workouts = container.database
            val first = workouts.insertFinishedWorkout(day(1), contents(exercise.id, weightKg = 100.0))
            val second = workouts.insertFinishedWorkout(day(2), contents(exercise.id, weightKg = 110.0))
            container.recordRecount.start(listOf(exercise.id))
            container.recordRecount.finish()
            val counts = workouts.workoutDao().recordCountsOf(listOf(exercise.id)).associate { it.id to it.recordCount }
            val firstEntry = workouts.workoutDao().entriesOf(first.id).single().id
            val secondEntry = workouts.workoutDao().entriesOf(second.id).single().id
            assertEquals(0, counts[firstEntry], "the first workout is the baseline")
            assertTrue(checkNotNull(counts[secondEntry]) > 0, "a heavier set is a record")
            assertEquals(2, container.history.count())
        } finally {
            container.database.close()
        }
    }
}
