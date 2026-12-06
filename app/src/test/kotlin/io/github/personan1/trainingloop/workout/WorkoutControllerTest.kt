package io.github.personan1.trainingloop.workout

import io.github.personan1.trainingloop.core.ActiveWorkout
import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.Limits
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.TemplateItem
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.data.AppSettingsValues
import io.github.personan1.trainingloop.data.SessionEntity
import io.github.personan1.trainingloop.data.TEST_SDK
import io.github.personan1.trainingloop.data.TrainingLoopDatabase
import io.github.personan1.trainingloop.data.closeAndDrain
import io.github.personan1.trainingloop.data.inMemoryDatabase
import io.github.personan1.trainingloop.data.insertFinishedWorkout
import io.github.personan1.trainingloop.data.orderedEntries
import java.time.ZoneOffset
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class WorkoutControllerTest {
    private lateinit var db: TrainingLoopDatabase

    @BeforeTest
    fun setUp() {
        db = inMemoryDatabase()
    }

    @AfterTest
    fun tearDown() = db.closeAndDrain()

    private fun TestScope.fixture(
        store: MemoryStore = MemoryStore(),
        settings: AppSettingsValues = AppSettingsValues(),
        offsetMillis: Long = 0,
    ) = Fixture(this, db, store, MutableStateFlow(settings), offsetMillis)

    /** Squat 3 × 60 kg × 5, rest 90 s, started. */
    private suspend fun Fixture.startSquats(sets: Int = 3, rest: Int = 90): ActiveWorkout {
        val squat = exercise("Squat")
        val template = template(definition(single(squat.id, *Array(sets) { PlannedSet(reps = 5, weightKg = 60.0) }, restSeconds = rest)))
        assertTrue(controller.start(template))
        return workout
    }

    private fun TestScope.advanceSeconds(seconds: Long) {
        advanceTimeBy(seconds * 1000)
        runCurrent()
    }

    // ---- Starting ----

    @Test
    fun startingATemplateCopiesItsPlanAndStoresTheWorkout() = runTest {
        val f = fixture()
        val workout = f.startSquats()
        assertEquals("Legs", workout.name)
        assertEquals(BASE, workout.startedAt)
        assertEquals(3, workout.setCount)
        assertEquals(PlannedSet(reps = 5, weightKg = 60.0), f.sets()[0].value)
        assertTrue(f.state.isPresented)
        // Stored after every action, so it survives the process being killed (D19).
        assertEquals(workout, f.store.workout)
        assertEquals(1, f.launches)
        assertNotNull(f.state.activity)
        assertEquals("Squat", f.state.exercises[workout.items[0].exercises[0].exerciseID]?.name)
    }

    @Test
    fun startingWhileAWorkoutRunsOnlyOpensIt() = runTest {
        val f = fixture()
        val first = f.startSquats()
        f.controller.setPresented(false)
        assertFalse(f.controller.startFree())
        assertEquals(first.id, f.workout.id)
        assertTrue(f.state.isPresented)
        assertEquals(1, f.launches)
    }

    @Test
    fun freeWorkoutIsEmptyUnderItsName() = runTest {
        val f = fixture()
        assertTrue(f.controller.startFree())
        assertEquals("Free Workout", f.workout.name)
        assertTrue(f.workout.items.isEmpty())
        assertNull(f.workout.templateID)
        assertEquals("", f.state.activity?.content?.plan)
        assertNull(f.state.activity?.content?.exerciseName)
    }

    @Test
    fun startingFromLastTimeSuggestsItsSets() = runTest {
        val f = fixture()
        val squat = f.exercise("Squat")
        db.insertFinishedWorkout(BASE.minusSeconds(86_400), definition(single(squat.id, PlannedSet(reps = 7, weightKg = 80.0))))
        val template = f.template(definition(single(squat.id, PlannedSet(reps = 5), PlannedSet(reps = 5))))
        f.controller.start(template)
        // Template value, else last time's (D7).
        assertEquals(PlannedSet(reps = 5, weightKg = 80.0), f.sets()[0].value)
        assertEquals(PlannedSet(reps = 7, weightKg = 80.0), f.sets()[0].previous)
        assertNull(f.sets()[1].previous)
    }

    @Test
    fun startingFromTheSessionLinksTheRecord() = runTest {
        val f = fixture()
        val legs = f.template(definition(single(f.exercise("Squat").id, PlannedSet(reps = 5, weightKg = 60.0))))
        val planned = SessionEntity.create(today(f), legs.name, templateID = legs.id)
        db.sessionDao().insert(planned)
        f.controller.start(planned)
        assertEquals(planned.id, f.workout.sessionID)
        assertEquals(legs.id, f.workout.templateID)
        f.controller.toggle(f.sets()[0].id)
        assertTrue(f.controller.save("Legs", "", f.clock.now()))
        assertEquals(planned.id, f.history.page(0).single().sessionID)
    }

    @Test
    fun templateStartedOutsideTheCalendarCountsForTodaysSession() = runTest {
        val f = fixture()
        val legs = f.template(definition(single(f.exercise("Squat").id, PlannedSet(reps = 5))))
        val untimed = SessionEntity.create(today(f), legs.name, templateID = legs.id)
        db.sessionDao().insert(untimed)
        f.controller.start(legs)
        assertEquals(untimed.id, f.workout.sessionID)
    }

    @Test
    fun otherTemplatesDoNotCountForTheSession() = runTest {
        val f = fixture()
        val legs = f.template(definition(single(f.exercise("Squat").id, PlannedSet(reps = 5))))
        val back = f.template(definition(single(f.exercise("Row").id, PlannedSet(reps = 5))), name = "Back")
        db.sessionDao().insert(SessionEntity.create(today(f), legs.name, templateID = legs.id))
        f.controller.start(back)
        assertNull(f.workout.sessionID)
    }

    @Test
    fun sessionWithoutTemplateStartsAFreeWorkoutUnderItsName() = runTest {
        val f = fixture()
        val stretching = SessionEntity.create(today(f), "Stretching")
        db.sessionDao().insert(stretching)
        f.controller.start(stretching)
        assertEquals("Stretching", f.workout.name)
        assertNull(f.workout.templateID)
        assertEquals(stretching.id, f.workout.sessionID)
    }

    @Test
    fun repeatStartsFromTheRecordAndKeepsItsTemplate() = runTest {
        val f = fixture()
        val squat = f.exercise("Squat")
        val legs = f.template(definition(single(squat.id, PlannedSet(reps = 5))))
        val record = db.insertFinishedWorkout(
            BASE.minusSeconds(86_400),
            definition(single(squat.id, PlannedSet(reps = 8, weightKg = 70.0), PlannedSet(reps = 6, weightKg = 75.0))),
            name = "Monday",
            templateID = legs.id,
        )
        assertTrue(f.controller.repeatWorkout(record.id))
        assertEquals("Monday", f.workout.name)
        assertEquals(legs.id, f.workout.templateID)
        assertEquals(listOf(PlannedSet(reps = 8, weightKg = 70.0), PlannedSet(reps = 6, weightKg = 75.0)), f.sets().map { it.value })
    }

    // ---- Ticking and rest (D5, D7) ----

    @Test
    fun tickRecordsTheShownValuesAndStartsTheRest() = runTest {
        val f = fixture()
        f.startSquats()
        advanceSeconds(10)
        val set = f.sets()[0]
        f.controller.toggle(set.id)
        val done = f.sets()[0]
        assertEquals(f.at(10), done.doneAt)
        assertEquals(PlannedSet(reps = 5, weightKg = 60.0), done.entered)
        assertEquals(f.at(10), f.workout.lastActivityAt)
        val rest = assertNotNull(f.state.rest)
        assertEquals(90, rest.totalSeconds)
        assertEquals(f.at(100), rest.endsAt)
        assertEquals(f.at(100), f.state.signalsUntil)
        assertEquals(f.workout, f.store.workout)
        // The notification shows the rest and the next set.
        val content = assertNotNull(f.state.activity).content
        assertEquals(f.at(10), content.rest?.start)
        assertEquals(2, content.setNumber)
        assertEquals("60\u00A0kg\u00A0×\u00A05", content.plan)
    }

    @Test
    fun untickKeepsTheValuesAndStartsNoRest() = runTest {
        val f = fixture(settings = AppSettingsValues(autoStartRest = false))
        f.startSquats()
        val id = f.sets()[0].id
        f.controller.toggle(id)
        assertNull(f.state.rest)
        f.controller.toggle(id)
        assertNull(f.sets()[0].doneAt)
        assertNull(f.state.rest)
        assertEquals(0, f.workout.doneSetCount)
    }

    @Test
    fun noRestAfterTheLastSetNorWithAZeroRest() = runTest {
        val f = fixture()
        f.startSquats(sets = 1)
        f.controller.toggle(f.sets()[0].id)
        assertNull(f.state.rest)

        f.controller.discard()
        f.startSquats(sets = 2, rest = 0)
        f.controller.toggle(f.sets()[0].id)
        assertNull(f.state.rest)
    }

    @Test
    fun restPlaysTheCountdownAndEndsOnTime() = runTest {
        val f = fixture()
        f.startSquats()
        f.controller.toggle(f.sets()[0].id)
        advanceSeconds(89)
        assertEquals(listOf(87_000L to 3, 88_000L to 2, 89_000L to 1), f.effects.countdowns())
        assertTrue(f.effects.signals.all { (it.second as WorkoutSignal.Countdown).kind == TimerKind.Rest })
        assertNotNull(f.state.rest)
        advanceSeconds(1)
        assertEquals(90_000L to WorkoutSignal.RestEnded, f.effects.signals.last())
        assertNull(f.state.rest)
        assertNull(f.state.signalsUntil)
        assertNull(f.store.workout?.rest)
        // A rest running out is not the user's doing (D19).
        assertEquals(BASE, f.workout.lastActivityAt)
    }

    @Test
    fun plusTenAndMinusTenMoveTheEnd() = runTest {
        val f = fixture()
        f.startSquats()
        f.controller.toggle(f.sets()[0].id)
        advanceSeconds(30)
        f.controller.adjustRest(10)
        assertEquals(f.at(100), f.state.rest?.endsAt)
        assertEquals(100, f.state.rest?.totalSeconds)
        f.controller.adjustRest(-10)
        f.controller.adjustRest(-10)
        assertEquals(f.at(80), f.state.rest?.endsAt)
        assertEquals(80, f.state.rest?.totalSeconds)
        advanceSeconds(50)
        assertEquals(80_000L to WorkoutSignal.RestEnded, f.effects.signals.last())
        assertEquals(listOf(77_000L to 3, 78_000L to 2, 79_000L to 1), f.effects.countdowns())
    }

    @Test
    fun minusTenBelowZeroEndsTheRest() = runTest {
        val f = fixture()
        f.startSquats(rest = 15)
        f.controller.toggle(f.sets()[0].id)
        advanceSeconds(8)
        f.controller.adjustRest(-10)
        assertNull(f.state.rest)
        assertEquals(WorkoutSignal.Stopped, f.effects.signals.last().second)
        advanceSeconds(30)
        assertFalse(f.effects.signals.any { it.second == WorkoutSignal.RestEnded })
    }

    @Test
    fun skipEndsTheRestWithoutSignals() = runTest {
        val f = fixture()
        f.startSquats()
        f.controller.toggle(f.sets()[0].id)
        advanceSeconds(20)
        f.controller.skipRest()
        assertNull(f.state.rest)
        assertEquals(listOf<WorkoutSignal>(WorkoutSignal.Stopped), f.effects.signals.map { it.second })
        advanceSeconds(120)
        assertEquals(1, f.effects.signals.size)
    }

    @Test
    fun pausedRestKeepsItsTimeLeft() = runTest {
        val f = fixture()
        f.startSquats(rest = 60)
        f.controller.toggle(f.sets()[0].id)
        advanceSeconds(20)
        f.controller.toggleRestPause()
        val paused = assertNotNull(f.state.rest)
        assertEquals(40.0, paused.pausedLeft)
        assertNull(f.state.signalsUntil)
        assertEquals(40.0, f.state.activity?.content?.rest?.pausedLeft)
        advanceSeconds(300)
        assertTrue(f.effects.countdowns().isEmpty())
        assertNotNull(f.state.rest)
        // +10 while paused adds to the time left.
        f.controller.adjustRest(10)
        assertEquals(50.0, f.state.rest?.pausedLeft)
        f.controller.toggleRestPause()
        assertEquals(f.at(370), f.state.rest?.endsAt)
        advanceSeconds(50)
        assertEquals(370_000L to WorkoutSignal.RestEnded, f.effects.signals.last())
    }

    @Test
    fun restThatRanOutWhileFrozenIsOverNotLonger() = runTest {
        val store = MemoryStore()
        val f = fixture(store)
        f.startSquats()
        // The rest ended a second ago; its end hasn't been handled yet (a stored rest not restored yet).
        f.kill()
        store.workout = f.workout.copy(rest = ActiveWorkout.Rest(endsAt = BASE.minusSeconds(1), totalSeconds = 90))
        val g = fixture(store)
        g.controller.adjustRest(10)
        assertNull(g.state.rest)
    }

    @Test
    fun startingARestReplacesTheRunningOne() = runTest {
        val f = fixture()
        f.startSquats()
        f.controller.toggle(f.sets()[0].id)
        advanceSeconds(10)
        f.controller.toggle(f.sets()[1].id)
        assertEquals(f.at(100), f.state.rest?.endsAt)
        advanceSeconds(85)
        // The first rest's end at 90 s is not signalled.
        assertTrue(f.effects.signals.none { it.second == WorkoutSignal.RestEnded })
        advanceSeconds(5)
        assertEquals(100_000L to WorkoutSignal.RestEnded, f.effects.signals.last())
    }

    // ---- Supersets (D3, D5) ----

    @Test
    fun supersetGoesInRoundsWithTheirRests() = runTest {
        val f = fixture()
        val press = f.exercise("Press")
        val pullUps = f.exercise("Pull-ups", weighted = false)
        f.controller.start(f.template(definition(superset(press.id, pullUps.id), single(press.id, PlannedSet(reps = 3)))))

        val content = assertNotNull(f.state.activity).content
        assertEquals("Press", content.exerciseName)
        assertEquals("Superset · next Pull-ups", content.supersetNext)
        assertEquals("20\u00A0kg\u00A0×\u00A010", content.plan)

        f.controller.toggle(f.sets(0, 0)[0].id)
        assertEquals(30, f.state.rest?.totalSeconds)
        assertEquals(ActiveWorkout.Position(0, 1, 0), f.workout.nextPosition)
        assertEquals("Pull-ups", f.state.activity?.content?.exerciseName)
        assertEquals("×\u00A08", f.state.activity?.content?.plan)
        assertEquals("Superset · next Press", f.state.activity?.content?.supersetNext)

        f.controller.toggle(f.sets(0, 1)[0].id)
        // The end of a round: the rest after it.
        assertEquals(120, f.state.rest?.totalSeconds)
        assertEquals(ActiveWorkout.Position(0, 0, 1), f.workout.nextPosition)

        f.controller.toggle(f.sets(0, 0)[1].id)
        f.controller.toggle(f.sets(0, 1)[1].id)
        assertEquals(120, f.state.rest?.totalSeconds)
        // The last round's last exercise: nothing more in the superset.
        assertNull(f.state.activity?.content?.supersetNext)
        assertEquals(ActiveWorkout.Position(1, 0, 0), f.workout.nextPosition)
    }

    // ---- Left and right (D23) ----

    @Test
    fun setsBySideSplitAndNeedBothSides() = runTest {
        val f = fixture()
        val curl = f.exercise("Curl", bySide = true)
        f.controller.start(f.template(definition(single(curl.id, PlannedSet(reps = 10, weightKg = 14.0)))))
        val set = f.sets()[0]
        assertTrue(set.bySide)
        assertFalse(set.isSplit)
        assertEquals("14\u00A0kg\u00A0×\u00A010", f.state.activity?.content?.plan)

        f.controller.setSplit(set.id, true)
        assertTrue(f.sets()[0].isSplit)
        f.controller.updateEntered(set.id) { it.copy(right = it.right?.copy(weightKg = 12.0, reps = 9)) }
        assertEquals("L\u00A014\u00A0kg\u00A0×\u00A010 · R\u00A012\u00A0kg\u00A0×\u00A09", f.state.activity?.content?.plan)
        assertTrue(f.state.activity?.content?.canComplete == true)

        // A side without reps can't be ticked.
        f.controller.updateEntered(set.id) { it.copy(right = PlannedSet.Side(weightKg = 12.0)) }
        f.controller.change { w -> w.updateSet(set.id) { it.copy(planned = PlannedSet(bothSides = true)) } }
        assertFalse(f.state.activity?.content?.canComplete == true)
        f.controller.perform(WorkoutCommand.CompleteSet)
        assertFalse(f.sets()[0].isDone)

        f.controller.updateEntered(set.id) { it.copy(reps = 10, right = PlannedSet.Side(reps = 9, weightKg = 12.0)) }
        f.controller.perform(WorkoutCommand.CompleteSet)
        assertTrue(f.sets()[0].isDone)
        assertEquals(PlannedSet.Side(reps = 9, weightKg = 12.0), f.sets()[0].value.right)

        // "Join L and R" keeps the left side's values (D23).
        f.controller.setSplit(set.id, false)
        assertFalse(f.sets()[0].isSplit)
        assertEquals(PlannedSet(reps = 10, weightKg = 14.0, bothSides = true), f.sets()[0].value)
    }

    // ---- Set timer (D27) ----

    @Test
    fun setOnTimeCountsDownSignalsAndCountsOnUntilStopped() = runTest {
        val f = fixture()
        val plank = f.exercise("Plank", measure = Measure.Time, weighted = false)
        f.controller.start(f.template(definition(single(plank.id, PlannedSet(seconds = 45), PlannedSet(seconds = 45), restSeconds = 60))))
        assertEquals("45\u00A0s", f.state.activity?.content?.plan)
        assertTrue(f.state.activity?.content?.canStartTimer == true)
        val id = f.sets()[0].id
        f.controller.startSetTimer(id)
        val timer = assertNotNull(f.state.setTimer)
        assertEquals(45, timer.targetSeconds)
        assertEquals(f.at(45), f.state.signalsUntil)
        val work = assertNotNull(f.state.activity?.content?.work)
        assertTrue(work.countsOn)
        assertFalse(work.isStopped)

        advanceSeconds(45)
        assertEquals(listOf(42_000L to 3, 43_000L to 2, 44_000L to 1), f.effects.countdowns())
        assertTrue(f.effects.signals.filter { it.second is WorkoutSignal.Countdown }.all { (it.second as WorkoutSignal.Countdown).kind == TimerKind.SetTimer })
        assertEquals(45_000L to WorkoutSignal.SetTimeUp, f.effects.signals.last())
        // On time it counts on past zero.
        assertNotNull(f.state.setTimer)
        assertNull(f.state.setTimer?.stoppedAt)

        advanceSeconds(7)
        f.controller.stopSetTimer()
        assertNull(f.state.setTimer)
        val done = f.sets()[0]
        assertTrue(done.isDone)
        assertEquals(52, done.value.seconds)
        // Then the rest.
        assertEquals(60, f.state.rest?.totalSeconds)
    }

    @Test
    fun setOnTimeStoppedEarlyRecordsTheTimeDone() = runTest {
        val f = fixture(settings = AppSettingsValues(autoStartRest = false))
        val plank = f.exercise("Plank", measure = Measure.Time, weighted = false)
        f.controller.start(f.template(definition(single(plank.id, PlannedSet(seconds = 60)))))
        f.controller.startSetTimer(f.sets()[0].id)
        advanceSeconds(20)
        f.controller.stopSetTimer()
        assertEquals(20, f.sets()[0].value.seconds)
        assertTrue(f.sets()[0].isDone)
        assertEquals(WorkoutSignal.Stopped, f.effects.signals.last().second)
        advanceSeconds(60)
        assertTrue(f.effects.signals.none { it.second == WorkoutSignal.SetTimeUp })
    }

    @Test
    fun setOnTimeWithoutATimeCountsUpFromZero() = runTest {
        val f = fixture()
        val plank = f.exercise("Plank", measure = Measure.Time, weighted = false)
        f.controller.start(f.template(definition(single(plank.id, PlannedSet()))))
        assertFalse(f.state.activity?.content?.canComplete == true)
        f.controller.startSetTimer(f.sets()[0].id)
        assertEquals(0, f.state.setTimer?.targetSeconds)
        assertNull(f.sets()[0].entered.seconds)
        advanceSeconds(12)
        f.controller.stopSetTimer()
        assertEquals(12, f.sets()[0].value.seconds)
    }

    @Test
    fun repsInASetTimeStopAtZeroAndAskForTheReps() = runTest {
        val f = fixture()
        val pushUps = f.exercise("Push-ups", measure = Measure.RepsAndTime, weighted = false)
        f.controller.start(f.template(definition(single(pushUps.id, PlannedSet(), PlannedSet(), restSeconds = 90))))
        val id = f.sets()[0].id
        f.controller.startSetTimer(id)
        // No time planned nor last time: a minute, shown in the set.
        assertEquals(60, f.state.setTimer?.targetSeconds)
        assertEquals(60, f.sets()[0].entered.seconds)
        assertFalse(f.state.activity?.content?.work?.countsOn == true)

        advanceSeconds(60)
        assertEquals(60_000L to WorkoutSignal.SetTimeUp, f.effects.signals.last())
        assertEquals(f.at(60), f.state.setTimer?.stoppedAt)
        assertTrue(f.state.activity?.content?.work?.isStopped == true)
        assertEquals(f.at(60), f.store.workout?.setTimer?.stoppedAt)

        f.controller.finishSetTimer(reps = 25)
        assertNull(f.state.setTimer)
        val done = f.sets()[0]
        assertTrue(done.isDone)
        assertEquals(PlannedSet(reps = 25, seconds = 60), done.value)
        assertEquals(90, f.state.rest?.totalSeconds)
    }

    @Test
    fun repsInASetTimeStoppedEarlyKeepTheSetTime() = runTest {
        val f = fixture()
        val pushUps = f.exercise("Push-ups", measure = Measure.RepsAndTime, weighted = true)
        f.controller.start(f.template(definition(single(pushUps.id, PlannedSet(seconds = 30, weightKg = 16.0)))))
        assertEquals("16\u00A0kg · 30\u00A0s", f.state.activity?.content?.plan)
        f.controller.startSetTimer(f.sets()[0].id)
        advanceSeconds(10)
        f.controller.stopSetTimer()
        assertEquals(f.at(10), f.state.setTimer?.stoppedAt)
        assertNull(f.state.signalsUntil)
        advanceSeconds(60)
        assertTrue(f.effects.signals.none { it.second == WorkoutSignal.SetTimeUp })
        // Reps are kept in range.
        f.controller.finishSetTimer(reps = 5000)
        assertEquals(PlannedSet(reps = 999, seconds = 30, weightKg = 16.0), f.sets()[0].value)
    }

    @Test
    fun finishingASplitSetFillsTheRightSide() = runTest {
        val f = fixture(settings = AppSettingsValues(autoStartRest = false))
        val lunge = f.exercise("Lunge hold", measure = Measure.RepsAndTime, weighted = false, bySide = true)
        f.controller.start(f.template(definition(single(lunge.id, PlannedSet(seconds = 40)))))
        val id = f.sets()[0].id
        f.controller.setSplit(id, true)
        f.controller.startSetTimer(id)
        f.controller.finishSetTimer(reps = 12)
        val value = f.sets()[0].value
        assertEquals(12, value.reps)
        assertEquals(PlannedSet.Side(reps = 12, seconds = 40), value.right)
    }

    @Test
    fun setTimerEndsARunningRestAndNotTheOtherWay() = runTest {
        val f = fixture()
        val plank = f.exercise("Plank", measure = Measure.Time, weighted = false)
        f.controller.start(f.template(definition(single(plank.id, PlannedSet(seconds = 30), PlannedSet(seconds = 30)))))
        f.controller.startSetTimer(f.sets()[0].id)
        advanceSeconds(30)
        f.controller.stopSetTimer()
        assertNotNull(f.state.rest)
        f.effects.clear()
        f.controller.startSetTimer(f.sets()[1].id)
        assertNull(f.state.rest)
        assertEquals(WorkoutSignal.Stopped, f.effects.signals.first().second)
        assertEquals(f.sets()[1].id, f.state.setTimer?.setID)
    }

    @Test
    fun cancelledSetTimerLeavesTheSetOpen() = runTest {
        val f = fixture()
        val plank = f.exercise("Plank", measure = Measure.Time, weighted = false)
        f.controller.start(f.template(definition(single(plank.id, PlannedSet(seconds = 30)))))
        f.controller.startSetTimer(f.sets()[0].id)
        advanceSeconds(10)
        f.controller.cancelSetTimer()
        assertNull(f.state.setTimer)
        assertFalse(f.sets()[0].isDone)
        advanceSeconds(60)
        assertTrue(f.effects.signals.none { it.second == WorkoutSignal.SetTimeUp })
    }

    @Test
    fun tickingOrDeletingTheTimedSetDropsItsTimer() = runTest {
        val f = fixture(settings = AppSettingsValues(autoStartRest = false))
        val plank = f.exercise("Plank", measure = Measure.Time, weighted = false)
        f.controller.start(f.template(definition(single(plank.id, PlannedSet(seconds = 30), PlannedSet(seconds = 30)))))
        f.controller.startSetTimer(f.sets()[0].id)
        f.controller.toggle(f.sets()[0].id)
        assertNull(f.state.setTimer)
        f.controller.startSetTimer(f.sets()[1].id)
        f.controller.removeSet(f.sets()[1].id)
        assertNull(f.state.setTimer)
        advanceSeconds(60)
        assertTrue(f.effects.signals.none { it.second == WorkoutSignal.SetTimeUp })
    }

    @Test
    fun setsOnRepsHaveNoTimer() = runTest {
        val f = fixture()
        f.startSquats()
        f.controller.startSetTimer(f.sets()[0].id)
        assertNull(f.state.setTimer)
        assertFalse(f.state.activity?.content?.canStartTimer == true)
        assertEquals(Measure.Reps, f.controller.measure(f.sets()[0].id))
    }

    // ---- Changing the workout (D6) ----

    @Test
    fun exercisesAddedDuringTheWorkoutTakeLastTimeAndTheDefaultRest() = runTest {
        val f = fixture(settings = AppSettingsValues(defaultRestSeconds = 75))
        f.startSquats()
        val plank = f.exercise("Plank", measure = Measure.Time, weighted = false)
        val row = f.exercise("Row")
        db.insertFinishedWorkout(BASE.minusSeconds(86_400), definition(single(plank.id, PlannedSet(seconds = 50, weightKg = 10.0))))
        f.controller.addExercises(listOf(plank.id, row.id))
        assertEquals(3, f.workout.items.size)
        val added = f.workout.items[1].exercises[0]
        assertEquals(75, added.restSeconds)
        // Last time's sets, without the weight the exercise doesn't record (D2).
        assertEquals(PlannedSet(seconds = 50), added.sets[0].value)
        assertEquals(1, f.workout.items[2].exercises[0].sets.size)
        assertTrue(f.controller.uses(plank.id))
        assertEquals("Plank", f.state.exercises[plank.id]?.name)
    }

    @Test
    fun removingAndReorderingExercises() = runTest {
        val f = fixture()
        f.startSquats(sets = 2)
        val row = f.exercise("Row")
        f.controller.addExercises(listOf(row.id))
        f.controller.addSet(f.workout.items[1].exercises[0].id)
        assertEquals(2, f.sets(1).size)
        f.controller.moveExercises(listOf(1), 0)
        assertEquals(row.id, f.workout.items[0].exercises[0].exerciseID)
        f.controller.removeExercise(f.workout.items[0].exercises[0].id)
        assertEquals(1, f.workout.items.size)
        assertFalse(f.controller.uses(row.id))
        // The last set takes its exercise with it.
        f.controller.removeSet(f.sets()[0].id)
        f.controller.removeSet(f.sets()[0].id)
        assertTrue(f.workout.items.isEmpty())
        assertEquals(f.workout, f.store.workout)
    }

    @Test
    fun replacingKeepsTheDoneSetsWithTheOldExercise() = runTest {
        val f = fixture(settings = AppSettingsValues(autoStartRest = false))
        f.startSquats()
        val squatID = f.workout.items[0].exercises[0].exerciseID
        f.controller.toggle(f.sets()[0].id)
        val plank = f.exercise("Plank", measure = Measure.Time, weighted = false)
        f.controller.replaceExercise(f.workout.items[0].exercises[0].id, plank.id)
        assertEquals(squatID, f.workout.items[0].exercises[0].exerciseID)
        assertEquals(1, f.sets(0).size)
        val replacement = f.workout.items[1].exercises[0]
        assertEquals(plank.id, replacement.exerciseID)
        assertEquals(2, replacement.sets.size)
        // A timed exercise gets no reps from the one it replaced.
        assertEquals(PlannedSet(), replacement.sets[0].value)
    }

    @Test
    fun commentIsCappedAndCountsAsActivity() = runTest {
        val f = fixture()
        f.startSquats()
        f.effects.states.clear()
        advanceSeconds(5)
        val exerciseId = f.workout.items[0].exercises[0].id
        f.controller.setNote(" " + "a".repeat(Limits.maxNoteLength + 50), exerciseId)
        assertEquals(Limits.maxNoteLength, f.workout.items[0].exercises[0].note.length)
        assertEquals(f.at(5), f.workout.lastActivityAt)
        assertEquals(f.workout, f.store.workout)
        // The notification doesn't show it.
        assertTrue(f.effects.states.isEmpty())
    }

    @Test
    fun refitFollowsAnExerciseEditedDuringTheWorkout() = runTest {
        val f = fixture()
        f.startSquats(sets = 2)
        val squat = assertNotNull(f.exercises.get(f.workout.items[0].exercises[0].exerciseID))
        db.exerciseDao().update(squat.copy(bySide = true, customName = "Back Squat"))
        f.controller.refit()
        assertTrue(f.sets().all { it.bySide })
        assertEquals("Back Squat", f.state.activity?.content?.exerciseName)
    }

    @Test
    fun aNewWorkoutReadsAnExerciseEditedAfterAnEarlierWorkout() = runTest {
        val f = fixture(settings = AppSettingsValues(autoStartRest = false))
        val plank = f.exercise("Plank")
        val template = f.template(definition(single(plank.id, PlannedSet(reps = 10))))
        f.controller.start(template)
        f.controller.discard()

        // Edited in the Library while no workout runs: by sides, on time (no history yet, D8), renamed.
        db.exerciseDao().update(plank.copy(bySide = true, measureRaw = Measure.Time.rawValue, customName = "Side plank"))
        f.controller.start(template)

        assertTrue(f.sets().all { it.bySide })
        assertEquals(Measure.Time, f.controller.measure(f.sets()[0].id))
        assertEquals("Side plank", f.state.activity?.content?.exerciseName)
        assertEquals(true, f.state.activity?.content?.canStartTimer)
        f.controller.startSetTimer(f.sets()[0].id)
        assertNotNull(f.state.setTimer)
    }

    @Test
    fun anExerciseAddedDuringAWorkoutIsReadAsItIsNow() = runTest {
        val f = fixture(settings = AppSettingsValues(autoStartRest = false))
        f.startSquats(sets = 1)
        val squat = assertNotNull(f.exercises.get(f.workout.items[0].exercises[0].exerciseID))
        db.exerciseDao().update(squat.copy(bySide = true, customName = "Back Squat"))

        // Edited during the workout, then added again from the picker: the new item follows the edit.
        f.controller.addExercises(listOf(squat.id))
        assertTrue(f.sets(item = 1).all { it.bySide })
        assertEquals("Back Squat", f.state.exercises[squat.id]?.name)
    }

    // ---- Saving (D7, D16) ----

    @Test
    fun savesTickedSetsAsRecord() = runTest {
        val f = fixture(settings = AppSettingsValues(autoStartRest = false))
        f.startSquats()
        val template = assertNotNull(f.templates.getAll().single())
        f.controller.toggle(f.sets()[0].id)
        f.controller.finish()
        assertEquals(BASE, f.state.finishingAt)
        assertTrue(f.controller.save("Legs", "Felt good", BASE.plusSeconds(3600)))
        f.recount.finish()

        assertNull(f.state.workout)
        assertNull(f.store.workout)
        assertNull(f.state.finishingAt)
        assertFalse(f.state.isPresented)
        val record = f.history.page(0).single()
        assertFalse(record.isActive)
        assertEquals("Legs", record.name)
        assertEquals("Felt good", record.note)
        assertEquals(template.id, record.templateID)
        assertEquals(3600, record.durationSeconds)
        assertEquals(1, record.totalSets)
        assertEquals(300.0, record.totalVolumeKg)
        val stored = assertNotNull(f.workouts.getWithEntries(record.id))
        assertEquals(PlannedSet(reps = 5, weightKg = 60.0), stored.orderedEntries.single().orderedSets.single().planned)
        assertEquals(record.startedAt, f.templates.get(template.id)?.lastPerformedAt)
        // A first workout has nothing to beat.
        assertEquals(0, stored.orderedEntries.single().entry.recordCount)
        assertEquals(listOf(WorkoutSignal.Stopped, WorkoutSignal.Finished), f.effects.signals.map { it.second }.takeLast(2))
        assertEquals(1, f.effects.ended)
    }

    @Test
    fun exerciseCommentIsSavedTrimmed() = runTest {
        val f = fixture(settings = AppSettingsValues(autoStartRest = false))
        f.startSquats()
        f.controller.setNote(" " + "a".repeat(Limits.maxNoteLength + 50), f.workout.items[0].exercises[0].id)
        f.controller.toggle(f.sets()[0].id)
        f.controller.save("Legs", "", BASE.plusSeconds(3600))
        val record = assertNotNull(f.workouts.getWithEntries(f.history.page(0).single().id))
        assertEquals("a".repeat(Limits.maxNoteLength - 1), record.orderedEntries.single().entry.note)
    }

    @Test
    fun heavierWorkoutCountsRecords() = runTest {
        val f = fixture(settings = AppSettingsValues(autoStartRest = false))
        val squat = f.exercise("Squat")
        suspend fun workout(weightKg: Double) {
            f.controller.start(f.template(definition(single(squat.id, *Array(3) { PlannedSet(reps = 5, weightKg = weightKg) }))))
            f.sets().forEach { f.controller.toggle(it.id) }
            assertTrue(f.controller.save("Legs", "", f.clock.now().plusSeconds(3600)))
            advanceSeconds(86_400)
        }
        workout(60.0)
        workout(70.0)
        f.recount.finish()
        val records = f.history.page(0).sortedBy { it.startedAt }.map { record ->
            assertNotNull(f.workouts.getWithEntries(record.id)).entries.sumOf { it.entry.recordCount }
        }
        assertEquals(2, records.size)
        assertEquals(0, records.first())
        assertTrue(records.last() > 0)
    }

    @Test
    fun nothingTickedSavesNothing() = runTest {
        val f = fixture()
        f.startSquats()
        assertFalse(f.controller.save("Legs", "", BASE.plusSeconds(3600)))
        assertEquals(0, f.history.count())
        // The workout stays open: there was nothing to save.
        assertNotNull(f.state.workout)
        assertEquals(0, f.effects.ended)
    }

    @Test
    fun updateTemplateAndSaveAsTemplate() = runTest {
        val f = fixture(settings = AppSettingsValues(autoStartRest = false))
        f.startSquats(sets = 2)
        val template = f.templates.getAll().single()
        f.controller.addSet(f.workout.items[0].exercises[0].id)
        f.sets().forEach { f.controller.toggle(it.id) }
        assertTrue(f.workout.compositionDiffers(template.definition))
        f.controller.save("Legs", "", f.clock.now(), updateTemplate = true)
        val updated = assertIs<TemplateItem.Exercise>(f.templates.get(template.id)?.definition?.items?.single())
        assertEquals(3, updated.exercise.sets.size)

        f.controller.startFree()
        f.controller.addExercises(listOf(template.definition.exerciseIDs.single()))
        f.controller.toggle(f.sets()[0].id)
        f.controller.save("New", "", f.clock.now(), saveAsTemplate = true)
        assertEquals(listOf("Legs", "New"), f.templates.getAll().map { it.name }.sorted())
    }

    @Test
    fun discardDropsTheWorkout() = runTest {
        val f = fixture()
        f.startSquats()
        f.controller.toggle(f.sets()[0].id)
        f.controller.discard()
        assertNull(f.state.workout)
        assertNull(f.store.workout)
        assertEquals(0, f.history.count())
        assertEquals(1, f.effects.ended)
        assertTrue(f.effects.signals.none { it.second == WorkoutSignal.Finished })
        // The rest is gone with it.
        advanceSeconds(120)
        assertTrue(f.effects.signals.none { it.second == WorkoutSignal.RestEnded })
    }

    // ---- Restoring (D19) ----

    @Test
    fun restoredWorkoutResumesItsRest() = runTest {
        val store = MemoryStore()
        val f = fixture(store)
        f.startSquats()
        f.controller.toggle(f.sets()[0].id)
        advanceSeconds(30)
        f.kill()

        // A new process 20 s later: 40 s of rest left.
        val g = fixture(store, offsetMillis = 20_000)
        assertEquals(f.workout, g.state.workout)
        assertFalse(g.state.isPresented)
        assertTrue(g.controller.restore())
        assertEquals(1, g.launches)
        assertEquals(f.at(90), g.state.rest?.endsAt)
        advanceSeconds(40)
        assertEquals(listOf(87_000L to 3, 88_000L to 2, 89_000L to 1), g.effects.countdowns())
        assertEquals(90_000L to WorkoutSignal.RestEnded, g.effects.signals.last())
        // Only once.
        assertTrue(g.controller.restore())
        assertEquals(1, g.launches)
    }

    @Test
    fun restThatEndedWhileTheAppWasGoneIsClearedSilently() = runTest {
        val store = MemoryStore()
        val f = fixture(store)
        f.startSquats()
        f.controller.toggle(f.sets()[0].id)
        f.kill()
        val g = fixture(store, offsetMillis = 600_000)
        g.controller.restore()
        assertNull(g.state.rest)
        assertNull(store.workout?.rest)
        advanceSeconds(100)
        assertTrue(g.effects.signals.none { it.second == WorkoutSignal.RestEnded })
        // Not the user's doing (D19).
        assertEquals(BASE, g.workout.lastActivityAt)
    }

    @Test
    fun setTimerThatReachedZeroWhileTheAppWasGoneWaitsForTheReps() = runTest {
        val store = MemoryStore()
        val f = fixture(store)
        val pushUps = f.exercise("Push-ups", measure = Measure.RepsAndTime, weighted = false)
        f.controller.start(f.template(definition(single(pushUps.id, PlannedSet(seconds = 30)))))
        f.controller.startSetTimer(f.sets()[0].id)
        f.kill()
        val g = fixture(store, offsetMillis = 120_000)
        g.controller.restore()
        assertEquals(f.at(30), g.state.setTimer?.stoppedAt)
        assertTrue(g.effects.signals.none { it.second == WorkoutSignal.SetTimeUp })
        g.controller.finishSetTimer(20)
        assertEquals(PlannedSet(reps = 20, seconds = 30), g.sets()[0].value)
    }

    @Test
    fun restoredWorkoutFollowsItsExercisesAsTheyAreNow() = runTest {
        val store = MemoryStore()
        val f = fixture(store)
        f.startSquats(sets = 2)
        f.controller.toggle(f.sets()[0].id)
        f.kill()
        val squat = assertNotNull(f.exercises.get(f.workout.items[0].exercises[0].exerciseID))
        db.exerciseDao().update(squat.copy(bySide = true))
        val g = fixture(store, offsetMillis = 1000)
        g.controller.restore()
        // Open sets follow; the done one keeps its shape.
        assertFalse(g.sets()[0].bySide)
        assertTrue(g.sets()[1].bySide)
    }

    @Test
    fun nothingStoredRestoresNothing() = runTest {
        val f = fixture()
        assertFalse(f.controller.restore())
        assertNull(f.state.workout)
        assertEquals(0, f.launches)
        assertTrue(f.effects.states.isEmpty())
    }

    // ---- Forgotten workout (D19) ----

    @Test
    fun workoutUntouchedForTwoHoursAsksIfItIsStillGoing() = runTest {
        val f = fixture()
        f.startSquats()
        f.controller.toggle(f.sets()[0].id)
        advanceSeconds(2 * 3600)
        f.controller.checkForgotten()
        // Exactly two hours: not yet. The rest running out didn't count as activity.
        assertFalse(f.state.asksIfForgotten)
        advanceSeconds(1)
        f.controller.checkForgotten()
        assertTrue(f.state.asksIfForgotten)

        f.controller.keepGoing()
        assertFalse(f.state.asksIfForgotten)
        assertTrue(f.state.isPresented)
        assertEquals(f.at(7201), f.workout.lastActivityAt)
        f.controller.checkForgotten()
        assertFalse(f.state.asksIfForgotten)
    }

    @Test
    fun finishingAForgottenWorkoutEndsAtTheLastTick() = runTest {
        val f = fixture(settings = AppSettingsValues(autoStartRest = false))
        f.startSquats()
        advanceSeconds(600)
        f.controller.toggle(f.sets()[0].id)
        f.controller.setPresented(false)
        advanceSeconds(3 * 3600)
        f.controller.checkForgotten()
        assertTrue(f.state.asksIfForgotten)
        f.controller.finishForgotten()
        assertEquals(f.at(600), f.state.finishingAt)
        assertTrue(f.state.isPresented)
        assertFalse(f.state.asksIfForgotten)
        f.controller.save("Legs", "", assertNotNull(f.state.finishingAt))
        assertEquals(600, f.history.page(0).single().durationSeconds)
    }

    @Test
    fun forgottenWorkoutWithNothingTickedIsDiscarded() = runTest {
        val f = fixture()
        f.startSquats()
        advanceSeconds(3 * 3600)
        f.controller.checkForgotten()
        assertTrue(f.state.asksIfForgotten)
        assertEquals(0, f.workout.doneSetCount)
        f.controller.discard()
        assertNull(f.state.workout)
        assertFalse(f.state.asksIfForgotten)
    }

    @Test
    fun restoredForgottenWorkoutAsks() = runTest {
        val store = MemoryStore()
        val f = fixture(store)
        f.startSquats()
        f.kill()
        val g = fixture(store, offsetMillis = 3 * 3600 * 1000L)
        g.controller.restore()
        g.controller.checkForgotten()
        assertTrue(g.state.asksIfForgotten)
    }

    // ---- The notification's buttons (D5, DESIGN V11) ----

    @Test
    fun notificationButtonsTickAddAndSkip() = runTest {
        val f = fixture()
        f.startSquats()
        f.controller.perform(WorkoutCommand.CompleteSet)
        assertTrue(f.sets()[0].isDone)
        assertEquals(f.at(90), f.state.rest?.endsAt)
        f.controller.perform(WorkoutCommand.AddRest)
        assertEquals(f.at(100), f.state.rest?.endsAt)
        f.controller.perform(WorkoutCommand.SkipRest)
        assertNull(f.state.rest)
        f.controller.perform(WorkoutCommand.CompleteSet)
        assertTrue(f.sets()[1].isDone)
        // Not from the summary: the workout is over.
        f.controller.finish()
        f.controller.perform(WorkoutCommand.CompleteSet)
        assertFalse(f.sets()[2].isDone)
        f.controller.dismissSummary()
        assertNull(f.state.finishingAt)
        f.controller.perform(WorkoutCommand.CompleteSet)
        assertTrue(f.sets()[2].isDone)
        // Every set is ticked: nothing to complete, no rest.
        assertNull(f.state.activity?.content?.exerciseName)
        assertFalse(f.state.activity?.content?.canComplete == true)
    }

    @Test
    fun notificationButtonsStartAndStopTheSetTimer() = runTest {
        val f = fixture()
        val plank = f.exercise("Plank", measure = Measure.Time, weighted = false)
        f.controller.start(f.template(definition(single(plank.id, PlannedSet(seconds = 30)))))
        f.controller.perform(WorkoutCommand.StartSetTimer)
        assertNotNull(f.state.setTimer)
        advanceSeconds(31)
        f.controller.perform(WorkoutCommand.StopSetTimer)
        assertEquals(31, f.sets()[0].value.seconds)
        assertTrue(f.sets()[0].isDone)
    }

    // ---- Effects and records ----

    @Test
    fun attachingReplaysTheStateAndChangesFollow() = runTest {
        val f = fixture()
        f.startSquats()
        val late = RecordingEffects(f.clock)
        f.controller.attach(late)
        assertEquals(1, late.states.size)
        assertEquals(f.state, late.states.single())
        f.controller.toggle(f.sets()[0].id)
        assertEquals(f.at(90), late.states.last().signalsUntil)
        // The first one no longer gets anything.
        val before = f.effects.states.size
        f.controller.skipRest()
        assertEquals(before, f.effects.states.size)
        f.controller.detach(late)
        f.controller.toggle(f.sets()[1].id)
        assertEquals(1, late.states.count { it.signalsUntil != null })
    }

    @Test
    fun recordsFollowTheLoadedHistory() = runTest {
        val f = fixture(settings = AppSettingsValues(autoStartRest = false))
        val squat = f.exercise("Squat")
        db.insertFinishedWorkout(BASE.minusSeconds(86_400), definition(single(squat.id, PlannedSet(reps = 5, weightKg = 60.0))))
        f.controller.start(f.template(definition(single(squat.id, PlannedSet(reps = 5, weightKg = 70.0)))))
        f.controller.toggle(f.sets()[0].id)
        // An exercise not loaded yet has none.
        assertTrue(f.state.records.setIDs.isEmpty())
        f.controller.loadHistory()
        assertEquals(setOf(f.sets()[0].id), f.state.records.setIDs)
        assertTrue(f.state.records.records.isNotEmpty())
    }

    @Test
    fun weightUnitChangeRefreshesTheNotification() = runTest {
        val f = fixture()
        f.startSquats()
        runCurrent()
        assertEquals("60\u00A0kg\u00A0×\u00A05", f.state.activity?.content?.plan)
        f.settings.value = f.settings.value.copy(weightUnit = WeightUnit.Lb)
        runCurrent()
        assertEquals("132.28\u00A0lb\u00A0×\u00A05", f.state.activity?.content?.plan)
    }

    private fun today(f: Fixture): CalendarDay = CalendarDay(f.clock.now(), CoreCalendar(ZoneOffset.UTC))
}
