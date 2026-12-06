package io.github.personan1.trainingloop

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import io.github.personan1.trainingloop.data.AppContainer
import io.github.personan1.trainingloop.data.AppSettingsValues
import io.github.personan1.trainingloop.data.contentLanguage
import io.github.personan1.trainingloop.data.installRegionLocale
import io.github.personan1.trainingloop.workout.WorkoutController
import io.github.personan1.trainingloop.workout.WorkoutServiceHost
import io.github.personan1.trainingloop.workout.WorkoutSignalPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

class TrainingLoopApplication : Application(), WorkoutServiceHost {
    lateinit var container: AppContainer
        private set

    override val workoutController: WorkoutController get() = container.workout

    override val workoutSettings: Flow<AppSettingsValues> get() = container.workoutSettings

    override fun createWorkoutSignalPlayer(context: Context): WorkoutSignalPlayer =
        container.createWorkoutSignalPlayer(context)

    override fun onCreate() {
        super.onCreate()
        // Before the container: its day clock reads the first weekday of the system region at once.
        installRegionLocale(this)
        container = AppContainer(this, CoroutineScope(SupervisorJob() + Dispatchers.Default))
        // A new day, time zone or region while the process lives: the screens that show today follow it.
        container.dayClock.start(this, container.scope)
        // A workout in progress when the process was killed comes back at launch: its timers and the service (D19).
        MainScope().launch { container.workout.restore() }
    }

    /**
     * A language change does not restart the process: the example template names follow it here, not only at the
     * next launch. Also covers a per-app language (Android 13+), which reaches the application as a configuration.
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        container.onLanguageChanged(contentLanguage(newConfig))
        // A region change can move the first weekday.
        container.dayClock.refresh()
    }
}
