package io.github.personan1.trainingloop.core

import java.time.Instant
import kotlinx.serialization.Serializable

/**
 * Live Activity / Dynamic Island data (TECH T8, DESIGN V11): the rest card or the set card.
 * Texts come localized from the app; the countdown runs in the system.
 *
 * On iOS this is an ActivityKit `ActivityAttributes`; here it is the platform-neutral model the
 * Android ongoing notification is built from.
 */
@Serializable
data class WorkoutActivityAttributes(
    val workoutName: String,
    @Serializable(with = AppleDateSerializer::class) val startedAt: Instant,
) {
    /** What changes while the workout runs. */
    @Serializable
    data class ContentState(
        /** The rest in progress; null shows the set card. */
        val rest: Rest?,
        /** The set timer in progress; optional, so an activity of an earlier build still reads. */
        val work: Work? = null,
        /** The next set's exercise; null when every set is ticked. */
        val exerciseName: String?,
        val setNumber: Int,
        val setCount: Int,
        /** "62.5 kg × 8", "× 12", "45 s"; empty when nothing is planned. */
        val plan: String,
        /** "Superset · next Pull-ups". */
        val supersetNext: String?,
        /** The next set has values to tick with "Done" (D7). */
        val canComplete: Boolean,
        /** The next set has a set timer: "Start" instead of "Done". */
        val canStartTimer: Boolean? = false,
    ) {
        @Serializable
        data class Rest(
            @Serializable(with = AppleDateSerializer::class) val start: Instant,
            @Serializable(with = AppleDateSerializer::class) val end: Instant,
            /** Time left while paused, in seconds; then [start] and [end] aren't counted down. */
            val pausedLeft: Double?,
        )

        /** The set timer (SPEC D27): counts down to [end]; a set on time counts on past it. */
        @Serializable
        data class Work(
            @Serializable(with = AppleDateSerializer::class) val start: Instant,
            @Serializable(with = AppleDateSerializer::class) val end: Instant,
            /** A set on time: past zero it counts up until "Stop". */
            val countsOn: Boolean,
            /** Reps in a set time at zero or stopped: the reps are typed in the app. */
            val isStopped: Boolean,
        )

        val isResting: Boolean get() = rest != null
    }
}
