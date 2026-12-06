package io.github.personan1.trainingloop.workout

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.data.AppSettingsValues
import io.github.personan1.trainingloop.data.TEST_SDK
import io.github.personan1.trainingloop.data.TrainingLoopDatabase
import io.github.personan1.trainingloop.data.closeAndDrain
import io.github.personan1.trainingloop.data.inMemoryDatabase
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager

/** The app as [WorkoutServiceHost], with the test's controller. */
class TestWorkoutHostApplication : Application(), WorkoutServiceHost {
    lateinit var fixture: Fixture
    val settings = MutableStateFlow(AppSettingsValues())
    val player = RecordingPlayer()
    var playerOverride: WorkoutSignalPlayer? = null
    var inForeground = false

    override val workoutController: WorkoutController get() = fixture.controller
    override val workoutSettings get() = settings
    override val workoutClock: WorkoutClock get() = fixture.clock
    override val isAppInForeground: Boolean get() = inForeground

    override fun createWorkoutSignalPlayer(context: Context): WorkoutSignalPlayer = playerOverride ?: player
}

class RecordingPlayer : WorkoutSignalPlayer {
    val played = mutableListOf<WorkoutSignal>()
    val states = mutableListOf<WorkoutUiState>()
    var idleActions = mutableListOf<() -> Unit>()
    var holdIdle = false
    var released = 0

    override fun onStateChanged(state: WorkoutUiState) {
        states += state
    }

    override fun play(signal: WorkoutSignal) {
        played += signal
    }

    override fun whenIdle(action: () -> Unit) {
        if (holdIdle) idleActions += action else action()
    }

    override fun release() {
        released++
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK], application = TestWorkoutHostApplication::class)
class WorkoutServiceTest {
    private lateinit var db: TrainingLoopDatabase
    private val app: TestWorkoutHostApplication = ApplicationProvider.getApplicationContext()
    private val notifications get() = shadowOf(app.getSystemService(NotificationManager::class.java))

    @BeforeTest
    fun setUp() {
        db = inMemoryDatabase()
    }

    @AfterTest
    fun tearDown() = db.closeAndDrain()

    private suspend fun TestScope.fixture(settings: AppSettingsValues = AppSettingsValues()): Fixture {
        val f = Fixture(this, db, settings = MutableStateFlow(settings))
        // Process start: nothing stored; the service's own restore is then a no-op.
        f.controller.restore()
        app.fixture = f
        return f
    }

    /** Squat 3 × 60 kg × 5, rest 90 s, started, and the service it launched. */
    private suspend fun Fixture.startSquats(): ServiceController<WorkoutService> {
        val squat = exercise("Squat")
        assertTrue(controller.start(template(definition(single(squat.id, *Array(3) { PlannedSet(reps = 5, weightKg = 60.0) })))))
        assertEquals(1, launches)
        return startService()
    }

    private fun startService(action: String = WorkoutService.ACTION_SHOW): ServiceController<WorkoutService> =
        Robolectric.buildService(WorkoutService::class.java, Intent(app, WorkoutService::class.java).setAction(action))
            .create()
            .startCommand(0, 1)

    private fun ServiceController<WorkoutService>.command(action: String) {
        withIntent(Intent(app, WorkoutService::class.java).setAction(action)).startCommand(0, 2)
    }

    private fun shown(): Notification = assertNotNull(notifications.getNotification(WorkoutNotification.NOTIFICATION_ID))

    private val Notification.title get() = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
    private val Notification.buttons get() = actions.orEmpty().map { it.title.toString() }
    private val Notification.countsDown get() = extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)

    private val wakeLockHeld: Boolean get() = ShadowPowerManager.getLatestWakeLock()?.isHeld == true

    private fun TestScope.advanceSeconds(seconds: Long) {
        advanceTimeBy(seconds * 1000)
        runCurrent()
    }

    private fun idleMain() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun aStartedWorkoutGoesToTheForegroundWithItsNextSet() = runTest {
        val f = fixture()
        val service = f.startSquats()
        val shadow = shadowOf(service.get())
        assertEquals(WorkoutNotification.NOTIFICATION_ID, shadow.lastForegroundNotificationId)
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE, service.get().foregroundServiceType)
        assertEquals("Squat · set 1 of 3", shadow.lastForegroundNotification.title)
        assertEquals(listOf("Done"), shadow.lastForegroundNotification.buttons)
        // No countdown: the CPU may sleep for the rest of the set.
        assertFalse(wakeLockHeld)
    }

    @Test
    fun theRestHoldsTheWakeLockUntilItsEndAndTheLastSound() = runTest {
        val f = fixture()
        val service = f.startSquats()
        service.command(WorkoutService.ACTION_COMPLETE_SET)
        assertTrue(f.sets()[0].isDone)
        assertNotNull(f.state.rest)
        assertEquals("Rest", shown().title)
        assertEquals(listOf("+10", "Skip"), shown().buttons)
        assertTrue(wakeLockHeld)

        advanceSeconds(90)
        assertEquals(
            listOf(
                WorkoutSignal.Countdown(3, TimerKind.Rest),
                WorkoutSignal.Countdown(2, TimerKind.Rest),
                WorkoutSignal.Countdown(1, TimerKind.Rest),
                WorkoutSignal.RestEnded,
            ),
            app.player.played,
        )
        assertNull(f.state.rest)
        assertEquals("Squat · set 2 of 3", shown().title)
        // "Rest is over" still plays: held for its tail only.
        assertTrue(wakeLockHeld)
    }

    @Test
    fun skippingThePausingAndAddingToTheRestFromTheNotification() = runTest {
        val f = fixture()
        val service = f.startSquats()
        f.controller.toggle(f.sets()[0].id)
        assertEquals(f.at(90), f.state.rest?.endsAt)

        service.command(WorkoutService.ACTION_ADD_REST)
        assertEquals(f.at(100), f.state.rest?.endsAt)

        f.controller.toggleRestPause()
        assertFalse(wakeLockHeld)
        assertTrue(shown().title.orEmpty().startsWith("Rest · Paused"))
        f.controller.toggleRestPause()
        assertTrue(wakeLockHeld)

        service.command(WorkoutService.ACTION_SKIP_REST)
        assertNull(f.state.rest)
        assertEquals(WorkoutSignal.Stopped, app.player.played.last())
        assertFalse(wakeLockHeld)
        assertEquals("Squat · set 2 of 3", shown().title)
    }

    @Test
    fun theSetTimerFromTheNotification() = runTest {
        val f = fixture()
        val plank = f.exercise("Plank", measure = Measure.Time, weighted = false)
        f.controller.start(f.template(definition(single(plank.id, PlannedSet(seconds = 30), PlannedSet(seconds = 30)))))
        val service = startService()
        assertEquals(listOf("Start"), shown().buttons)

        service.command(WorkoutService.ACTION_START_SET_TIMER)
        assertNotNull(f.state.setTimer)
        assertEquals(listOf("Stop"), shown().buttons)
        assertTrue(wakeLockHeld)

        advanceSeconds(10)
        service.command(WorkoutService.ACTION_STOP_SET_TIMER)
        assertEquals(10, f.sets()[0].value.seconds)
        assertTrue(f.sets()[0].isDone)
        // The rest after it.
        assertEquals("Rest", shown().title)
    }

    @Test
    fun aSetOnTimePastZeroLetsTheWakeLockGo() = runTest {
        val f = fixture()
        val plank = f.exercise("Plank", measure = Measure.Time, weighted = false)
        f.controller.start(f.template(definition(single(plank.id, PlannedSet(seconds = 30)))))
        startService()
        f.controller.startSetTimer(f.sets()[0].id)
        advanceSeconds(30)
        assertEquals(WorkoutSignal.SetTimeUp, app.player.played.last())
        // It counts on until "Stop"; the zero sound keeps the CPU awake for its tail only.
        assertTrue(wakeLockHeld)
        assertNotNull(f.state.setTimer)
        assertEquals(listOf("Stop"), shown().buttons)
    }

    @Test
    fun aSetOnTimeCountsUpInTheNotificationFromZero() = runTest {
        val f = fixture()
        val plank = f.exercise("Plank", measure = Measure.Time, weighted = false)
        f.controller.start(f.template(definition(single(plank.id, PlannedSet(seconds = 30)))))
        startService()
        f.controller.startSetTimer(f.sets()[0].id)
        assertTrue(shown().countsDown)
        assertEquals(f.at(30).toEpochMilli(), shown().`when`)

        advanceSeconds(30)
        // At zero the same state is shown counting up from the timer's end, not as "-0:05".
        assertFalse(shown().countsDown)
        assertEquals(f.at(30).toEpochMilli(), shown().`when`)
        assertEquals(listOf("Stop"), shown().buttons)
    }

    @Test
    fun aSetOnTimeWithoutATimeCountsUpFromItsStart() = runTest {
        val f = fixture()
        val plank = f.exercise("Plank", measure = Measure.Time, weighted = false)
        f.controller.start(f.template(definition(single(plank.id, PlannedSet()))))
        startService()
        advanceSeconds(4)
        f.controller.startSetTimer(f.sets()[0].id)
        assertEquals(0, f.state.setTimer?.targetSeconds)
        assertFalse(shown().countsDown)
        assertEquals(f.at(4).toEpochMilli(), shown().`when`)
    }

    @Test
    fun eachCountdownReachesThePlayerSoItGetsTheAudioReady() = runTest {
        val f = fixture()
        val service = f.startSquats()
        assertNull(app.player.states.last().signalsUntil)
        service.command(WorkoutService.ACTION_COMPLETE_SET)
        assertEquals(f.at(90), app.player.states.last().signalsUntil)
        service.command(WorkoutService.ACTION_ADD_REST)
        assertEquals(f.at(100), app.player.states.last().signalsUntil)
    }

    @Test
    fun theRealPlayerBeginsTheAudioWhenARestStarts() = runTest {
        val f = fixture()
        val begins = mutableListOf<String>()
        val audio = object : SignalAudio {
            override fun begin() {
                begins += "begin"
            }

            override fun end() = Unit

            override fun countdown(secondsLeft: Int) = Unit

            override fun restEnded() = Unit

            override fun setTimeUp() = Unit

            override fun finished() = Unit

            override fun whenIdle(action: () -> Unit) = action()

            override fun release() = Unit
        }
        val forwarding = WorkoutSignalEffects(audio, haptics = object : SignalHaptics {
            override fun tick() = Unit

            override fun end() = Unit
        })
        app.playerOverride = forwarding
        val service = f.startSquats()
        assertEquals(emptyList(), begins)
        service.command(WorkoutService.ACTION_COMPLETE_SET)
        assertEquals(listOf("begin"), begins)
        app.playerOverride = null
    }

    @Test
    fun savingPlaysTheFinalSoundThenStopsTheService() = runTest {
        val f = fixture()
        val service = f.startSquats()
        f.controller.toggle(f.sets()[0].id)
        app.player.holdIdle = true
        assertTrue(f.controller.save("Legs", "", f.clock.now()))
        assertEquals(listOf(WorkoutSignal.Stopped, WorkoutSignal.Finished), app.player.played.takeLast(2))
        idleMain()
        val shadow = shadowOf(service.get())
        // Still in front while the final sound plays.
        assertFalse(shadow.isStoppedBySelf)
        app.player.idleActions.forEach { it() }
        assertTrue(shadow.isStoppedBySelf)
        assertTrue(shadow.isForegroundStopped)
        assertFalse(wakeLockHeld)

        service.destroy()
        assertEquals(1, app.player.released)
    }

    @Test
    fun discardingStopsTheServiceAndReleasesTheWakeLock() = runTest {
        val f = fixture()
        val service = f.startSquats()
        f.controller.toggle(f.sets()[0].id)
        assertTrue(wakeLockHeld)
        f.controller.discard()
        idleMain()
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
        assertFalse(wakeLockHeld)
    }

    @Test
    fun aNewWorkoutStartedWhileTheLastSoundPlaysKeepsTheService() = runTest {
        val f = fixture()
        val service = f.startSquats()
        f.controller.toggle(f.sets()[0].id)
        app.player.holdIdle = true
        f.controller.save("Legs", "", f.clock.now())
        idleMain()
        f.controller.startFree()
        service.command(WorkoutService.ACTION_SHOW)
        app.player.idleActions.forEach { it() }
        assertFalse(shadowOf(service.get()).isStoppedBySelf)
        assertEquals("All sets are done", shown().title)
    }

    @Test
    fun startedWithoutAWorkoutItStopsAtOnce() = runTest {
        fixture()
        val service = startService()
        val shadow = shadowOf(service.get())
        // startForegroundService still needs startForeground.
        assertEquals(WorkoutNotification.NOTIFICATION_ID, shadow.lastForegroundNotificationId)
        assertTrue(shadow.isStoppedBySelf)
    }

    @Test
    fun aButtonForAWorkoutThatIsGoneDoesNothing() = runTest {
        val f = fixture()
        val service = startService(WorkoutService.ACTION_COMPLETE_SET)
        assertNull(f.state.workout)
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
    }

    @Test
    fun theLockScreenSettingHidesTheNotification() = runTest {
        val f = fixture()
        f.startSquats()
        assertEquals(Notification.VISIBILITY_PUBLIC, shown().visibility)
        app.settings.value = AppSettingsValues(showOnLockScreen = false)
        assertEquals(Notification.VISIBILITY_SECRET, shown().visibility)
    }

    private fun restOver(): Notification? = notifications.getNotification(WorkoutNotification.REST_OVER_NOTIFICATION_ID)

    @Test
    fun withSoundsOffTheEndOfARestComesAsANotification() = runTest {
        val f = fixture()
        val service = f.startSquats()
        app.settings.value = AppSettingsValues(soundSet = null)
        service.command(WorkoutService.ACTION_COMPLETE_SET)
        assertNull(restOver())

        advanceSeconds(90)
        val posted = assertNotNull(restOver())
        assertEquals(WorkoutNotification.REST_OVER_CHANNEL_ID, posted.channelId)
        assertEquals("Rest is over", posted.title)
        assertEquals("Next: Squat, set 2 · 60\u00A0kg\u00A0×\u00A05", posted.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        // Vibration is on: the system's ringer mode decides, not a silent group.
        assertNull(posted.group)

        // The next rest takes it away.
        service.command(WorkoutService.ACTION_COMPLETE_SET)
        assertNull(restOver())
    }

    @Test
    fun withSilentModeFollowedTheEndOfARestComesAsANotificationUntilTheWorkoutEnds() = runTest {
        val f = fixture()
        val service = f.startSquats()
        app.settings.value = AppSettingsValues(ignoreSilentMode = false)
        service.command(WorkoutService.ACTION_COMPLETE_SET)
        advanceSeconds(90)
        assertNotNull(restOver())
        f.controller.discard()
        assertNull(restOver())
    }

    @Test
    fun noRestOverNotificationWhenTheAppSignalsItselfOrIsInFront() = runTest {
        val f = fixture()
        val service = f.startSquats()
        service.command(WorkoutService.ACTION_COMPLETE_SET)
        advanceSeconds(90)
        assertEquals(WorkoutSignal.RestEnded, app.player.played.last())
        assertNull(restOver())

        app.settings.value = AppSettingsValues(soundSet = null)
        app.inForeground = true
        service.command(WorkoutService.ACTION_COMPLETE_SET)
        advanceSeconds(90)
        assertEquals(WorkoutSignal.RestEnded, app.player.played.last())
        assertNull(restOver())
    }

    @Test
    fun aSkippedRestPostsNothing() = runTest {
        val f = fixture()
        val service = f.startSquats()
        app.settings.value = AppSettingsValues(soundSet = null)
        service.command(WorkoutService.ACTION_COMPLETE_SET)
        service.command(WorkoutService.ACTION_SKIP_REST)
        advanceSeconds(90)
        assertNull(restOver())
    }

    @Test
    fun anUnchangedStateIsNotPostedAgain() = runTest {
        val f = fixture()
        f.startSquats()
        f.controller.toggle(f.sets()[0].id)
        val posted = shown()
        // A comment keystroke changes nothing the notification shows.
        f.controller.setNote("Deep", f.workout.items[0].exercises[0].id)
        assertTrue(posted === shown())
    }
}
