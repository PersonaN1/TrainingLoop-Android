package io.github.personan1.trainingloop.workout

import io.github.personan1.trainingloop.core.ActiveWorkout
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.WorkoutActivityAttributes
import io.github.personan1.trainingloop.core.WorkoutRecords
import io.github.personan1.trainingloop.data.ExerciseEntity
import java.time.Instant
import java.util.UUID

/**
 * Everything the workout screens, the running-workout bar and the notification show, published by
 * [WorkoutController.state] after every change (iOS: the `@Observable` properties of `WorkoutController`).
 *
 * Nothing here ticks: the rest and the set timer are end times ([ActiveWorkout.Rest.endsAt],
 * [ActiveWorkout.SetTimer.endsAt]), so the UI counts down from them with its own frame clock
 * (`rest.left(now)`, `setTimer.left(now)`), and the notification hands them to a chronometer.
 */
data class WorkoutUiState(
    /** The workout in progress; null when none runs. */
    val workout: ActiveWorkout? = null,
    /** The workout screen is open; when false a running workout shows as a bar above the tabs. */
    val isPresented: Boolean = false,
    /** The summary screen is showing, with this end time (SPEC D11, D19); null otherwise. */
    val finishingAt: Instant? = null,
    /** "Is the workout still going?" is showing (D19). */
    val asksIfForgotten: Boolean = false,
    /** Records against the history loaded so far (D10): 🏆 at [WorkoutRecords.setIDs], the summary list. */
    val records: WorkoutRecords = WorkoutRecords(),
    /** The exercises of the workout as stored: names, measure, weight, sides (D2, D23). */
    val exercises: Map<UUID, ExerciseEntity> = emptyMap(),
    /** The lock-screen content (iOS Live Activity, TECH T8); null when no workout runs. */
    val activity: WorkoutActivity? = null,
    /**
     * The end of the countdown that still has signals to play: a running (not paused) rest, or a set timer
     * not stopped. The service holds a partial wake lock until then plus a margin for the last signal, and
     * releases it when this is null. It may lie in the past (a set on time counting on past zero): nothing
     * more is scheduled then.
     */
    val signalsUntil: Instant? = null,
) {
    val isRunning: Boolean get() = workout != null

    val rest: ActiveWorkout.Rest? get() = workout?.rest

    val setTimer: ActiveWorkout.SetTimer? get() = workout?.setTimer

    /** The measure of the exercise with [exerciseID]; reps when it is unknown (iOS `measure(ofSet:)`). */
    fun measure(exerciseID: UUID): Measure = exercises[exerciseID]?.measure ?: Measure.Reps

    /** The measure of the set with [setID]; reps when the set or its exercise is unknown. */
    fun measureOfSet(setID: UUID): Measure {
        val workout = workout ?: return Measure.Reps
        val position = workout.position(setID) ?: return Measure.Reps
        return measure(workout.exercise(position).exerciseID)
    }
}

/** The notification content: the workout's fixed part and the changing state (core [WorkoutActivityAttributes]). */
data class WorkoutActivity(
    val attributes: WorkoutActivityAttributes,
    val content: WorkoutActivityAttributes.ContentState,
)

/** Which countdown a [WorkoutSignal.Countdown] belongs to. */
enum class TimerKind { Rest, SetTimer }

/**
 * Sounds, voice and vibration to play now (iOS `WorkoutAudio` calls). Delivered to [WorkoutEffects.onSignal]
 * at the moment they are due; the controller already dropped the ones that came too late.
 */
sealed interface WorkoutSignal {
    /** "3-2-1": spoken when the voice is on, otherwise a tick (iOS `audio.countdown`). */
    data class Countdown(val secondsLeft: Int, val kind: TimerKind) : WorkoutSignal

    /** The rest ran out on time: the end signal, "Rest is over", vibration (iOS `audio.restEnded`). */
    data object RestEnded : WorkoutSignal

    /** The set timer reached zero on time (D27): the end signal, "Time is up" (iOS `audio.setTimeUp`). */
    data object SetTimeUp : WorkoutSignal

    /**
     * A countdown was skipped, paused, cancelled or stopped, or ended too late to signal: cut off what still
     * plays for it and release the audio (iOS `audio.end`).
     */
    data object Stopped : WorkoutSignal

    /** The workout was saved: the final run (iOS `audio.finished`). Comes before [WorkoutEffects.onWorkoutEnded]. */
    data object Finished : WorkoutSignal
}

/** The notification's buttons (iOS `WorkoutCommand`, the Live Activity intents), for [WorkoutController.perform]. */
enum class WorkoutCommand {
    /** "Done": ticks the next set with its shown values and starts the rest (D5). */
    CompleteSet,

    /** "+10": ten seconds more rest. */
    AddRest,

    /** "Skip rest". */
    SkipRest,

    /** ▶ on the next set when it has a set timer (D27). */
    StartSetTimer,

    /** "Stop" on the running set timer. */
    StopSetTimer,
}
