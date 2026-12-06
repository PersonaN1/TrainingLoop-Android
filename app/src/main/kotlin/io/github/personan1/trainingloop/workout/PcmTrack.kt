package io.github.personan1.trainingloop.workout

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import io.github.personan1.trainingloop.core.SoundSynth
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** A static mono 16-bit track holding [samples] from [SoundSynth], ready to `play()`. The caller releases it. */
internal fun staticPcmTrack(samples: FloatArray, attributes: AudioAttributes): AudioTrack {
    val pcm = ShortArray(samples.size) { (samples[it] * Short.MAX_VALUE).toInt().toShort() }
    val track = AudioTrack.Builder()
        .setAudioAttributes(attributes)
        .setAudioFormat(
            AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SoundSynth.sampleRate.toInt())
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build(),
        )
        .setBufferSizeInBytes(pcm.size * Short.SIZE_BYTES)
        .setTransferMode(AudioTrack.MODE_STATIC)
        .build()
    track.write(pcm, 0, pcm.size)
    return track
}

/** How long [samples] at [SoundSynth.sampleRate] play. */
internal fun soundLength(samples: FloatArray): Duration =
    (samples.size * MILLIS_PER_SECOND / SoundSynth.sampleRate).toLong().milliseconds

/**
 * The signals follow "Ignore Silent Mode" (SPEC D20): on, they use `USAGE_ALARM`, which the ringer mode does not
 * mute (iOS: the `playback` category); off, `USAGE_NOTIFICATION_EVENT`, which silent mode and Do Not Disturb mute
 * (iOS: `ambient`, which follows the switch).
 */
internal fun signalAttributes(ignoreSilentMode: Boolean, contentType: Int = AudioAttributes.CONTENT_TYPE_SONIFICATION): AudioAttributes =
    AudioAttributes.Builder()
        .setUsage(if (ignoreSilentMode) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION_EVENT)
        .setContentType(contentType)
        .build()

private const val MILLIS_PER_SECOND = 1000.0
