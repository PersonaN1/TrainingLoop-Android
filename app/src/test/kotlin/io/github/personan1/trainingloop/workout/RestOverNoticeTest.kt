package io.github.personan1.trainingloop.workout

import io.github.personan1.trainingloop.data.AppSettingsValues
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RestOverNoticeTest {
    private val calls = mutableListOf<String>()
    private val notice = RestOverNotice(
        object : RestOverNotice.Poster {
            override fun post(kind: RestOverNotice.Kind, next: String?, silent: Boolean) {
                calls += "post $kind $next${if (silent) " silent" else ""}"
            }

            override fun cancel() {
                calls += "cancel"
            }
        },
    )
    private val next = { "Next: Squat, set 2" }
    private val soundsOff = AppSettingsValues(soundSet = null)

    @Test
    fun theAppSignalsItselfWithASoundOrTheVoiceAndSilentModeIgnored() {
        assertTrue(RestOverNotice.appSignals(AppSettingsValues()))
        assertTrue(RestOverNotice.appSignals(AppSettingsValues(soundSet = null, voicePrompts = true)))
        assertFalse(RestOverNotice.appSignals(soundsOff))
        assertFalse(RestOverNotice.appSignals(AppSettingsValues(ignoreSilentMode = false)))
        assertFalse(RestOverNotice.appSignals(AppSettingsValues(voicePrompts = true, ignoreSilentMode = false)))
    }

    @Test
    fun theEndOfARestIsPostedOnlyWhenNeededAndTheAppIsNotInFront() {
        notice.onSignal(WorkoutSignal.RestEnded, AppSettingsValues(), appInForeground = false, next)
        notice.onSignal(WorkoutSignal.RestEnded, soundsOff, appInForeground = true, next)
        assertEquals(emptyList(), calls)

        notice.onSignal(WorkoutSignal.RestEnded, soundsOff, appInForeground = false, next)
        notice.onSignal(WorkoutSignal.RestEnded, AppSettingsValues(ignoreSilentMode = false), appInForeground = false) { null }
        assertEquals(listOf("post RestOver Next: Squat, set 2", "post RestOver null"), calls)
    }

    @Test
    fun theSetTimersZeroIsTimeIsUpWithoutText() {
        notice.onSignal(WorkoutSignal.SetTimeUp, soundsOff, appInForeground = false, next)
        assertEquals(listOf("post TimeUp null"), calls)
    }

    @Test
    fun otherSignalsPostNothing() {
        for (signal in listOf(WorkoutSignal.Countdown(3, TimerKind.Rest), WorkoutSignal.Stopped, WorkoutSignal.Finished)) {
            notice.onSignal(signal, soundsOff, appInForeground = false, next)
        }
        assertEquals(emptyList(), calls)
    }

    @Test
    fun withAllSignalsOffItIsSilent() {
        notice.onSignal(WorkoutSignal.RestEnded, AppSettingsValues(soundSet = null, vibration = false), false, next)
        assertEquals(listOf("post RestOver Next: Squat, set 2 silent"), calls)
    }

    @Test
    fun aNewCountdownAndTheWorkoutsEndTakeItAway() {
        val end = Instant.parse("2026-12-06T10:00:00Z")
        notice.onStateChanged(WorkoutUiState(signalsUntil = end))
        notice.onStateChanged(WorkoutUiState(signalsUntil = end))
        notice.onStateChanged(WorkoutUiState(signalsUntil = null))
        notice.onStateChanged(WorkoutUiState(signalsUntil = end.plusSeconds(10)))
        notice.onWorkoutEnded()
        assertEquals(listOf("cancel", "cancel", "cancel"), calls)
    }
}
