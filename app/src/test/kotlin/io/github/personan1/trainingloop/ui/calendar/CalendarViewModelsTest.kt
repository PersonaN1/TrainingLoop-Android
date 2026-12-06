package io.github.personan1.trainingloop.ui.calendar

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ApplicationProvider
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.DayMark
import io.github.personan1.trainingloop.core.SessionStatus
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.data.RepositoryHarness
import io.github.personan1.trainingloop.data.SessionEntity
import io.github.personan1.trainingloop.data.SessionRepository
import io.github.personan1.trainingloop.data.TEST_SDK
import io.github.personan1.trainingloop.data.TemplateEntity
import io.github.personan1.trainingloop.data.contents
import io.github.personan1.trainingloop.data.insertFinishedWorkout
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Calendar tab, the week on Workouts, a session and "New Session" over an in-memory database (SPEC D26). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class CalendarViewModelsTest {
    private lateinit var h: RepositoryHarness
    private val store = ViewModelStore()
    private val calendar = CoreCalendar(ZoneOffset.UTC, DayOfWeek.MONDAY)

    /** Tuesday 15 December 2026, 12:00 UTC. */
    private var now: Instant = at(15, 12)
    private val today get() = CalendarDay(now, calendar)
    private val resources get() = ApplicationProvider.getApplicationContext<Context>().resources

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        h = RepositoryHarness()
    }

    @AfterTest
    fun tearDown() {
        store.clear()
        h.close()
        Dispatchers.resetMain()
    }

    private fun at(day: Int, hour: Int = 18): Instant = ZonedDateTime.of(2026, 12, day, hour, 0, 0, 0, ZoneOffset.UTC).toInstant()

    private fun day(n: Int) = CalendarDay(2026, 12, n)

    private inline fun <reified T : ViewModel> create(noinline make: () -> T): T =
        ViewModelProvider.create(store, viewModelFactory { initializer { make() } })[T::class.java.name + store.keys().size, T::class]

    private suspend fun <T> Flow<T>.await(predicate: (T) -> Boolean): T = withTimeout(5_000) { first(predicate) }

    private fun sessions(maxSessions: Int = 1000) =
        SessionRepository(h.db, calendar = { calendar }, now = { now }, maxSessions = maxSessions)

    private fun scheduleStore() = ScheduleStore(h.db)

    private fun calendarVm() = create { CalendarViewModel(scheduleStore(), calendar = { calendar }, now = { now }) }

    private fun weekVm() = create { WeekPlanViewModel(scheduleStore(), calendar = { calendar }, now = { now }) }

    private fun sessionVm(id: UUID) = create {
        SessionViewModel(id, scheduleStore(), sessions(), h.exercises, calendar = { calendar }, now = { now })
    }

    private fun editorVm(day: CalendarDay, maxSessions: Int = 1000) = create {
        SessionEditorViewModel(day, h.templates, sessions(maxSessions), calendar = { calendar }, now = { now })
    }

    private suspend fun template(name: String, sortIndex: Int = 0): TemplateEntity {
        val exercise = h.exercise("$name exercise")
        val template = TemplateEntity.create(name, contents(exercise.id, 60.0, sets = 3), sortIndex = sortIndex)
        h.db.templateDao().insert(template)
        return template
    }

    private suspend fun session(day: CalendarDay, name: String = "Legs", template: TemplateEntity? = null, minute: Int? = null): SessionEntity {
        val session = SessionEntity.create(day, template?.name ?: name, minute, template?.id, now = now)
        h.db.sessionDao().insert(session)
        return session
    }

    // ---- Calendar tab ----

    @Test
    fun calendarOpensOnTodayAndShowsTheDaysSchedule() = runBlocking<Unit> {
        val legs = session(day(15))
        h.db.insertFinishedWorkout(at(15, 8), TemplateDefinition(), name = "Run")
        val vm = calendarVm()
        val state = vm.state.await { it.snapshot?.sessions(day(15))?.size == 1 && it.snapshot.otherWorkouts(day(15)).size == 1 }
        assertEquals(day(1), state.month)
        assertEquals(day(15), state.selected)
        assertFalse(state.canShowToday)
        assertEquals(listOf(legs.id), state.snapshot!!.sessions(day(15)).map { it.id })
        assertEquals(DayMark.Planned, state.snapshot.mark(day(15)))
    }

    @Test
    fun changingMonthSelectsTheFirstOrToday() = runBlocking<Unit> {
        val vm = calendarVm()
        vm.changeMonth(1)
        var state = vm.state.await { it.month == CalendarDay(2027, 1, 1) }
        assertEquals(CalendarDay(2027, 1, 1), state.selected)
        assertTrue(state.canShowToday)
        vm.changeMonth(-1)
        state = vm.state.await { it.month == day(1) }
        assertEquals(day(15), state.selected, "back in the current month: today")
        vm.select(day(20))
        assertTrue(vm.state.await { it.selected == day(20) }.canShowToday)
        vm.showToday()
        assertEquals(day(15), vm.state.await { it.selected == day(15) }.selected)
    }

    @Test
    fun showDayFromAnotherTabOpensItsMonth() = runBlocking<Unit> {
        val vm = calendarVm()
        vm.show(CalendarDay(2026, 10, 4))
        val state = vm.state.await { it.selected == CalendarDay(2026, 10, 4) }
        assertEquals(CalendarDay(2026, 10, 1), state.month)
    }

    @Test
    fun refreshPicksUpANewDay() = runBlocking<Unit> {
        val vm = calendarVm()
        vm.state.await { it.snapshot?.today == day(15) }
        now = at(16, 9)
        vm.refresh()
        vm.state.await { it.snapshot?.today == day(16) }
        Unit
    }

    // ---- Week on Workouts ----

    @Test
    fun weekStripShowsThisWeekAndSwipes() = runBlocking<Unit> {
        session(day(17))
        val vm = weekVm()
        var state = vm.state.await { it.snapshot != null }
        assertEquals((14..20).map(::day), state.days)
        assertEquals(day(17), state.month)
        assertEquals(day(15), state.calendarTarget)
        assertEquals(DayMark.Planned, state.snapshot!!.mark(day(17)))
        vm.nextWeek()
        vm.nextWeek()
        state = vm.state.await { it.weekOffset == 2 }
        assertEquals(day(28), state.days.first())
        assertEquals(day(28), state.calendarTarget, "another week: its first day")
        assertEquals(CalendarDay(2027, 1, 3), state.days.last())
        assertEquals(CalendarDay(2026, 12, 31), state.month, "the month most of the week is in")
        vm.previousWeek()
        assertEquals(1, vm.state.await { it.weekOffset == 1 }.weekOffset)
    }

    /** iOS builds the week with `CalendarDay(.now)` on every render: a workout saved after midnight moves it. */
    @Test
    fun weekStripMovesWhenAWorkoutIsSavedAfterMidnight() = runBlocking<Unit> {
        now = at(20, 23)
        val vm = weekVm()
        assertEquals((14..20).map(::day), vm.state.await { it.snapshot != null }.days)
        // Sunday 23:57 into Monday: the workout ends after midnight; no resume, no day signal.
        now = at(21, 0).plusSeconds(120)
        h.db.insertFinishedWorkout(at(20, 23), TemplateDefinition())
        val state = vm.state.await { it.today == day(21) }
        assertEquals((21..27).map(::day), state.days)
        assertEquals(day(21), state.calendarTarget)
    }

    @Test
    fun aDaySignalMovesTheWeekAndTheCalendar() = runBlocking<Unit> {
        val changes = kotlinx.coroutines.flow.MutableStateFlow(0)
        val week = create { WeekPlanViewModel(scheduleStore(), calendar = { calendar }, now = { now }, dayChanges = changes) }
        val month = create { CalendarViewModel(scheduleStore(), calendar = { calendar }, now = { now }, dayChanges = changes) }
        week.state.await { it.snapshot != null }
        month.state.await { it.snapshot != null }
        now = at(22, 9)
        changes.value = 1
        assertEquals((21..27).map(::day), week.state.await { it.today == day(22) }.days)
        month.state.await { it.today == day(22) }
    }

    // ---- Session ----

    @Test
    fun sessionShowsTitleStatusAndComposition() = runBlocking<Unit> {
        val push = template("Push")
        val legs = session(day(10), template = push)
        h.db.insertFinishedWorkout(at(12), TemplateDefinition(), sessionID = legs.id)
        val vm = sessionVm(legs.id)
        val state = vm.state.await { it is SessionUiState.Loaded } as SessionUiState.Loaded
        assertEquals("Push", state.title)
        assertEquals(SessionStatus.Moved, state.status)
        assertEquals(day(12), state.workoutDay)
        assertEquals(push.id, state.template?.id)
        assertFalse(state.showsName)
        assertEquals("Push exercise", state.lookup.name(state.template!!.definition.exercises.single().exerciseID, resources))
    }

    @Test
    fun timeSwitchStartsAtSixInTheEvening() = runBlocking<Unit> {
        val legs = session(day(16))
        val vm = sessionVm(legs.id)
        vm.state.await { it is SessionUiState.Loaded }
        vm.setHasTime(true)
        vm.state.await { (it as? SessionUiState.Loaded)?.session?.minuteOfDay == 18 * 60 }
        vm.setMinute(7 * 60 + 30)
        vm.state.await { (it as? SessionUiState.Loaded)?.session?.minuteOfDay == 7 * 60 + 30 }
        vm.setHasTime(false)
        vm.state.await { (it as? SessionUiState.Loaded)?.session?.minuteOfDay == null }
        vm.setDay(day(18))
        val moved = vm.state.await { (it as? SessionUiState.Loaded)?.session?.day == day(18) } as SessionUiState.Loaded
        assertTrue(moved.session.updatedAt >= moved.session.createdAt)
    }

    @Test
    fun templateChangesKeepTheShownName() = runBlocking<Unit> {
        val push = template("Push", 0)
        val pull = template("Pull", 1)
        val planned = session(day(16), template = push)
        val vm = sessionVm(planned.id)
        vm.state.await { (it as? SessionUiState.Loaded)?.templates?.size == 2 }
        vm.setTemplate(null)
        var state = vm.state.await { (it as? SessionUiState.Loaded)?.session?.templateID == null } as SessionUiState.Loaded
        assertEquals("Push", state.session.name, "without a template it keeps the name it showed")
        assertTrue(state.nameEditable)
        vm.setName("Swimming".repeat(20))
        state = vm.state.await { (it as? SessionUiState.Loaded)?.session?.name?.startsWith("Swimming") == true } as SessionUiState.Loaded
        assertEquals(60, state.session.name.length)
        vm.setTemplate(pull.id)
        state = vm.state.await { (it as? SessionUiState.Loaded)?.session?.templateID == pull.id } as SessionUiState.Loaded
        assertEquals("Pull", state.session.name)
        assertEquals("Pull", state.title)
    }

    @Test
    fun deletedTemplateIsRememberedUntilAnotherIsChosen() = runBlocking<Unit> {
        val legs = SessionEntity.create(day(16), "Legs", templateID = UUID.randomUUID(), now = now)
        h.db.sessionDao().insert(legs)
        val vm = sessionVm(legs.id)
        val state = vm.state.await { it is SessionUiState.Loaded } as SessionUiState.Loaded
        assertTrue(state.templateMissing)
        assertTrue(state.showsName)
        assertFalse(state.nameEditable)
        assertEquals("Legs", state.title)
    }

    @Test
    fun deleteThisAndFollowingRemovesTheOpenOnesAndCloses() = runBlocking<Unit> {
        val push = template("Push")
        val first = session(day(15), template = push)
        val second = session(day(22), template = push)
        val third = session(day(29), template = push)
        val other = session(day(23), template = push)
        val vm = sessionVm(first.id)
        val state = vm.state.await { (it as? SessionUiState.Loaded)?.following?.size == 2 } as SessionUiState.Loaded
        assertEquals(listOf(second.id, third.id), state.following.map { it.id })
        vm.delete(withFollowing = true)
        withTimeout(5_000) { vm.closeEvents.first() }
        assertEquals(listOf(other.id), h.db.sessionDao().getAll().map { it.id })
    }

    @Test
    fun sessionDeletedElsewhereClosesTheScreen() = runBlocking<Unit> {
        val legs = session(day(16))
        val vm = sessionVm(legs.id)
        vm.state.await { it is SessionUiState.Loaded }
        sessions().delete(listOf(legs.id))
        withTimeout(5_000) { vm.closeEvents.first() }
        assertIs<SessionUiState.Gone>(vm.state.value)
    }

    // ---- New Session ----

    @Test
    fun editorPicksTheFirstTemplateAndAddsOneSession() = runBlocking<Unit> {
        val push = template("Push", 0)
        template("Pull", 1)
        val vm = editorVm(day(16))
        var state = vm.state.await { it.loaded }
        assertEquals(push.id, state.draft.templateId)
        assertTrue(state.canAdd)
        vm.setHasTime(true)
        vm.setMinute(7 * 60)
        vm.save()
        withTimeout(5_000) { vm.closeEvents.first() }
        val saved = h.db.sessionDao().getAll().single()
        assertEquals("Push", saved.name)
        assertEquals(push.id, saved.templateID)
        assertEquals(7 * 60, saved.minuteOfDay)
        assertEquals(day(16), saved.day)
    }

    @Test
    fun editorWithoutATemplateNeedsAName() = runBlocking<Unit> {
        val vm = editorVm(day(16))
        var state = vm.state.await { it.loaded }
        assertNull(state.draft.templateId, "no templates: No Template")
        assertFalse(state.canAdd)
        vm.setName("   ")
        assertFalse(vm.state.value.canAdd)
        vm.setName("  Swimming ")
        state = vm.state.value
        assertTrue(state.canAdd)
        vm.save()
        withTimeout(5_000) { vm.closeEvents.first() }
        val saved = h.db.sessionDao().getAll().single()
        assertEquals("Swimming", saved.name)
        assertNull(saved.templateID)
        assertNull(saved.minuteOfDay)
    }

    @Test
    fun repeatMakesSeparateSessions() = runBlocking<Unit> {
        template("Push")
        val vm = editorVm(day(15))
        vm.state.await { it.loaded }
        vm.toggleWeekday(DayOfWeek.MONDAY)
        vm.toggleWeekday(DayOfWeek.WEDNESDAY)
        vm.setWeeks(13)
        assertEquals(12, vm.state.value.draft.weeks, "1…12 weeks")
        vm.setWeeks(2)
        val state = vm.state.value
        assertEquals(listOf(day(16), day(21), day(23), day(28)), state.plannedDays)
        assertEquals(
            "There will be 4 sessions, until Mon, Dec 28. Each can be changed on its own.".substringBefore(" until"),
            resources.getString(R.string.calendar_repeat_footer, 4, "x").substringBefore(" until"),
        )
        vm.save()
        withTimeout(5_000) { vm.closeEvents.first() }
        assertEquals(state.plannedDays, h.db.sessionDao().getAll().map { it.day }.sorted())
    }

    @Test
    fun editorRefusesPastTheLimit() = runBlocking<Unit> {
        session(day(1))
        val vm = editorVm(day(15), maxSessions = 2)
        vm.state.await { it.loaded }
        vm.setName("Run")
        vm.toggleWeekday(DayOfWeek.TUESDAY)
        vm.setWeeks(2)
        vm.save()
        assertTrue(vm.state.await { it.limitReached || it.saving.not() }.limitReached)
        assertEquals(1, h.db.sessionDao().getAll().size, "nothing was added")
        vm.dismissLimit()
        assertFalse(vm.state.value.limitReached)
    }

    @Test
    fun pastSessionWithAWorkoutAsksToCountIt() = runBlocking<Unit> {
        val workout = h.db.insertFinishedWorkout(at(10, 9), TemplateDefinition(), name = "Morning Run")
        val vm = editorVm(day(10))
        vm.state.await { it.loaded }
        vm.setName("Run")
        vm.save()
        val candidate = assertNotNull(vm.state.await { it.countCandidate != null }.countCandidate)
        assertEquals("Morning Run", candidate.workoutName)
        vm.count()
        withTimeout(5_000) { vm.closeEvents.first() }
        assertEquals(candidate.sessionId, h.db.workoutDao().get(workout.id)?.sessionID)
    }

    @Test
    fun notNowLeavesTheWorkoutUncounted() = runBlocking<Unit> {
        val workout = h.db.insertFinishedWorkout(at(10, 9), TemplateDefinition(), name = "Morning Run")
        val vm = editorVm(day(10))
        vm.state.await { it.loaded }
        vm.setName("Run")
        vm.save()
        vm.state.await { it.countCandidate != null }
        vm.notNow()
        withTimeout(5_000) { vm.closeEvents.first() }
        assertNull(h.db.workoutDao().get(workout.id)?.sessionID)
    }

    // ---- Texts ----

    @Test
    fun statusTextsAndMonthTitle() {
        val r = resources
        assertNull(CalendarFormat.status(r, SessionStatus.Planned, null, calendar))
        assertEquals("done", CalendarFormat.status(r, SessionStatus.Conducted, day(10), calendar))
        assertEquals("missed", CalendarFormat.status(r, SessionStatus.Missed, null, calendar))
        assertEquals("moved", CalendarFormat.status(r, SessionStatus.Moved, null, calendar))
        assertTrue(CalendarFormat.status(r, SessionStatus.Moved, day(17), calendar)!!.startsWith("moved → "))
        assertEquals("December 2026", CalendarFormat.month(r, day(15)))
        assertEquals("done in part", CalendarFormat.mark(r, DayMark.Partial))
        assertNull(CalendarFormat.mark(r, null))
        assertEquals("Fri, 4 Dec".replace(' ', ' '), CalendarFormat.unbroken("Fri, 4 Dec"))
        assertEquals(listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"), CalendarFormat.weekdaySymbols(r, calendar))
    }

    @Test
    @Config(qualifiers = "ru")
    fun russianTextsAndPlurals() {
        val r = resources
        assertEquals("Декабрь 2026", CalendarFormat.month(r, day(15)))
        assertEquals("Удалить 2 занятия?", r.getQuantityString(R.plurals.calendar_delete_count, 2, 2))
        assertEquals("Удалить 5 занятий?", r.getQuantityString(R.plurals.calendar_delete_count, 5, 5))
        assertEquals("Удалить 21 занятие?", r.getQuantityString(R.plurals.calendar_delete_count, 21, 21))
        assertEquals("перенесено", CalendarFormat.status(r, SessionStatus.Moved, null, calendar))
    }
}
