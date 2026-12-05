package io.github.personan1.trainingloop.workout

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class WorkoutSignalEffectsTest {
    private class FakeAudio : SignalAudio {
        val calls = mutableListOf<String>()

        override fun begin() {
            calls += "begin"
        }

        override fun end() {
            calls += "end"
        }

        override fun countdown(secondsLeft: Int) {
            calls += "countdown $secondsLeft"
        }

        override fun restEnded() {
            calls += "restEnded"
        }

        override fun setTimeUp() {
            calls += "setTimeUp"
        }

        override fun finished() {
            calls += "finished"
        }

        override fun whenIdle(action: () -> Unit) {
            calls += "whenIdle"
            action()
        }

        override fun release() {
            calls += "release"
        }
    }

    private class FakeHaptics : SignalHaptics {
        val calls = mutableListOf<String>()

        override fun tick() {
            calls += "tick"
        }

        override fun end() {
            calls += "end"
        }
    }

    private val audio = FakeAudio()
    private val haptics = FakeHaptics()
    private var inCall = false
    private val effects = WorkoutSignalEffects(audio, haptics) { inCall }

    private fun state(signalsUntil: Instant?) = WorkoutUiState(signalsUntil = signalsUntil)

    @Test
    fun `a rest's signals play with vibration`() {
        listOf(3, 2, 1).forEach { effects.onSignal(WorkoutSignal.Countdown(it, TimerKind.Rest)) }
        effects.onSignal(WorkoutSignal.RestEnded)

        assertEquals(listOf("countdown 3", "countdown 2", "countdown 1", "restEnded"), audio.calls)
        assertEquals(listOf("tick", "tick", "tick", "end"), haptics.calls)
    }

    @Test
    fun `the set timer ends with its own words`() {
        effects.onSignal(WorkoutSignal.Countdown(1, TimerKind.SetTimer))
        effects.onSignal(WorkoutSignal.SetTimeUp)

        assertEquals(listOf("countdown 1", "setTimeUp"), audio.calls)
        assertEquals(listOf("tick", "end"), haptics.calls)
    }

    @Test
    fun `stopped cuts the audio and finished plays the final run without vibration`() {
        effects.onSignal(WorkoutSignal.Stopped)
        effects.onSignal(WorkoutSignal.Finished)

        assertEquals(listOf("end", "finished"), audio.calls)
        assertEquals(emptyList(), haptics.calls)
    }

    @Test
    fun `the audio gets ready once per countdown`() {
        val endsAt = Instant.parse("2026-10-05T10:01:30Z")
        effects.onStateChanged(state(null))
        effects.onStateChanged(state(endsAt))
        // Another change of the notification during the same countdown.
        effects.onStateChanged(state(endsAt))
        // +10 s moves the end.
        effects.onStateChanged(state(endsAt.plusSeconds(10)))
        effects.onStateChanged(state(null))
        effects.onStateChanged(state(endsAt.plusSeconds(10)))

        assertEquals(listOf("begin", "begin", "begin"), audio.calls)
    }

    @Test
    fun `no vibration during a call`() {
        inCall = true
        effects.onSignal(WorkoutSignal.Countdown(3, TimerKind.Rest))
        effects.onSignal(WorkoutSignal.RestEnded)

        assertEquals(emptyList(), haptics.calls)
        // The audio checks the call itself; the rest is not paused (SPEC D20).
        assertEquals(listOf("countdown 3", "restEnded"), audio.calls)
    }

    @Test
    fun `as the service's player it plays the same signals`() {
        val player: WorkoutSignalPlayer = effects
        player.play(WorkoutSignal.Countdown(1, TimerKind.Rest))
        player.play(WorkoutSignal.Stopped)

        assertEquals(listOf("countdown 1", "end"), audio.calls)
        assertEquals(listOf("tick"), haptics.calls)
    }

    @Test
    fun `the service stops after the last signal`() {
        var stopped = false
        effects.onWorkoutEnded()
        effects.whenIdle { stopped = true }
        effects.release()

        assertEquals(true, stopped)
        assertEquals(listOf("whenIdle", "release"), audio.calls)
    }
}
