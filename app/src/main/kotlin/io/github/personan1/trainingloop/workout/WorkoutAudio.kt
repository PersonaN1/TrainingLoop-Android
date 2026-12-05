package io.github.personan1.trainingloop.workout

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.getSystemService
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.SoundCue
import io.github.personan1.trainingloop.core.SoundSet
import io.github.personan1.trainingloop.core.SoundSynth
import io.github.personan1.trainingloop.data.AppSettingsValues
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What [WorkoutSignalEffects] plays (iOS `WorkoutAudio`'s interface); a fake in tests. */
interface SignalAudio {
    /** A rest or a set timer with signals started or resumed: get the sounds and the voice ready. */
    fun begin()

    /** The countdown was skipped, paused, cancelled or ended too late: cut off what plays and give focus back. */
    fun end()

    /** "3-2-1": spoken when the voice is on, otherwise a tick. */
    fun countdown(secondsLeft: Int)

    /** The end signal and "Rest is over". */
    fun restEnded()

    /** The set timer reached zero (D27): the end signal and "Time is up". */
    fun setTimeUp()

    /** The final run when the workout is saved. */
    fun finished()

    /** Runs [action] once nothing plays any more, so the last signal is not cut by the end of the service. */
    fun whenIdle(action: () -> Unit)

    /** The service is going: stop everything and free the tracks and the voice. */
    fun release()
}

/**
 * Signals and voice of the rest and the set timer (SPEC D5, D20, D27; TECH T6, T7), a port of iOS `WorkoutAudio`
 * on top of SetLoop-Android's AudioTrack playback.
 *
 * - Sounds come from core [SoundSynth] in the set chosen in Settings, rendered off the main thread on [begin]
 *   (iOS renders the buffers there too) and kept per set; nothing plays with the set "Off".
 * - The voice is [TextToSpeech] in the interface language: the "3", "2", "1" instead of the tick, then "Rest is
 *   over" or "Time is up" after the end signal. Off by default. Without a working engine (Android only: none
 *   installed or disabled) the 3-2-1 ticks; [begin] tries a new engine.
 * - Focus: taken with ducking for a signal and given back after a quiet second, so music is ducked around the
 *   3-2-1 and the end, not for the whole rest (iOS ducks only around signals as well). Between rests nothing is
 *   held and nothing plays, not even silence: the service's partial wake lock, not audio, keeps the process
 *   awake during a countdown (see [WorkoutUiState.signalsUntil]).
 * - Calls: no signal plays while the phone rings or a call is on, and one that plays is cut off when a call
 *   starts. The rest is not paused (SPEC D20, TECH T7). Without READ_PHONE_STATE: the audio mode is watched by
 *   [CallModeMonitor] on Android 12+, older versions rely on the refused focus.
 * - "Ignore Silent Mode" picks the stream, see [signalAttributes]. All settings are read on every signal, so a
 *   change in Settings applies at once, as on iOS.
 *
 * Main thread only. [scope] should be `Dispatchers.Main.immediate` so a signal starts when it is handed over.
 */
class WorkoutAudio(
    context: Context,
    private val settings: () -> AppSettingsValues,
    private val scope: CoroutineScope,
    private val renderDispatcher: CoroutineDispatcher = Dispatchers.Default,
    /** Makes the playable sound of a cue; called on [renderDispatcher]. A fake in tests. */
    private val makeSound: (SoundCue, SoundSet, ignoreSilentMode: Boolean) -> SignalSound = ::pcmSignalSound,
) : SignalAudio {
    private val context = context
    private val audioManager = requireNotNull(context.getSystemService<AudioManager>())
    private val callMonitor: CallModeMonitor? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        CallModeMonitor(context, audioManager, ::end).also { it.start() }
    } else {
        null
    }

    private val sounds = mutableMapOf<SoundKey, Deferred<Map<SoundCue, SignalSound>>>()
    private val createdLock = Any()
    private val created = mutableListOf<SignalSound>()
    private val played = mutableSetOf<SignalSound>()

    /** Created on the first need of the voice and kept: it takes a moment to be ready. */
    internal var speech: TextToSpeech? = null
        private set
    private var speechReady = false

    /**
     * The last engine could not start (none installed, disabled, failed to bind): the 3-2-1 ticks instead and the
     * words are dropped until an engine started again by [begin] comes up.
     */
    private var speechFailed = false
    private var pendingSpeech: Pair<String, Duration>? = null

    private var focus: AudioFocusRequest? = null
    private var releaseJob: Job? = null

    /** Signals handed over and not yet started: their sounds are still rendering. */
    private var pending = 0

    /** Bumped by [end]: a signal still rendering then never starts. */
    private var generation = 0

    @Volatile private var released = false
    private val idleActions = mutableListOf<() -> Unit>()

    /** Audio focus is held for a signal, for tests. */
    internal val hasFocus: Boolean get() = focus != null

    override fun begin() {
        val values = settings()
        values.soundSet?.let { sounds(it, values.ignoreSilentMode) }
        if (values.voicePrompts) speechEngine()
    }

    override fun end() {
        generation++
        pendingSpeech = null
        speech?.stop()
        played.forEach { it.stop() }
        played.clear()
        releaseNow()
    }

    override fun countdown(secondsLeft: Int) {
        if (settings().voicePrompts && !speechFailed) speak(secondsLeft.toString()) else play(SoundCue.Countdown)
    }

    override fun restEnded() = endSignal(R.string.workout_audio_rest_over)

    override fun setTimeUp() = endSignal(R.string.workout_audio_time_up)

    override fun finished() {
        if (settings().soundSet == null) return
        play(SoundCue.Finish)
    }

    override fun whenIdle(action: () -> Unit) {
        idleActions += action
        settleIfIdle()
    }

    override fun release() {
        if (released) return
        end()
        released = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) callMonitor?.stop()
        speech?.shutdown()
        speech = null
        synchronized(createdLock) {
            created.forEach { it.release() }
            created.clear()
        }
        idleActions.clear()
    }

    /** The end signal, then the words once it has played (iOS `preUtteranceDelay`). */
    private fun endSignal(text: Int) {
        val words = context.getString(text)
        play(SoundCue.RestEnd) { length -> speak(words, length) }
    }

    /** Plays [cue] in the chosen set; [afterStarted] gets its length, or zero when no set is chosen. */
    private fun play(cue: SoundCue, afterStarted: (Duration) -> Unit = {}) {
        if (released || inCall()) return
        val values = settings()
        val set = values.soundSet ?: return afterStarted(Duration.ZERO)
        val started = generation
        pending++
        scope.launch {
            try {
                val sound = sounds(set, values.ignoreSilentMode).await().getValue(cue)
                if (started != generation || released || inCall()) return@launch
                if (!acquireFocus(values.ignoreSilentMode)) return@launch
                if (!sound.play()) {
                    // A track the system could not set up: no sound, but the words still come.
                    scheduleRelease(Duration.ZERO)
                    afterStarted(Duration.ZERO)
                    return@launch
                }
                played += sound
                scheduleRelease(sound.length + QUIET_BEFORE_RELEASE)
                afterStarted(sound.length)
            } finally {
                pending--
                settleIfIdle()
            }
        }
    }

    private fun speak(text: String, delay: Duration = Duration.ZERO) {
        val values = settings()
        if (released || !values.voicePrompts || text.isEmpty() || inCall()) return
        val engine = speechEngine()
        if (!speechReady) {
            // While a failed engine is tried again the words would come late, if at all.
            if (!speechFailed) pendingSpeech = text to delay
            return
        }
        if (!acquireFocus(values.ignoreSilentMode)) return
        engine.setAudioAttributes(signalAttributes(values.ignoreSilentMode, AudioAttributes.CONTENT_TYPE_SPEECH))
        // The silence stands in for the signal still playing; the speech must not cut it.
        if (delay > Duration.ZERO) {
            engine.playSilentUtterance(delay.inWholeMilliseconds, TextToSpeech.QUEUE_FLUSH, SILENCE_ID)
        }
        engine.speak(text, if (delay > Duration.ZERO) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH, null, SPEECH_ID)
        // Backs up the done callback: if it never comes, focus is still given back.
        scheduleRelease(delay + SPEECH_FALLBACK)
    }

    private fun speechEngine(): TextToSpeech = speech ?: TextToSpeech(context, ::onSpeechInit).also { speech = it }

    /** Called by [TextToSpeech] once the engine is up (internal for tests). */
    internal fun onSpeechInit(status: Int) {
        val engine = speech ?: return
        if (status != TextToSpeech.SUCCESS) {
            // No voice on this device for now: tick instead, and try a new engine at the next countdown's begin().
            speechFailed = true
            pendingSpeech = null
            engine.shutdown()
            speech = null
            return
        }
        speechFailed = false
        // The interface language, as on iOS (`Bundle.main.preferredLocalizations`).
        engine.language = context.resources.configuration.locales[0]
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) = Unit

            override fun onDone(utteranceId: String) {
                if (utteranceId == SPEECH_ID) scope.launch { if (!released) scheduleRelease(QUIET_BEFORE_RELEASE) }
            }

            @Deprecated("Replaced by onError(String, Int)")
            override fun onError(utteranceId: String) {
                if (utteranceId == SPEECH_ID) scope.launch { if (!released) scheduleRelease(QUIET_BEFORE_RELEASE) }
            }
        })
        speechReady = true
        val waiting = pendingSpeech
        pendingSpeech = null
        waiting?.let { (text, delay) -> speak(text, delay) }
    }

    private fun inCall(): Boolean = isCallMode(audioManager.mode)

    private fun acquireFocus(ignoreSilentMode: Boolean): Boolean {
        releaseJob?.cancel()
        if (focus != null) return true
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(signalAttributes(ignoreSilentMode))
            .setOnAudioFocusChangeListener(::onFocusChange)
            .build()
        if (audioManager.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        focus = request
        return true
    }

    private fun scheduleRelease(after: Duration) {
        releaseJob?.cancel()
        releaseJob = scope.launch {
            delay(after)
            releaseNow()
        }
    }

    private fun releaseNow() {
        releaseJob?.cancel()
        releaseJob = null
        focus?.let(audioManager::abandonAudioFocusRequest)
        focus = null
        settleIfIdle()
    }

    private fun settleIfIdle() {
        if (pending > 0 || releaseJob?.isActive == true) return
        val actions = idleActions.toList()
        idleActions.clear()
        actions.forEach { it() }
    }

    private fun onFocusChange(change: Int) {
        when (change) {
            // A call takes the audio: no signals during it (SPEC D20).
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (inCall()) scope.launch { end() }
            AudioManager.AUDIOFOCUS_LOSS -> focus = null
        }
    }

    private fun sounds(set: SoundSet, ignoreSilentMode: Boolean): Deferred<Map<SoundCue, SignalSound>> =
        sounds.getOrPut(SoundKey(set, ignoreSilentMode)) {
            scope.async(renderDispatcher) { render(set, ignoreSilentMode) }
        }

    private fun render(set: SoundSet, ignoreSilentMode: Boolean): Map<SoundCue, SignalSound> =
        SoundCue.entries.associateWith { cue ->
            val sound = makeSound(cue, set, ignoreSilentMode)
            synchronized(createdLock) {
                if (released) sound.release() else created += sound
            }
            sound
        }

    private data class SoundKey(val set: SoundSet, val ignoreSilentMode: Boolean)

    private companion object {
        /** The 3-2-1 and the end come close together, so the music returns only after a quiet second. */
        val QUIET_BEFORE_RELEASE = 1.seconds
        val SPEECH_FALLBACK = 5.seconds
        const val SILENCE_ID = "silence"
        const val SPEECH_ID = "speech"
    }
}

/** One rendered signal, ready to play again and again. */
interface SignalSound {
    val length: Duration

    /** Starts from the beginning; false when the system could not set the sound up. */
    fun play(): Boolean

    fun stop()

    fun release()
}

/** A static track per cue: a tick must not cut the tail of the end signal (iOS: two player nodes). */
internal fun pcmSignalSound(cue: SoundCue, set: SoundSet, ignoreSilentMode: Boolean): SignalSound {
    val samples = SoundSynth.samples(cue, set)
    return PcmSignalSound(staticPcmTrack(samples, signalAttributes(ignoreSilentMode)), soundLength(samples))
}

private class PcmSignalSound(private val track: AudioTrack, override val length: Duration) : SignalSound {
    override fun play(): Boolean {
        if (track.state != AudioTrack.STATE_INITIALIZED) return false
        return try {
            track.stop()
            track.reloadStaticData()
            track.play()
            true
        } catch (_: IllegalStateException) {
            false
        }
    }

    override fun stop() {
        if (track.state == AudioTrack.STATE_INITIALIZED) track.stop()
    }

    override fun release() = track.release()
}
