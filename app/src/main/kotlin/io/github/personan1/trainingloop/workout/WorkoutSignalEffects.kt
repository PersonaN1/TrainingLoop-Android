package io.github.personan1.trainingloop.workout

import android.content.Context
import android.media.AudioManager
import androidx.core.content.getSystemService
import io.github.personan1.trainingloop.data.AppSettingsValues
import java.time.Instant
import kotlinx.coroutines.CoroutineScope

/**
 * The audio and haptics of a workout: plays the controller's [WorkoutSignal]s (iOS: the controller's calls into
 * `WorkoutAudio`) with [WorkoutAudio] and [WorkoutHaptics].
 *
 * It is the service's [WorkoutSignalPlayer]: `WorkoutServiceHost.createWorkoutSignalPlayer` returns [create].
 * [play] plays a signal, [onStateChanged] (forwarded by the service with every state) gets the audio ready for
 * each new countdown, [whenIdle] holds the service's stop until the final run has played, [release] frees the
 * tracks and the voice. It is also a complete [WorkoutEffects] for the audio side: [onStateChanged] gets the
 * sounds and the voice ready when a countdown with signals starts (iOS `audio.begin()`); [onWorkoutEnded] does
 * nothing, the service stops itself through [whenIdle].
 */
class WorkoutSignalEffects(
    private val audio: SignalAudio,
    private val haptics: SignalHaptics,
    /** Ringing or in a call: no vibration either then (SPEC D20 "signals are not played"). */
    private val inCall: () -> Boolean = { false },
) : WorkoutEffects, WorkoutSignalPlayer {
    private var signalsUntil: Instant? = null

    /** A new countdown with signals (a rest started, resumed or moved, a set timer started) gets the audio ready. */
    override fun onStateChanged(state: WorkoutUiState) {
        val until = state.signalsUntil
        if (until != null && until != signalsUntil) audio.begin()
        signalsUntil = until
    }

    override fun onSignal(signal: WorkoutSignal) {
        when (signal) {
            is WorkoutSignal.Countdown -> {
                vibrate { haptics.tick() }
                audio.countdown(signal.secondsLeft)
            }
            WorkoutSignal.RestEnded -> {
                vibrate { haptics.end() }
                audio.restEnded()
            }
            WorkoutSignal.SetTimeUp -> {
                vibrate { haptics.end() }
                audio.setTimeUp()
            }
            WorkoutSignal.Stopped -> audio.end()
            WorkoutSignal.Finished -> audio.finished()
        }
    }

    override fun onWorkoutEnded() = Unit

    override fun play(signal: WorkoutSignal) = onSignal(signal)

    /** Runs [action] once the last signal has played and focus is given back; at once when nothing plays. */
    override fun whenIdle(action: () -> Unit) = audio.whenIdle(action)

    override fun release() = audio.release()

    private inline fun vibrate(block: () -> Unit) {
        if (!inCall()) block()
    }

    companion object {
        /**
         * The real audio and vibration, ready at once: the sounds of the chosen set are rendered and the voice
         * engine started now, so the first "3" of a rest is not late (the service lives for the whole workout).
         * [settings] is read on every signal; [scope] should run on `Dispatchers.Main.immediate`.
         */
        fun create(context: Context, settings: () -> AppSettingsValues, scope: CoroutineScope): WorkoutSignalEffects {
            val audioManager = context.getSystemService<AudioManager>()
            val audio = WorkoutAudio(context, settings, scope)
            audio.begin()
            return WorkoutSignalEffects(
                audio = audio,
                haptics = WorkoutHaptics(context, settings),
                inCall = { audioManager != null && isCallMode(audioManager.mode) },
            )
        }
    }
}
