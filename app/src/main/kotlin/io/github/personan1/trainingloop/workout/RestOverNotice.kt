package io.github.personan1.trainingloop.workout

import io.github.personan1.trainingloop.data.AppSettingsValues
import java.time.Instant

/**
 * "Rest is over" (SPEC D5; iOS `RestNotification`): a one-shot notification at the end of a rest, for when the app
 * can't signal it itself. The set timer's zero uses it too, as "Time is up" (D27).
 *
 * The service plays the signals from the background, but with sounds and voice off there is no sound, and with
 * "Ignore Silent Mode" off the signals use the notification stream, which silent mode and Do Not Disturb mute.
 * Then, while the app is not in front, a notification on its own channel signals the end, and the system's ringer
 * mode decides its sound and vibration. In the app the rest panel and the app's own signals show it.
 *
 * It is gone when the next countdown starts (a new rest or set timer, ±10 on a rest, a resume), when the workout
 * is saved or discarded, and when the app comes back to the front (iOS `clearDelivered`, `MainActivity.onResume`).
 */
class RestOverNotice(private val poster: Poster) {
    interface Poster {
        /**
         * Posts the notice of [kind] with the text [next] ("Next: Squat, set 2 · 60 kg × 8"), without sound or
         * vibration when [silent]. Replaces one already shown.
         */
        fun post(kind: Kind, next: String?, silent: Boolean)

        fun cancel()
    }

    enum class Kind { RestOver, TimeUp }

    private var countdownUntil: Instant? = null

    /** Every new state of the running workout: a new countdown takes the last notice away. */
    fun onStateChanged(state: WorkoutUiState) {
        val until = state.signalsUntil
        if (until != null && until != countdownUntil) poster.cancel()
        countdownUntil = until
    }

    /**
     * A signal of the running workout, played on time. [next] is the line about the next set, read only when a
     * notice is posted; null when no set is left.
     */
    fun onSignal(signal: WorkoutSignal, settings: AppSettingsValues, appInForeground: Boolean, next: () -> String?) {
        val kind = when (signal) {
            WorkoutSignal.RestEnded -> Kind.RestOver
            WorkoutSignal.SetTimeUp -> Kind.TimeUp
            else -> return
        }
        if (appInForeground || appSignals(settings)) return
        // iOS: the standard sound when any signal is on (it follows the ringer); none when all are off.
        val silent = settings.soundSet == null && !settings.voicePrompts && !settings.vibration
        poster.post(kind, if (kind == Kind.RestOver) next() else null, silent)
    }

    /** The workout was saved or discarded. */
    fun onWorkoutEnded() {
        countdownUntil = null
        poster.cancel()
    }

    companion object {
        /**
         * Whether the app signals the end itself, even on the lock screen and in silent mode: a sound or the voice
         * on, and "Ignore Silent Mode" on (iOS `RestNotification.appSignals`).
         */
        fun appSignals(settings: AppSettingsValues): Boolean =
            (settings.soundSet != null || settings.voicePrompts) && settings.ignoreSilentMode
    }
}
