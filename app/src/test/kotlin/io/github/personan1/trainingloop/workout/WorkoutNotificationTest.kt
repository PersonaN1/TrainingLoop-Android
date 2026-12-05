package io.github.personan1.trainingloop.workout

import android.app.Notification
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import io.github.personan1.trainingloop.MainActivity
import io.github.personan1.trainingloop.core.WorkoutActivityAttributes
import io.github.personan1.trainingloop.core.WorkoutActivityAttributes.ContentState
import io.github.personan1.trainingloop.data.TEST_SDK
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class WorkoutNotificationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val notification = WorkoutNotification(context)
    private val attributes = WorkoutActivityAttributes(workoutName = "Legs", startedAt = BASE)

    private fun set(
        plan: String = "60 kg × 5",
        rest: ContentState.Rest? = null,
        work: ContentState.Work? = null,
        supersetNext: String? = null,
        canComplete: Boolean = true,
        canStartTimer: Boolean = false,
        exerciseName: String? = "Squat",
    ) = WorkoutActivity(
        attributes,
        ContentState(
            rest = rest,
            work = work,
            exerciseName = exerciseName,
            setNumber = 2,
            setCount = 3,
            plan = plan,
            supersetNext = supersetNext,
            canComplete = canComplete,
            canStartTimer = canStartTimer,
        ),
    )

    private val Notification.title get() = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
    private val Notification.text get() = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
    private val Notification.bigText get() = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
    private val Notification.usesChronometer get() = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
    private val Notification.countsDown get() = extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)
    private val Notification.showsWhen get() = extras.getBoolean(Notification.EXTRA_SHOW_WHEN)
    private val Notification.buttons get() = actions.orEmpty().map { it.title.toString() }

    private fun Notification.actionIntent(index: Int): Intent = shadowOf(actions[index].actionIntent).savedIntent

    @Test
    fun theChannelIsQuiet() {
        notification.createChannel()
        val channel = context.getSystemService(android.app.NotificationManager::class.java)
            .getNotificationChannel(WorkoutNotification.CHANNEL_ID)
        assertEquals("Workout", channel.name)
        assertEquals(android.app.NotificationManager.IMPORTANCE_LOW, channel.importance)
    }

    @Test
    fun theSetCardShowsTheNextSetAndDone() {
        val built = notification.build(set(), showOnLockScreen = true)
        assertEquals("Squat · set 2 of 3", built.title)
        assertEquals("60 kg × 5", built.text)
        assertEquals("Legs", built.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString())
        assertEquals(listOf("Done"), built.buttons)
        assertEquals(WorkoutService.ACTION_COMPLETE_SET, built.actionIntent(0).action)
        assertEquals(WorkoutService::class.java.name, built.actionIntent(0).component?.className)
        assertEquals(WorkoutNotification.SET_COLOR, built.color)
        assertTrue(built.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals(Notification.VISIBILITY_PUBLIC, built.visibility)
        // The workout's time, as the header of the iOS card.
        assertTrue(built.usesChronometer)
        assertFalse(built.countsDown)
        assertEquals(BASE.toEpochMilli(), built.`when`)
    }

    @Test
    fun aSupersetShowsTheNextExercise() {
        val built = notification.build(set(supersetNext = "Superset · next Pull-ups"), showOnLockScreen = true)
        assertEquals("60 kg × 5", built.text)
        assertEquals("60 kg × 5\nSuperset · next Pull-ups", built.bigText)
    }

    @Test
    fun aSetWithoutValuesHasNoDone() {
        val built = notification.build(set(plan = "", canComplete = false), showOnLockScreen = true)
        assertNull(built.text)
        assertTrue(built.buttons.isEmpty())
    }

    @Test
    fun theRestCountsDownToItsEndWithPlusTenAndSkip() {
        val rest = ContentState.Rest(start = BASE, end = BASE.plusSeconds(90), pausedLeft = null)
        val built = notification.build(set(rest = rest), showOnLockScreen = true)
        assertEquals("Rest", built.title)
        assertEquals("Next: Squat, set 2 · 60 kg × 5", built.text)
        assertEquals(WorkoutNotification.REST_COLOR, built.color)
        assertTrue(built.usesChronometer)
        assertTrue(built.countsDown)
        assertEquals(BASE.plusSeconds(90).toEpochMilli(), built.`when`)
        assertEquals(listOf("+10", "Skip"), built.buttons)
        assertEquals(WorkoutService.ACTION_ADD_REST, built.actionIntent(0).action)
        assertEquals(WorkoutService.ACTION_SKIP_REST, built.actionIntent(1).action)
    }

    @Test
    fun aPausedRestShowsItsTimeLeftWithoutAChronometer() {
        val rest = ContentState.Rest(start = BASE, end = BASE.plusSeconds(90), pausedLeft = 64.2)
        val built = notification.build(set(rest = rest), showOnLockScreen = true)
        assertEquals("Rest · Paused · 1:05", built.title)
        assertFalse(built.showsWhen)
        assertFalse(built.usesChronometer)
        assertEquals(listOf("+10", "Skip"), built.buttons)
    }

    @Test
    fun aRestAfterTheLastSet() {
        val rest = ContentState.Rest(start = BASE, end = BASE.plusSeconds(90), pausedLeft = null)
        val built = notification.build(set(rest = rest, exerciseName = null, plan = "", canComplete = false), showOnLockScreen = true)
        assertEquals("All sets are done", built.text)
    }

    @Test
    fun aSetWithASetTimerStartsIt() {
        val built = notification.build(set(plan = "16 kg · 30 s", canStartTimer = true), showOnLockScreen = true)
        assertEquals(listOf("Start"), built.buttons)
        assertEquals(WorkoutService.ACTION_START_SET_TIMER, built.actionIntent(0).action)
    }

    @Test
    fun theRunningSetTimerCountsDownWithStop() {
        val work = ContentState.Work(start = BASE, end = BASE.plusSeconds(30), countsOn = true, isStopped = false)
        val built = notification.build(set(plan = "16 kg · 30 s", work = work, canStartTimer = true), showOnLockScreen = true, now = BASE)
        assertEquals("Squat · set 2 of 3", built.title)
        assertEquals("16 kg · 30 s", built.text)
        assertEquals(WorkoutNotification.SET_COLOR, built.color)
        assertTrue(built.countsDown)
        assertEquals(BASE.plusSeconds(30).toEpochMilli(), built.`when`)
        assertEquals(listOf("Stop"), built.buttons)
        assertEquals(WorkoutService.ACTION_STOP_SET_TIMER, built.actionIntent(0).action)
    }

    @Test
    fun aSetOnTimeCountsUpPastZeroWithoutASign() {
        val work = ContentState.Work(start = BASE, end = BASE.plusSeconds(30), countsOn = true, isStopped = false)
        val built = notification.build(set(plan = "30 s", work = work, canStartTimer = true), showOnLockScreen = true, now = BASE.plusSeconds(35))
        assertTrue(built.usesChronometer)
        assertFalse(built.countsDown)
        assertEquals(BASE.plusSeconds(30).toEpochMilli(), built.`when`)
        assertEquals(listOf("Stop"), built.buttons)
    }

    @Test
    fun aSetOnTimeWithoutATimeCountsUpFromTheStart() {
        val work = ContentState.Work(start = BASE, end = BASE, countsOn = true, isStopped = false)
        val built = notification.build(set(plan = "", work = work, canStartTimer = true), showOnLockScreen = true, now = BASE)
        assertFalse(built.countsDown)
        assertEquals(BASE.toEpochMilli(), built.`when`)
    }

    @Test
    fun repsInASetTimeStillCountDownToZero() {
        // countsOn false: the controller stops the timer at zero, so it never counts on.
        val work = ContentState.Work(start = BASE, end = BASE.plusSeconds(30), countsOn = false, isStopped = false)
        assertTrue(notification.build(set(work = work), showOnLockScreen = true, now = BASE.plusSeconds(10)).countsDown)
    }

    @Test
    fun aStoppedSetTimerAsksForTheRepsInTheApp() {
        val work = ContentState.Work(start = BASE, end = BASE.plusSeconds(30), countsOn = false, isStopped = true)
        val built = notification.build(set(work = work, canStartTimer = true), showOnLockScreen = true)
        assertEquals("Enter the reps in TrainingLoop", built.text)
        assertFalse(built.showsWhen)
        assertTrue(built.buttons.isEmpty())
    }

    @Test
    fun allSetsDone() {
        val built = notification.build(set(exerciseName = null, plan = "", canComplete = false), showOnLockScreen = true)
        assertEquals("All sets are done", built.title)
        assertEquals("Open TrainingLoop to finish", built.text)
        assertTrue(built.buttons.isEmpty())
    }

    @Test
    fun hiddenOnTheLockScreenWhenTheSettingIsOff() {
        assertEquals(Notification.VISIBILITY_SECRET, notification.build(set(), showOnLockScreen = false).visibility)
    }

    @Test
    fun aTapOpensTheWorkout() {
        val intent = shadowOf(notification.build(set(), showOnLockScreen = true).contentIntent).savedIntent
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertTrue(intent.getBooleanExtra(WorkoutNotification.EXTRA_OPEN_WORKOUT, false))
    }

    @Test
    fun everyButtonMapsToItsCommand() {
        for (button in WorkoutNotification.Button.entries) {
            assertEquals(button, WorkoutNotification.Button.forAction(button.intentAction))
        }
        assertNull(WorkoutNotification.Button.forAction(WorkoutService.ACTION_SHOW))
        assertNull(WorkoutNotification.Button.forAction(null))
    }

    @Test
    fun pausedTimeIsRoundedUp() {
        assertEquals("1:05", WorkoutNotification.clockText(64.2))
        assertEquals("0:00", WorkoutNotification.clockText(0.0))
        assertEquals("10:00", WorkoutNotification.clockText(600.0))
    }

    @Test
    @Config(qualifiers = "ru")
    fun russian() {
        val rest = ContentState.Rest(start = BASE, end = BASE.plusSeconds(90), pausedLeft = 30.0)
        val resting = notification.build(set(rest = rest), showOnLockScreen = true)
        assertEquals("Отдых · пауза · 0:30", resting.title)
        assertEquals("Далее: Squat, подход 2 · 60 kg × 5", resting.text)
        assertEquals(listOf("+10", "Пропустить"), resting.buttons)
        val setCard = notification.build(set(), showOnLockScreen = true)
        assertEquals("Squat · подход 2 из 3", setCard.title)
        assertEquals(listOf("Выполнено"), setCard.buttons)
    }
}
