package io.github.personan1.trainingloop.data

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.preferencesDataStore
import io.github.personan1.trainingloop.workout.WorkoutController
import io.github.personan1.trainingloop.workout.WorkoutService
import io.github.personan1.trainingloop.workout.WorkoutSignalEffects
import io.github.personan1.trainingloop.workout.WorkoutSignalPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

/** Manual DI: the database, repositories and settings, created once by the `Application`. */
class AppContainer(context: Context, val scope: CoroutineScope) {
    private val appContext = context.applicationContext

    val database: TrainingLoopDatabase = TrainingLoopDatabase.create(appContext)
    val settings = AppSettings(appContext.settingsDataStore)

    /** Record badges are counted again in the background on the application scope, one count after another. */
    val recordRecount = RecordRecount(database, scope)

    val history = HistoryRepository(database)
    val workouts = WorkoutRepository(database, recordRecount)
    val exercises = ExerciseRepository(database, recordRecount)
    val templates = TemplateRepository(database)
    val sessions = SessionRepository(database)

    private val seeder = Seeder(database, appContext.settingsDataStore)

    /**
     * Launch-time seeding, as iOS does when the container is created: built-in exercises, the example templates
     * once (SPEC D18) and their names in the current language. Anything that reads templates or exercises for
     * the first time should wait for it. The result is iOS `ExampleDeletions.hadExamplesBefore`
     * (false on a fresh install; null if seeding failed).
     */
    val initialization: Deferred<Boolean?> = scope.async {
        try {
            seeder.runAtLaunch()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Launch seeding failed", e)
            null
        }
    }

    /** Main-thread scope of the workout runtime: the controller and the signals are confined to the main thread. */
    private val workoutScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * Settings as a value at hand for the workout runtime: the controller (weight unit), the service (Show on lock
     * screen) and the signals, read on every signal (sound set, voice, Ignore Silent Mode). The DataStore is read
     * off the main thread ([flowOn]): its first read holds the store's lock until the collector resumes, so a
     * main-thread collector would make every other reader (launch seeding) wait for the main thread.
     */
    val workoutSettings: StateFlow<AppSettingsValues> by lazy {
        settings.values.flowOn(Dispatchers.Default).stateIn(workoutScope, SharingStarted.Eagerly, AppSettingsValues())
    }

    /**
     * The running workout, one per process (iOS `WorkoutController`). Created on first use, on the main thread;
     * the stored in-progress workout is read at once and brought back by [WorkoutController.restore], which the
     * `Application` calls at launch. Starting a workout starts [WorkoutService].
     */
    val workout: WorkoutController by lazy {
        WorkoutController.create(appContext, this, WorkoutService.launcher(appContext))
    }

    /** The sound, voice and vibration of [WorkoutService]; one per service instance (released in its onDestroy). */
    fun createWorkoutSignalPlayer(context: Context): WorkoutSignalPlayer =
        WorkoutSignalEffects.create(context, { workoutSettings.value }, workoutScope)

    private companion object {
        const val TAG = "AppContainer"
    }
}
