package io.github.personan1.trainingloop.workout

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import androidx.test.core.app.ApplicationProvider
import io.github.personan1.trainingloop.core.SoundSet
import io.github.personan1.trainingloop.data.AppSettingsValues
import io.github.personan1.trainingloop.data.TEST_SDK
import io.github.personan1.trainingloop.core.SoundCue
import kotlin.test.AfterTest
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAudioManager

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class WorkoutAudioTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val shadowAudio: ShadowAudioManager = shadowOf(audioManager)
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private var settings = AppSettingsValues(soundSet = SoundSet.Glass, voicePrompts = false, ignoreSilentMode = true)
    /** What played: cue, set and whether it ignores silent mode. */
    private val plays = mutableListOf<String>()
    private var released = 0
    private var playable = true

    private inner class FakeSound(val name: String, override val length: Duration) : SignalSound {
        override fun play(): Boolean {
            if (playable) plays += name
            return playable
        }

        override fun stop() = Unit

        override fun release() {
            released++
        }
    }

    private val makeSound: (SoundCue, SoundSet, Boolean) -> SignalSound = { cue, set, alarm ->
        val length = when (cue) {
            SoundCue.Countdown -> 500.milliseconds
            SoundCue.RestEnd -> 1500.milliseconds
            SoundCue.Finish -> 2.seconds
        }
        FakeSound("$cue/$set/${if (alarm) "alarm" else "notification"}", length)
    }
    private val audio = WorkoutAudio(context, { settings }, scope, dispatcher, makeSound)

    @AfterTest
    fun tearDown() = audio.release()

    @Test
    fun soundsAreMadeOnceAndFreedWithTheService() {
        audio.begin()
        audio.begin()
        settle()
        audio.countdown(3)
        settle()
        audio.release()

        assertEquals(listOf("Countdown/Glass/alarm"), plays)
        assertEquals(SoundCue.entries.size, released)
    }

    @Test
    fun aChangedSoundSetPlaysAtOnce() {
        audio.countdown(3)
        settle()
        settings = settings.copy(soundSet = SoundSet.Marimba)
        audio.countdown(2)
        settle()

        assertEquals(listOf("Countdown/Glass/alarm", "Countdown/Marimba/alarm"), plays)
    }

    @Test
    fun aSoundTheSystemCannotPlayGivesFocusBack() {
        playable = false
        audio.restEnded()
        settle()

        assertEquals(emptyList(), plays)
        assertFalse(audio.hasFocus)
    }

    private fun settle() = scope.runCurrent()

    private fun advanceSeconds(seconds: Double) {
        scope.advanceTimeBy((seconds * 1000).toLong())
        scope.runCurrent()
    }

    @Test
    fun aSignalDucksMusicAndGivesFocusBackAfterAQuietSecond() {
        audio.begin()
        settle()
        audio.countdown(3)
        settle()

        assertTrue(audio.hasFocus)
        val request = assertNotNull(shadowAudio.lastAudioFocusRequest).audioFocusRequest
        assertEquals(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK, request.focusGain)
        assertEquals(AudioAttributes.USAGE_ALARM, request.audioAttributes.usage)

        // The tick is half a second; the next one a second later keeps the music ducked.
        advanceSeconds(1.0)
        audio.countdown(2)
        settle()
        assertTrue(audio.hasFocus)
        advanceSeconds(1.4)
        assertTrue(audio.hasFocus)
        advanceSeconds(0.2)
        assertFalse(audio.hasFocus)
        assertEquals(listOf("Countdown/Glass/alarm", "Countdown/Glass/alarm"), plays)
    }

    @Test
    fun silentModeIsFollowedWithoutIgnoreSilentMode() {
        settings = settings.copy(ignoreSilentMode = false)
        audio.restEnded()
        settle()

        val request = assertNotNull(shadowAudio.lastAudioFocusRequest).audioFocusRequest
        assertEquals(AudioAttributes.USAGE_NOTIFICATION_EVENT, request.audioAttributes.usage)
        assertEquals(listOf("RestEnd/Glass/notification"), plays)
    }

    @Test
    fun nothingPlaysWithSoundAndVoiceOff() {
        settings = settings.copy(soundSet = null, voicePrompts = false)
        audio.begin()
        audio.countdown(3)
        audio.restEnded()
        audio.setTimeUp()
        audio.finished()
        settle()

        assertFalse(audio.hasFocus)
        assertNull(shadowAudio.lastAudioFocusRequest)
        assertNull(audio.speech)
        assertEquals(emptyList(), plays)
    }

    @Test
    fun stoppedCutsTheSignalAndGivesFocusBackAtOnce() {
        audio.restEnded()
        settle()
        assertTrue(audio.hasFocus)

        audio.end()

        assertFalse(audio.hasFocus)
    }

    @Test
    fun aSignalStillRenderingIsDroppedWhenStopped() {
        audio.countdown(1)
        audio.end()
        settle()

        assertFalse(audio.hasFocus)
        assertNull(shadowAudio.lastAudioFocusRequest)
    }

    @Test
    fun noSignalsDuringACall() {
        audioManager.mode = AudioManager.MODE_IN_CALL
        audio.countdown(3)
        audio.restEnded()
        settle()

        assertNull(shadowAudio.lastAudioFocusRequest)
        assertEquals(emptyList(), plays)
    }

    @Test
    fun theServiceStopsOnlyAfterTheFinishRun() {
        var stopped = false
        audio.finished()
        audio.whenIdle { stopped = true }
        assertFalse(stopped)

        settle()
        assertTrue(audio.hasFocus)
        assertFalse(stopped)
        assertEquals(listOf("Finish/Glass/alarm"), plays)

        // Two seconds of the run and a quiet second.
        advanceSeconds(2.9)
        assertFalse(stopped)
        advanceSeconds(0.2)
        assertFalse(audio.hasFocus)
        assertTrue(stopped)
    }

    @Test
    fun withNothingPlayingTheServiceStopsAtOnce() {
        settings = settings.copy(soundSet = null)
        var stopped = false
        audio.finished()
        audio.whenIdle { stopped = true }

        assertTrue(stopped)
    }

    @Test
    fun theVoiceCountsDownAndSaysTheRestIsOver() {
        settings = settings.copy(soundSet = null, voicePrompts = true)
        audio.begin()
        val engine = assertNotNull(audio.speech)
        audio.onSpeechInit(TextToSpeech.SUCCESS)

        audio.countdown(3)
        assertEquals("3", shadowOf(engine).lastSpokenText)
        assertTrue(audio.hasFocus)

        audio.restEnded()
        assertEquals("Rest is over", shadowOf(engine).lastSpokenText)

        audio.setTimeUp()
        assertEquals("Time is up", shadowOf(engine).lastSpokenText)
    }

    @Test
    fun theWordsComeAfterTheEndSignal() {
        settings = settings.copy(voicePrompts = true)
        audio.begin()
        val engine = assertNotNull(audio.speech)
        audio.onSpeechInit(TextToSpeech.SUCCESS)
        settle()

        audio.restEnded()
        settle()

        assertEquals(listOf("RestEnd/Glass/alarm"), plays)
        assertEquals("Rest is over", shadowOf(engine).lastSpokenText)
    }

    @Test
    fun withTheVoiceTheCountdownIsSpokenNotTicked() {
        settings = settings.copy(voicePrompts = true)
        audio.begin()
        audio.onSpeechInit(TextToSpeech.SUCCESS)
        audio.countdown(1)
        settle()

        assertEquals(emptyList(), plays)
        assertEquals("1", shadowOf(assertNotNull(audio.speech)).lastSpokenText)
    }

    @Test
    fun wordsWaitForTheVoiceToBeReady() {
        settings = settings.copy(soundSet = null, voicePrompts = true)
        audio.countdown(2)
        val engine = assertNotNull(audio.speech)
        assertNull(shadowOf(engine).lastSpokenText)

        audio.onSpeechInit(TextToSpeech.SUCCESS)

        assertEquals("2", shadowOf(engine).lastSpokenText)
    }

    @Test
    fun withoutAWorkingVoiceTheCountdownTicks() {
        settings = settings.copy(voicePrompts = true)
        audio.begin()
        assertNotNull(audio.speech)
        // No engine installed, or it is disabled.
        audio.onSpeechInit(TextToSpeech.ERROR)
        assertNull(audio.speech)

        audio.countdown(3)
        settle()
        assertEquals(listOf("Countdown/Glass/alarm"), plays)

        // The end signal still plays; the words are dropped.
        audio.restEnded()
        settle()
        assertEquals(listOf("Countdown/Glass/alarm", "RestEnd/Glass/alarm"), plays)
    }

    @Test
    fun aFailedVoiceIsTriedAgainAtTheNextCountdown() {
        settings = settings.copy(voicePrompts = true)
        audio.begin()
        audio.onSpeechInit(TextToSpeech.ERROR)

        audio.begin()
        val engine = assertNotNull(audio.speech)
        // Still ticks while the new engine starts.
        audio.countdown(2)
        settle()
        assertEquals(listOf("Countdown/Glass/alarm"), plays)
        assertNull(shadowOf(engine).lastSpokenText)

        audio.onSpeechInit(TextToSpeech.SUCCESS)
        audio.countdown(1)
        settle()
        assertEquals("1", shadowOf(engine).lastSpokenText)
        assertEquals(listOf("Countdown/Glass/alarm"), plays)
    }

    @Test
    @Config(qualifiers = "ru")
    fun theVoiceSpeaksTheInterfaceLanguage() {
        val russian = WorkoutAudio(context, { settings.copy(soundSet = null, voicePrompts = true) }, scope, dispatcher, makeSound)
        russian.begin()
        val engine = assertNotNull(russian.speech)
        russian.onSpeechInit(TextToSpeech.SUCCESS)

        russian.restEnded()

        assertEquals("Отдых окончен", shadowOf(engine).lastSpokenText)
        russian.release()
    }
}
