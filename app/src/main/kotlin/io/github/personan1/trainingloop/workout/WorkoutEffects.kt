package io.github.personan1.trainingloop.workout

/**
 * Side effects of the running workout, implemented by the foreground service (notification, audio, haptics,
 * wake lock). Called on the main thread, after the state they belong to is published.
 *
 * Attach with [WorkoutController.attach]; it replays the current state at once, so a service started late
 * (or restarted after process death) shows the right notification and wake lock.
 */
interface WorkoutEffects {
    /**
     * Something the notification or the wake lock depends on changed: [WorkoutUiState.activity] or
     * [WorkoutUiState.signalsUntil]. Keystrokes in a comment don't call it.
     */
    fun onStateChanged(state: WorkoutUiState)

    /** Play this now. */
    fun onSignal(signal: WorkoutSignal)

    /** The workout was saved or discarded: drop the notification and stop the service. */
    fun onWorkoutEnded()
}

/**
 * Starts the foreground service when a workout begins or is restored (the service then attaches its
 * [WorkoutEffects]). The app passes one that calls `startForegroundService`; while the app is in the background
 * that may be refused, which the implementation should catch.
 */
fun interface WorkoutServiceLauncher {
    fun start()
}
