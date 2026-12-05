package io.github.personan1.trainingloop.workout

import java.time.Instant

/**
 * Wall-clock time for the running workout. Unlike SetLoop's monotonic clock, TrainingLoop keeps its rest and set
 * timer as end times in the stored workout (iOS `Date`, TECH T6), so a restored workout and a frozen app read
 * them against the same wall clock. Tests pass a fake that follows the coroutine test scheduler.
 */
fun interface WorkoutClock {
    fun now(): Instant
}

/** The device's clock. */
object SystemWorkoutClock : WorkoutClock {
    override fun now(): Instant = Instant.now()
}
