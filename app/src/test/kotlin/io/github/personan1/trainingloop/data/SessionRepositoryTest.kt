package io.github.personan1.trainingloop.data

import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.Limits
import io.github.personan1.trainingloop.core.TemplateDefinition
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Calendar sessions and the workouts that count for them (SPEC D26); repository-level port of iOS SessionTests. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class SessionRepositoryTest {
    private lateinit var db: TrainingLoopDatabase
    private lateinit var repository: SessionRepository
    private val calendar = CoreCalendar(ZoneOffset.UTC)
    private var now: Instant = day(15)
    private val today get() = CalendarDay(now, calendar)

    @BeforeTest
    fun setUp() {
        db = inMemoryDatabase()
        repository = SessionRepository(db, calendar = { calendar }, now = { now }, maxSessions = 5)
    }

    @AfterTest
    fun tearDown() = db.closeAndDrain()

    private suspend fun template(name: String = "Legs"): TemplateEntity {
        val exercise = customExercise(name)
        db.exerciseDao().insert(exercise)
        val template = TemplateEntity.create(name, contents(exercise.id, weightKg = 60.0, sets = 2), sortIndex = 0)
        db.templateDao().insert(template)
        return template
    }

    private suspend fun session(
        template: TemplateEntity?,
        day: CalendarDay = today,
        minute: Int? = null,
        name: String = "Legs",
        createdAt: Instant = now,
    ): SessionEntity {
        val session = SessionEntity.create(day, template?.name ?: name, minute, template?.id, now = createdAt)
        db.sessionDao().insert(session)
        return session
    }

    @Test
    fun templateStartedOutsideTheCalendarCountsForTodaysSession() = runTest {
        val legs = template()
        val evening = session(legs, minute = 18 * 60, createdAt = now.minusSeconds(60))
        val untimed = session(legs)
        // Sessions without a time come first in the day.
        assertEquals(untimed.id, repository.openSession(legs.id)?.id)
        // Once a workout counts for it, the next start of the same template takes the next open session.
        db.insertFinishedWorkout(now, TemplateDefinition(), templateID = legs.id, sessionID = untimed.id)
        assertEquals(evening.id, repository.openSession(legs.id)?.id)
        db.insertFinishedWorkout(now, TemplateDefinition(), templateID = legs.id, sessionID = evening.id)
        assertNull(repository.openSession(legs.id))
    }

    @Test
    fun otherTemplatesAndOtherDaysDoNotCount() = runTest {
        val legs = template()
        val back = template("Back")
        session(legs, day = today.adding(1, calendar))
        assertNull(repository.openSession(back.id))
        assertNull(repository.openSession(legs.id))
    }

    @Test
    fun deletingATemplateKeepsTheSessionsNameAndId() = runTest {
        val legs = template()
        val planned = session(legs, name = "")
        val stored = db.sessionDao().get(planned.id)!!.copy(name = "")
        db.sessionDao().update(stored)
        assertEquals(1, repository.countForTemplate(legs.id))
        repository.keepNames(legs)
        db.templateDao().delete(legs)
        val kept = assertNotNull(repository.get(planned.id))
        assertEquals("Legs", kept.name)
        assertEquals(legs.id, kept.templateID)
        assertEquals("Legs", repository.title(kept))
    }

    @Test
    fun titleIsTheTemplatesCurrentName() = runTest {
        val legs = template()
        val planned = session(legs)
        db.templateDao().update(legs.copy(name = "Leg Day"))
        assertEquals("Leg Day", repository.title(planned))
        assertEquals("Stretching", repository.title(session(null, name = "Stretching")))
    }

    @Test
    fun pastWorkoutWithoutSessionIsOfferedForCounting() = runTest {
        val yesterday = today.adding(-1, calendar)
        val run = db.insertFinishedWorkout(yesterday.date(calendar).plusSeconds(3600), TemplateDefinition(), name = "Run")
        db.insertFinishedWorkout(yesterday.date(calendar).plusSeconds(7200), TemplateDefinition(), sessionID = UUID.randomUUID())
        db.insertFinishedWorkout(yesterday.date(calendar).plusSeconds(9000), TemplateDefinition(), isActive = true)
        assertEquals(listOf("Run"), repository.unlinkedWorkouts(yesterday).map { it.name })
        assertTrue(repository.unlinkedWorkouts(today).isEmpty())

        val missed = session(null, day = yesterday, name = "Run")
        repository.link(run.id, missed.id)
        assertTrue(repository.unlinkedWorkouts(yesterday).isEmpty())
        assertEquals(missed.id, db.workoutDao().get(run.id)?.sessionID)
    }

    @Test
    fun addCreatesOneSessionPerDayAndKeepsTheLimit() = runTest {
        val legs = template()
        val days = listOf(today, today.adding(2, calendar), today.adding(4, calendar))
        val added = assertIs<SessionRepository.AddResult.Added>(repository.add(days, minuteOfDay = 7 * 60, template = legs))
        assertEquals(3, added.sessions.size)
        assertTrue(added.sessions.all { it.name == "Legs" && it.templateID == legs.id && it.minuteOfDay == 420 })
        assertEquals(days, repository.sessions(today, today.adding(30, calendar)).map { it.day }.sorted())

        // A free session: its name trimmed and capped.
        val long = "  " + "x".repeat(Limits.maxNameLength + 10) + "  "
        val free = assertIs<SessionRepository.AddResult.Added>(repository.add(listOf(today), name = long))
        assertEquals("x".repeat(Limits.maxNameLength), free.sessions.single().name)
        assertNull(free.sessions.single().templateID)

        // 4 kept; two more would go over 5: none is added.
        assertEquals(SessionRepository.AddResult.LimitReached, repository.add(listOf(today, today), name = "Run"))
        assertEquals(4, repository.count())
        assertIs<SessionRepository.AddResult.Added>(repository.add(listOf(today), name = "Run"))
        assertEquals(5, repository.count())
    }

    @Test
    fun editAndMoveMoveUpdatedAt() = runTest {
        val planned = session(null, name = "Run")
        now = now.plusSeconds(100)
        val edited = assertNotNull(repository.edit(planned.id) { it.copy(name = "Swim", minuteOfDay = 60) })
        assertEquals("Swim", edited.name)
        assertEquals(now, edited.updatedAt)
        assertEquals(planned.createdAt, edited.createdAt)

        now = now.plusSeconds(100)
        val moved = assertNotNull(repository.move(planned.id, today.adding(3, calendar)))
        assertEquals(today.adding(3, calendar), repository.get(planned.id)?.day)
        assertEquals(now, moved.updatedAt)
        assertNull(repository.edit(UUID.randomUUID()) { it })
    }

    @Test
    fun deletingASessionLeavesItsWorkouts() = runTest {
        val planned = session(null, name = "Run")
        val workout = db.insertFinishedWorkout(now, TemplateDefinition(), sessionID = planned.id)
        repository.delete(listOf(planned.id))
        assertEquals(0, repository.count())
        assertEquals(planned.id, db.workoutDao().get(workout.id)?.sessionID)
    }

    @Test
    fun deletingMoreSessionsThanOneIdListHoldsDeletesThemAll() = runTest {
        // Up to Schedule.maxSessions IDs at once: more than old SQLite's 999 bound variables in one IN list.
        val many = List(1200) { SessionEntity.create(today, "Run $it") }
        db.sessionDao().insertAll(many)
        val kept = session(null, name = "Kept")
        repository.delete(many.map { it.id })
        assertEquals(listOf(kept.id), db.sessionDao().getAll().map { it.id })
    }

    @Test
    fun linkCandidatesAreOpenSessionsWithinAWeek() = runTest {
        val workout = db.insertFinishedWorkout(now, TemplateDefinition())
        val done = session(null, name = "Done")
        db.insertFinishedWorkout(now.minusSeconds(3600), TemplateDefinition(), sessionID = done.id)
        val timed = session(null, minute = 600, name = "Timed")
        val untimed = session(null, name = "Untimed", createdAt = now.plusSeconds(1))
        val earlier = session(null, day = today.adding(-7, calendar), name = "Earlier")
        session(null, day = today.adding(8, calendar), name = "Too late")
        session(null, day = today.adding(-8, calendar), name = "Too early")
        assertEquals(
            listOf(earlier.id, untimed.id, timed.id),
            repository.linkCandidates(workout).map { it.id },
        )
    }

    @Test
    fun observeBetweenFollowsTheMonth() = runTest {
        session(null, day = CalendarDay(2026, 10, 1), name = "First")
        session(null, day = CalendarDay(2026, 10, 31), name = "Last")
        session(null, day = CalendarDay(2026, 11, 1), name = "Next month")
        val october = repository.observeBetween(CalendarDay(2026, 10, 1), CalendarDay(2026, 10, 31)).first()
        assertEquals(setOf("First", "Last"), october.map { it.name }.toSet())
    }

    @Test
    fun dateOfMinuteIsTodayAtThatTime() {
        val at = SessionRepository.date(ofMinute = 18 * 60 + 30, calendar = calendar, now = day(15, hour = 3))
        assertEquals(day(15, hour = 18).plusSeconds(30 * 60), at)
        assertEquals(18 * 60 + 30, SessionEntity.minute(at, ZoneOffset.UTC))
    }
}
