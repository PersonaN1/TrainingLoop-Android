package io.github.personan1.trainingloop.workout

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.content.getSystemService
import io.github.personan1.trainingloop.data.AppSettingsValues

/** What [WorkoutSignalEffects] vibrates; a fake in tests. */
interface SignalHaptics {
    /** A light tap on each of the 3-2-1 (iOS system sound 1519, the "peek"). */
    fun tick()

    /** The standard vibration at the end of a rest or of the set timer (iOS `kSystemSoundID_Vibrate`). */
    fun end()
}

/**
 * Vibration of the rest and set-timer signals (SPEC D20 "Vibration"). Reads [settings] on every call, so a change
 * in Settings during a workout applies to the next signal, as on iOS.
 *
 * Uses the same alarm/notification usage as the sounds: the default touch usage is dropped when the user turns
 * off touch feedback and may be suppressed with the screen off.
 */
class WorkoutHaptics(context: Context, private val settings: () -> AppSettingsValues) : SignalHaptics {
    private val vibrator = context.getSystemService<Vibrator>()

    override fun tick() = vibrate(TICK)

    override fun end() = vibrate(END)

    private fun vibrate(effect: VibrationEffect) {
        val vibrator = vibrator ?: return
        val values = settings()
        if (!values.vibration || !vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val usage = if (values.ignoreSilentMode) VibrationAttributes.USAGE_ALARM else VibrationAttributes.USAGE_NOTIFICATION
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(usage))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(effect, signalAttributes(values.ignoreSilentMode))
        }
    }

    private companion object {
        val TICK: VibrationEffect = VibrationEffect.createOneShot(30, 120)
        val END: VibrationEffect = VibrationEffect.createOneShot(400, VibrationEffect.DEFAULT_AMPLITUDE)
    }
}
