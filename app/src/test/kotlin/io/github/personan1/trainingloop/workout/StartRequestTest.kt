package io.github.personan1.trainingloop.workout

import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.data.SessionEntity
import io.github.personan1.trainingloop.data.TEST_SDK
import io.github.personan1.trainingloop.data.TrainingLoopDatabase
import io.github.personan1.trainingloop.data.closeAndDrain
import io.github.personan1.trainingloop.data.inMemoryDatabase
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class StartRequestTest {
    private lateinit var db: TrainingLoopDatabase

    @BeforeTest
    fun setUp() {
        db = inMemoryDatabase()
    }

    @AfterTest
    fun tearDown() = db.closeAndDrain()

    @Test
    fun eachRequestStartsItsSource() = runTest {
        val f = Fixture(this, db)
        val legs = f.template(definition(single(f.exercise("Squat").id, PlannedSet(reps = 5, weightKg = 60.0))))
        assertTrue(f.controller.start(StartRequest.Template(legs.id), f.sessions))
        assertEquals(legs.id, f.workout.templateID)
        f.controller.discard()

        val planned = SessionEntity.create(CalendarDay(f.clock.now(), CoreCalendar(ZoneOffset.UTC)), "Stretching")
        db.sessionDao().insert(planned)
        assertTrue(f.controller.start(StartRequest.Session(planned.id), f.sessions))
        assertEquals(planned.id, f.workout.sessionID)
        f.controller.discard()

        assertTrue(f.controller.start(StartRequest.Free, f.sessions))
        assertEquals("Free Workout", f.workout.name)
    }

    @Test
    fun aMissingSourceStartsNothing() = runTest {
        val f = Fixture(this, db)
        assertFalse(f.controller.start(StartRequest.Session(UUID.randomUUID()), f.sessions))
        assertFalse(f.controller.start(StartRequest.Template(UUID.randomUUID()), f.sessions))
        assertFalse(f.controller.start(StartRequest.Repeat(UUID.randomUUID()), f.sessions))
        assertNull(f.state.workout)
    }
}
