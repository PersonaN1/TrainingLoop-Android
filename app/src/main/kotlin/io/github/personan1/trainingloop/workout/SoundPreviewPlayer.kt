package io.github.personan1.trainingloop.workout

import android.media.AudioAttributes
import android.media.AudioTrack
import io.github.personan1.trainingloop.core.SoundCue
import io.github.personan1.trainingloop.core.SoundSet
import io.github.personan1.trainingloop.core.SoundSynth
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Plays the end-of-rest signal of a sound set when it is picked in Settings (iOS `WorkoutAudio.preview`). A new
 * preview cuts the previous one. The stream follows "Ignore Silent Mode" as the workout does, so the preview is
 * heard exactly when the real signal would be. Independent of a running workout's [WorkoutAudio]: its own short
 * track, no audio focus (a sample in Settings is not worth ducking music for). Main thread only.
 */
class SoundPreviewPlayer(
    private val scope: CoroutineScope,
    private val renderDispatcher: CoroutineDispatcher = Dispatchers.Default,
    /** Makes the track of the samples; a fake in tests. */
    private val makeTrack: (FloatArray, AudioAttributes) -> AudioTrack = ::staticPcmTrack,
) {
    private var track: AudioTrack? = null
    private var job: Job? = null

    /** The sample now playing, for tests. */
    internal val isPlaying: Boolean get() = track != null

    fun play(set: SoundSet, ignoreSilentMode: Boolean) {
        job?.cancel()
        stop()
        job = scope.launch {
            val samples = withContext(renderDispatcher) { SoundSynth.samples(SoundCue.RestEnd, set) }
            val next = makeTrack(samples, signalAttributes(ignoreSilentMode))
            track = next
            // A track the system could not set up stays silent rather than crash Settings.
            if (next.state != AudioTrack.STATE_INITIALIZED) return@launch stop()
            try {
                next.play()
            } catch (_: IllegalStateException) {
                return@launch stop()
            }
            try {
                delay(soundLength(samples) + TAIL)
            } finally {
                if (track === next) stop()
            }
        }
    }

    fun release() {
        job?.cancel()
        stop()
    }

    private fun stop() {
        track?.release()
        track = null
    }

    private companion object {
        val TAIL = 200.milliseconds
    }
}
