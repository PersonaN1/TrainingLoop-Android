package io.github.personan1.trainingloop.workout

import android.content.Context
import android.media.AudioManager
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * Calls [onCall] when the audio mode turns to a call (ringing, in a call, VoIP), without READ_PHONE_STATE.
 * Audio focus is held only around signals, so focus loss alone would miss a call that starts between them.
 *
 * TrainingLoop does not pause anything on a call (SPEC D20, TECH T7): the rest and the set timer run on in real
 * time, only their signals are not played. [WorkoutAudio] uses this to cut what still plays when a call comes.
 */
@RequiresApi(Build.VERSION_CODES.S)
class CallModeMonitor(
    private val context: Context,
    private val audioManager: AudioManager,
    private val onCall: () -> Unit,
) {
    private val listener = AudioManager.OnModeChangedListener { mode -> if (isCallMode(mode)) onCall() }

    fun start() = audioManager.addOnModeChangedListener(context.mainExecutor, listener)

    fun stop() = audioManager.removeOnModeChangedListener(listener)
}

/** Ringing, a phone call or a VoIP call: no signals are played then (SPEC D20). */
fun isCallMode(mode: Int): Boolean =
    mode == AudioManager.MODE_RINGTONE || mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION
