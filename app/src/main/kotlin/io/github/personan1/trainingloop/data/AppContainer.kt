package io.github.personan1.trainingloop.data

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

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

    private companion object {
        const val TAG = "AppContainer"
    }
}
