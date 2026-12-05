package io.github.personan1.trainingloop.workout

import io.github.personan1.trainingloop.core.SoundSet
import io.github.personan1.trainingloop.data.TEST_SDK
import kotlin.test.Test
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import io.github.personan1.trainingloop.core.SoundSynth
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Robolectric's static AudioTrack never gets its data, so a fake track stands in for one the system set up. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class SoundPreviewPlayerTest {
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private val player = SoundPreviewPlayer(scope, dispatcher)

    @Test
    fun aTrackTheSystemCannotSetUpStaysSilentWithoutCrashing() {
        player.play(SoundSet.Marimba, ignoreSilentMode = true)
        scope.runCurrent()
        assertFalse(player.isPlaying)

        player.play(SoundSet.Note, ignoreSilentMode = false)
        scope.advanceTimeBy(5_000)
        scope.runCurrent()
        assertFalse(player.isPlaying)
    }

    /** A track the system set up, recording `play()`. */
    private class FakeTrack(attributes: AudioAttributes) : AudioTrack(
        attributes,
        AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SoundSynth.sampleRate.toInt())
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build(),
        4096,
        MODE_STREAM,
        AudioManager.AUDIO_SESSION_ID_GENERATE,
    ) {
        var plays = 0
        var releases = 0

        override fun getState(): Int = STATE_INITIALIZED

        override fun play() {
            plays++
        }

        override fun release() {
            releases++
            super.release()
        }
    }

    @Test
    fun thePreviewIsPlayedAndFreedAfterItsSound() {
        val tracks = mutableListOf<FakeTrack>()
        val playing = SoundPreviewPlayer(scope, dispatcher) { _, attributes -> FakeTrack(attributes).also { tracks += it } }
        playing.play(SoundSet.Glass, ignoreSilentMode = true)
        scope.runCurrent()

        val track = tracks.single()
        assertEquals(1, track.plays)
        assertTrue(playing.isPlaying)

        scope.advanceTimeBy(5_000)
        scope.runCurrent()
        assertFalse(playing.isPlaying)
        assertEquals(1, track.releases)
    }

    @Test
    fun releaseCancelsAPreviewStillRendering() {
        player.play(SoundSet.Glass, ignoreSilentMode = true)
        player.release()
        scope.runCurrent()

        assertFalse(player.isPlaying)
    }
}
