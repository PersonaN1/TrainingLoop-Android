package io.github.personan1.trainingloop.workout

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import io.github.personan1.trainingloop.data.AppSettingsValues
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * What [WorkoutService] needs from the app; the `Application` implements it (TrainingLoopApplication).
 */
interface WorkoutServiceHost {
    /** The process-wide controller ([WorkoutController.create]). */
    val workoutController: WorkoutController

    /** Settings: the notification follows "Show on lock screen" (`AppContainer.settings.values`). */
    val workoutSettings: Flow<AppSettingsValues>

    /** The clock of [workoutController]: the wake lock's timeout is counted against it. */
    val workoutClock: WorkoutClock get() = SystemWorkoutClock

    /**
     * An activity of the app is visible: "Rest is over" ([RestOverNotice]) is posted only when it is not. The
     * process is then above its foreground service's importance.
     */
    val isAppInForeground: Boolean
        get() {
            val info = ActivityManager.RunningAppProcessInfo()
            ActivityManager.getMyMemoryState(info)
            return info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        }

    /** Plays the signals (sound, voice, vibration: `WorkoutAudio` + `WorkoutHaptics`); called once per service. */
    fun createWorkoutSignalPlayer(context: Context): WorkoutSignalPlayer = WorkoutSignalPlayer.Silent
}

/** The audio and haptics behind [WorkoutService] (iOS `WorkoutAudio`). */
interface WorkoutSignalPlayer {
    /**
     * Every new state of the running workout, as [WorkoutEffects.onStateChanged]: a new countdown with signals
     * gets the sounds and the voice ready with the settings of that moment (iOS `audio.begin()` at each rest and
     * set-timer start).
     */
    fun onStateChanged(state: WorkoutUiState) {}

    /** Plays [signal] now; [WorkoutSignal.Stopped] cuts off what still plays and releases the audio focus. */
    fun play(signal: WorkoutSignal)

    /** Runs [action] (on the main thread) once nothing plays any more: the service stops after the final sound. */
    fun whenIdle(action: () -> Unit) = action()

    /** The service is gone. */
    fun release() {}

    object Silent : WorkoutSignalPlayer {
        override fun play(signal: WorkoutSignal) = Unit
    }
}

/**
 * Foreground service (type specialUse) for the whole workout: it keeps the ongoing notification (the Android
 * form of the iOS Live Activity, [WorkoutNotification]) and plays the rest and set-timer signals while the app is
 * in the background or the screen is off. The workout itself lives in [WorkoutController]; this only hosts its
 * [WorkoutEffects].
 *
 * - Started by [launcher] when a workout starts or is restored; stops itself when the workout is saved or
 *   discarded, after the final sound ([WorkoutSignalPlayer.whenIdle]).
 * - A workout lasts an hour and more, but sound is only needed at the end of a rest or a set timer, so a partial
 *   wake lock is held only while [WorkoutUiState.signalsUntil] is set, until then plus [WAKE_LOCK_MARGIN], and for
 *   [SIGNAL_TAIL] after each sound. Otherwise the CPU may sleep: the notification's chronometer runs in the system.
 * - The notification's buttons come back as [ACTION_COMPLETE_SET], [ACTION_ADD_REST], [ACTION_SKIP_REST],
 *   [ACTION_START_SET_TIMER] and [ACTION_STOP_SET_TIMER] and go to [WorkoutController.perform] (iOS intents).
 * - "Rest is over" ([RestOverNotice]): when the app can't signal the end of a rest or a set timer itself and is not
 *   in front, a one-shot notification does (SPEC D5).
 * - Sticky: after the process was killed with a workout running the system restarts it; the controller reads the
 *   stored workout and [WorkoutController.restore] resumes its timers.
 */
class WorkoutService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var host: WorkoutServiceHost
    private lateinit var controller: WorkoutController
    private lateinit var notification: WorkoutNotification
    private lateinit var wakeLock: WorkoutWakeLock
    private lateinit var player: WorkoutSignalPlayer
    private lateinit var restOver: RestOverNotice
    private var settings = AppSettingsValues()
    private val effects = Effects()
    private var isForeground = false
    private var isEnding = false
    private var showOnLockScreen = true

    /** What the notification shows now; an unchanged one isn't posted again (iOS `LiveActivityManager.lastState`). */
    private var shown: Shown? = null

    private data class Shown(val activity: WorkoutActivity, val showOnLockScreen: Boolean, val pastZero: Boolean)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        host = application as WorkoutServiceHost
        controller = host.workoutController
        notification = WorkoutNotification(this)
        notification.createChannel()
        val lock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
            .apply { setReferenceCounted(false) }
        wakeLock = WorkoutWakeLock(AndroidLock(lock), host.workoutClock)
        player = host.createWorkoutSignalPlayer(this)
        restOver = RestOverNotice(RestOverPoster())
        // Replays the current state at once: the notification goes up before onStartCommand returns.
        controller.attach(effects)
        scope.launch { host.workoutSettings.collect { settings = it } }
        scope.launch {
            host.workoutSettings.map { it.showOnLockScreen }.distinctUntilChanged().collect { show ->
                showOnLockScreen = show
                controller.state.value.takeIf { it.workout != null }?.let(::render)
            }
        }
        // A sticky restart after the process was killed: the app may not be in front to restore it.
        scope.launch { controller.restore() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        WorkoutNotification.Button.forAction(intent?.action)?.let { controller.perform(it.command) }
        val state = controller.state.value
        // startForegroundService must be followed by startForeground, even when there is nothing to show.
        if (!isForeground) {
            val activity = state.activity?.takeIf { state.workout != null }
            if (activity != null) render(state) else startForeground(notification.placeholder())
        }
        if (state.workout == null && !isEnding) shutdown()
        return START_STICKY
    }

    override fun onDestroy() {
        controller.detach(effects)
        wakeLock.release()
        player.release()
        scope.cancel()
        super.onDestroy()
    }

    private inner class Effects : WorkoutEffects {
        override fun onStateChanged(state: WorkoutUiState) {
            isEnding = false
            render(state)
            wakeLock.follow(state.signalsUntil)
            player.onStateChanged(state)
            restOver.onStateChanged(state)
        }

        override fun onSignal(signal: WorkoutSignal) {
            player.play(signal)
            restOver.onSignal(signal, settings, host.isAppInForeground) {
                controller.state.value.activity?.content?.takeIf { it.exerciseName != null }?.let(notification::nextText)
            }
            // A set on time at zero: the same state, but its chronometer now counts up (no "-0:05").
            controller.state.value.takeIf { it.workout != null }?.let(::render)
            // Long enough for the sound to start playing; the audio system keeps the device awake while it plays.
            if (signal != WorkoutSignal.Stopped) wakeLock.holdFor(SIGNAL_TAIL)
        }

        override fun onWorkoutEnded() {
            isEnding = true
            restOver.onWorkoutEnded()
            // The final sound (WorkoutSignal.Finished) came just before: only its tail is left.
            wakeLock.shortenTo(SIGNAL_TAIL)
            // After the controller call returns, so the last signal has been handed to the player.
            scope.launch(Dispatchers.Main) {
                player.whenIdle {
                    // A new workout started meanwhile keeps the service.
                    if (isEnding && controller.state.value.workout == null) shutdown()
                }
            }
        }
    }

    private fun render(state: WorkoutUiState) {
        val activity = state.activity ?: return
        val now = host.workoutClock.now()
        val key = Shown(activity, showOnLockScreen, WorkoutNotification.isPastZero(activity.content, now))
        if (key == shown && isForeground) return
        val built = notification.build(activity, showOnLockScreen, now)
        shown = key
        if (isForeground) {
            getSystemService(NotificationManager::class.java).notify(WorkoutNotification.NOTIFICATION_ID, built)
        } else {
            startForeground(built)
        }
    }

    private fun startForeground(built: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(WorkoutNotification.NOTIFICATION_ID, built, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(WorkoutNotification.NOTIFICATION_ID, built)
            }
            isForeground = true
        } catch (error: IllegalStateException) {
            // ForegroundServiceStartNotAllowedException: started from the background. The workout runs on; the
            // app starts the service again when it is back in front.
            Log.w(TAG, "The workout service could not go to the foreground", error)
            stopSelf()
        }
    }

    private fun shutdown() {
        wakeLock.release()
        shown = null
        if (isForeground) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            isForeground = false
        }
        stopSelf()
    }

    private inner class RestOverPoster : RestOverNotice.Poster {
        private val manager get() = getSystemService(NotificationManager::class.java)

        override fun post(kind: RestOverNotice.Kind, next: String?, silent: Boolean) {
            manager.notify(WorkoutNotification.REST_OVER_NOTIFICATION_ID, notification.buildRestOver(kind, next, silent))
        }

        override fun cancel() = manager.cancel(WorkoutNotification.REST_OVER_NOTIFICATION_ID)
    }

    private class AndroidLock(private val lock: PowerManager.WakeLock) : WorkoutWakeLock.Lock {
        override val isHeld: Boolean get() = lock.isHeld

        override fun acquire(timeoutMillis: Long) = lock.acquire(timeoutMillis)

        override fun release() {
            if (lock.isHeld) lock.release()
        }
    }

    companion object {
        const val ACTION_SHOW = "io.github.personan1.trainingloop.workout.SHOW"
        const val ACTION_COMPLETE_SET = "io.github.personan1.trainingloop.workout.COMPLETE_SET"
        const val ACTION_ADD_REST = "io.github.personan1.trainingloop.workout.ADD_REST"
        const val ACTION_SKIP_REST = "io.github.personan1.trainingloop.workout.SKIP_REST"
        const val ACTION_START_SET_TIMER = "io.github.personan1.trainingloop.workout.START_SET_TIMER"
        const val ACTION_STOP_SET_TIMER = "io.github.personan1.trainingloop.workout.STOP_SET_TIMER"

        private const val TAG = "WorkoutService"
        private const val WAKE_LOCK_TAG = "TrainingLoop:workout"

        /** Past the last countdown's end: the end signal and "Rest is over" still play. */
        val WAKE_LOCK_MARGIN: Duration = Duration.ofSeconds(5)

        /** Awake after each sound, so it starts playing even when the countdown is already over. */
        val SIGNAL_TAIL: Duration = Duration.ofSeconds(5)

        /**
         * The [WorkoutServiceLauncher] for [WorkoutController.create]: starts this service in the foreground.
         * While the app is in the background Android 12+ may refuse; the workout runs on without the notification
         * then, and the app should call it again when it is back in front while a workout runs.
         */
        fun launcher(context: Context): WorkoutServiceLauncher {
            val appContext = context.applicationContext
            return WorkoutServiceLauncher {
                try {
                    appContext.startForegroundService(Intent(appContext, WorkoutService::class.java).setAction(ACTION_SHOW))
                } catch (error: IllegalStateException) {
                    // ForegroundServiceStartNotAllowedException (API 31+) or a background start (API 26+).
                    Log.w(TAG, "The workout service could not be started", error)
                }
            }
        }
    }
}

/**
 * The partial wake lock of the workout: held only while a countdown has signals to play (TrainingLoop, unlike
 * SetLoop, doesn't keep the CPU awake for the whole workout). Timeouts are counted on [clock], the controller's
 * wall clock; the lock itself is not reference-counted, so each acquire replaces the previous timeout.
 */
internal class WorkoutWakeLock(private val lock: Lock, private val clock: WorkoutClock) {
    interface Lock {
        val isHeld: Boolean

        fun acquire(timeoutMillis: Long)

        fun release()
    }

    /** When the current hold ends; meaningless while not [Lock.isHeld]. */
    private var heldUntil: Instant? = null

    /** Held until [signalsUntil] plus the margin; released when that is null or already over. */
    fun follow(signalsUntil: Instant?) {
        val until = signalsUntil?.plus(WorkoutService.WAKE_LOCK_MARGIN)
        if (until == null || until <= clock.now()) release() else hold(until)
    }

    /** Held at least [duration] more; a longer hold stays. */
    fun holdFor(duration: Duration) {
        val until = clock.now().plus(duration)
        val current = heldUntil
        if (lock.isHeld && current != null && current >= until) return
        hold(until)
    }

    /** Held no more than [duration] more. */
    fun shortenTo(duration: Duration) {
        if (!lock.isHeld) return
        val until = clock.now().plus(duration)
        val current = heldUntil
        if (current != null && current <= until) return
        hold(until)
    }

    fun release() {
        heldUntil = null
        lock.release()
    }

    private fun hold(until: Instant) {
        val millis = Duration.between(clock.now(), until).toMillis()
        if (millis <= 0) return release()
        heldUntil = until
        lock.acquire(millis)
    }
}
