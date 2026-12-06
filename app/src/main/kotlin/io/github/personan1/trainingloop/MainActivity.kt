package io.github.personan1.trainingloop

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.personan1.trainingloop.data.DebugSeeds
import io.github.personan1.trainingloop.data.contentLanguage
import io.github.personan1.trainingloop.tips.TipsStore
import io.github.personan1.trainingloop.ui.TrainingLoopApp
import io.github.personan1.trainingloop.workout.WorkoutNotification
import io.github.personan1.trainingloop.workout.WorkoutService

class MainActivity : ComponentActivity() {
    private val container get() = (application as TrainingLoopApplication).container

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = container
        // Debug builds: sample data from the launch intent's extras (no-op in release). Not again after recreation.
        if (savedInstanceState == null) {
            DebugSeeds.apply(container, intent)
            openWorkoutIfAsked(intent)
        }
        // hideTips / showAllTips (iOS launch arguments): before the first frame, in every build; once per process,
        // so a rotation doesn't bring closed tips back but a task restored in a new process still reads them.
        if (savedInstanceState == null || !TipsStore.launchExtrasRead) TipsStore.applyLaunchExtras(this, intent)
        // The language this activity is shown in (a per-app language before Android 13 reaches only activities):
        // the example names follow it. No-op when they already do.
        container.onLanguageChanged(contentLanguage())
        setContent { TrainingLoopApp(container) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openWorkoutIfAsked(intent)
    }

    override fun onStart() {
        super.onStart()
        // Back in the app: a new day or time zone may have come while it was away (the midnight timer sleeps too).
        container.dayClock.refresh()
    }

    override fun onResume() {
        super.onResume()
        // Back in the app: a delivered "Rest is over" has done its job (iOS `clearDelivered`).
        WorkoutNotification.cancelRestOver(this)
        val workout = container.workout
        if (workout.state.value.workout == null) return
        // The service may have been refused while the app was in the background; starting it again is harmless.
        WorkoutService.launcher(this).start()
        // D19: "Is the workout still going?" after two hours without a tick.
        workout.checkForgotten()
    }

    /** A tap on the workout notification opens the workout screen. */
    private fun openWorkoutIfAsked(intent: Intent?) {
        if (intent?.getBooleanExtra(WorkoutNotification.EXTRA_OPEN_WORKOUT, false) == true) {
            container.workout.setPresented(true)
        }
    }
}
