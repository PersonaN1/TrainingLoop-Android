package io.github.personan1.trainingloop.workout

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The wake-lock rule: held only while a countdown has signals to play, plus a margin. */
class WorkoutWakeLockTest {
    private class FakeLock : WorkoutWakeLock.Lock {
        override var isHeld = false
        val timeouts = mutableListOf<Long>()

        override fun acquire(timeoutMillis: Long) {
            isHeld = true
            timeouts += timeoutMillis
        }

        override fun release() {
            isHeld = false
        }
    }

    private var now: Instant = BASE
    private val lock = FakeLock()
    private val wakeLock = WorkoutWakeLock(lock) { now }

    @Test
    fun heldUntilTheEndOfTheCountdownPlusTheMargin() {
        wakeLock.follow(BASE.plusSeconds(90))
        assertTrue(lock.isHeld)
        assertEquals(listOf(95_000L), lock.timeouts)
        // +10: the timeout follows.
        now = BASE.plusSeconds(30)
        wakeLock.follow(BASE.plusSeconds(100))
        assertEquals(75_000L, lock.timeouts.last())
    }

    @Test
    fun releasedWhenNothingIsCountingDown() {
        wakeLock.follow(BASE.plusSeconds(90))
        wakeLock.follow(null)
        assertFalse(lock.isHeld)
    }

    @Test
    fun aCountdownLongPastHoldsNothing() {
        // A set on time counting on past zero: nothing more to signal.
        now = BASE.plusSeconds(60)
        wakeLock.follow(BASE.plusSeconds(30))
        assertFalse(lock.isHeld)
        assertTrue(lock.timeouts.isEmpty())
        // Within the margin it is still held for the rest of it.
        wakeLock.follow(BASE.plusSeconds(58))
        assertEquals(listOf(3_000L), lock.timeouts)
    }

    @Test
    fun aSoundKeepsItAwakeForItsTailWithoutShorteningALongerHold() {
        wakeLock.follow(BASE.plusSeconds(90))
        wakeLock.holdFor(WorkoutService.SIGNAL_TAIL)
        assertEquals(listOf(95_000L), lock.timeouts)

        wakeLock.follow(null)
        wakeLock.holdFor(WorkoutService.SIGNAL_TAIL)
        assertTrue(lock.isHeld)
        assertEquals(5_000L, lock.timeouts.last())
    }

    @Test
    fun theEndOfTheWorkoutLeavesOnlyTheTail() {
        wakeLock.follow(BASE.plusSeconds(90))
        wakeLock.shortenTo(WorkoutService.SIGNAL_TAIL)
        assertEquals(5_000L, lock.timeouts.last())
        // Already shorter: unchanged; not held: stays released.
        wakeLock.shortenTo(WorkoutService.SIGNAL_TAIL)
        assertEquals(2, lock.timeouts.size)
        wakeLock.release()
        wakeLock.shortenTo(WorkoutService.SIGNAL_TAIL)
        assertFalse(lock.isHeld)
    }
}
