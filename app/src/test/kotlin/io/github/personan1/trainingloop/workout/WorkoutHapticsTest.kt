package io.github.personan1.trainingloop.workout

import android.content.Context
import android.os.Vibrator
import androidx.test.core.app.ApplicationProvider
import io.github.personan1.trainingloop.data.AppSettingsValues
import io.github.personan1.trainingloop.data.TEST_SDK
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class WorkoutHapticsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val vibrator = shadowOf(context.getSystemService(Vibrator::class.java))
    private var settings = AppSettingsValues(vibration = true)
    private val haptics = WorkoutHaptics(context) { settings }

    @Test
    fun vibratesOnTheSignals() {
        haptics.end()
        assertTrue(vibrator.isVibrating)
    }

    @Test
    fun theSettingIsReadOnEverySignal() {
        settings = settings.copy(vibration = false)
        haptics.tick()
        haptics.end()
        assertFalse(vibrator.isVibrating)
    }
}
