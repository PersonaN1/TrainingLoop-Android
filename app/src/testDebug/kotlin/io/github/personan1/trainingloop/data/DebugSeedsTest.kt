package io.github.personan1.trainingloop.data

import android.content.Intent
import io.github.personan1.trainingloop.core.BuiltinExercises
import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.ExampleTemplates
import io.github.personan1.trainingloop.core.Limits
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The debug sample data (iOS SampleHistory / SampleSchedule) and its launch extras. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class DebugSeedsTest {
    private lateinit var db: TrainingLoopDatabase
    private val calendar = CoreCalendar(ZoneOffset.UTC)

    /** Thursday 15 October 2026, 18:00 UTC. */
    private val now: Instant = day(15)

    @BeforeTest
    fun setUp() {
        db = inMemoryDatabase()
    }

    @AfterTest
    fun tearDown() = db.close()

    /** What first-launch seeding leaves: the built-in exercises and the three examples (D18). */
    private suspend fun seedBuiltinsAndExamples(): List<TemplateEntity> {
        db.exerciseDao().insertMissing(BuiltinExercises.all.map { ExerciseEntity.builtin(it, now) })
        val names = ExampleTemplates.Names("Full Body", "Legs and Pull-Ups", "Home, No Equipment")
        val templates = ExampleTemplates.all(names).mapIndexed { index, example ->
            TemplateEntity.create(example.name, example.definition, sortIndex = index, exampleKey = example.key, now = now)
        }
        db.templateDao().insertAll(templates)
        return templates
    }

    private suspend fun run(requests: DebugSeeds.Requests) = DebugSeeds.run(db, requests, calendar, now)

    @Test
    fun requestsComeFromBooleanExtras() {
        val intent = Intent()
            .putExtra(DebugSeeds.SAMPLE_HISTORY, true)
            .putExtra(DebugSeeds.SAMPLE_SCHEDULE, true)
            .putExtra(DebugSeeds.FULL_HISTORY, false)
        val requests = DebugSeeds.Requests.from(intent)
        assertEquals(DebugSeeds.Requests(sampleHistory = true, sampleSchedule = true), requests)
        assertFalse(DebugSeeds.Requests.from(Intent()).any)
        assertFalse(DebugSeeds.Requests.from(null).any)
        assertTrue(DebugSeeds.Requests(timedHistory = true).any)
    }

    @Test
    fun sampleHistoryIsTenWeeksOfTheTemplates() = runTest {
        val templates = seedBuiltinsAndExamples()
        run(DebugSeeds.Requests(sampleHistory = true))

        val workouts = db.workoutDao().finished().sortedBy { it.startedAt }
        // Three a week (days ago 1, 3 and 5 of every week) over 71 days.
        assertEquals(30, workouts.size)
        assertEquals(Instant.parse("2026-08-08T18:00:00Z"), workouts.first().startedAt)
        assertEquals(Instant.parse("2026-10-14T18:25:00Z"), workouts.last().startedAt)
        assertEquals(templates.map { it.name }, workouts.take(3).map { it.name })
        assertTrue(workouts.all { it.templateID != null && it.endedAt != null && it.totalSets > 0 })

        // The first workout: squats at the bottom of their range, the plank as planned.
        val first = assertNotNull(db.workoutDao().getWithEntries(workouts.first().id))
        val squat = BuiltinExercises.exercise("barbell_back_squat")!!.exerciseID
        val squatSets = first.orderedEntries.first { it.entry.exerciseID == squat }.orderedSets
        assertEquals(List(3) { 60.0 }, squatSets.map { it.weightKg })
        assertEquals(List(3) { 8 }, squatSets.map { it.reps })
        assertEquals(templates[0].definition.exercises.size, first.entries.size)

        // "Last done" on every template is its newest sample workout.
        for (template in templates) {
            val newest = workouts.filter { it.templateID == template.id }.maxOf { it.startedAt }
            assertEquals(newest, db.templateDao().get(template.id)?.lastPerformedAt)
        }
        // Records were counted: the squat's first workout sets them all, later heavier ones beat them.
        val squatEntries = db.workoutDao().finishedEntriesOf(squat)
        assertTrue(squatEntries.count { it.entry.recordCount > 0 } > 1)

        // Once History has workouts, it does nothing.
        run(DebugSeeds.Requests(sampleHistory = true))
        assertEquals(30, db.workoutDao().finishedCount())
    }

    @Test
    fun sampleHistoryNeedsTemplates() = runTest {
        assertNull(DebugSeeds.insertSampleHistory(db, calendar, now))
        assertEquals(0, db.workoutDao().finishedCount())
    }

    @Test
    fun fullHistoryFillsHistoryToTheLimit() = runTest {
        seedBuiltinsAndExamples()
        run(DebugSeeds.Requests(fullHistory = true, sampleHistory = true))

        val workouts = db.workoutDao().finished()
        assertEquals(Limits.maxWorkouts, workouts.size)
        assertTrue(workouts.all { it.totalExercises == 5 && it.totalSets == 20 && it.templateID == null })
        assertEquals(Limits.maxWorkouts * 20, db.workoutDao().allSetValues().size)
        // One a day back from yesterday.
        assertEquals(Instant.parse("2026-10-14T18:00:00Z"), workouts.maxOf { it.startedAt })
        assertEquals(20, db.workoutDao().allEntryExerciseIds().toSet().size)
        val used = db.workoutDao().allEntryExerciseIds().first()
        assertTrue(db.workoutDao().finishedEntriesOf(used).any { it.entry.recordCount > 0 })
    }

    @Test
    fun timedHistoryIsHalfAYearOfRepsInTime() = runTest {
        run(DebugSeeds.Requests(timedHistory = true))

        assertEquals(90, db.workoutDao().finishedCount())
        val customs = db.exerciseDao().customs().associateBy { it.name }
        assertEquals(setOf("Тест отжимания", "Тест махи", "Тест стульчик"), customs.keys)
        val sets = db.workoutDao().allSetValues().groupBy { it.exerciseID }
        assertEquals(270, sets[customs.getValue("Тест отжимания").id]?.size)
        assertEquals(90, sets[customs.getValue("Тест махи").id]?.size)
        assertEquals(60, sets[customs.getValue("Тест стульчик").id]?.size)
        assertTrue(sets.getValue(customs.getValue("Тест стульчик").id).all { it.reps == null && it.seconds != null })
        assertTrue(sets.getValue(customs.getValue("Тест отжимания").id).all { it.reps != null && it.seconds != null })
    }

    @Test
    fun sampleScheduleCoversEveryState() = runTest {
        val templates = seedBuiltinsAndExamples()
        run(DebugSeeds.Requests(sampleHistory = true, sampleSchedule = true))

        val today = CalendarDay(now, calendar)
        val sessions = db.sessionDao().getAll()
        // 6 workouts counting for sessions (every fourth of the 9 past ones started on its own),
        // 3 missed, 2 today, Mon/Wed/Fri for two weeks, one without a template.
        assertEquals(18, sessions.size)
        val linked = db.workoutDao().finished().filter { it.sessionID != null }
        assertEquals(6, linked.size)
        assertEquals(6, db.workoutDao().linkedSessionIds(sessions.map { it.id }).size)
        assertEquals(3, sessions.count { it.day < today && it.id !in linked.map { w -> w.sessionID } })
        assertEquals(2, sessions.count { it.day == today })
        assertEquals(6, sessions.count { it.day > today && it.coachName == "Anna" })
        val swimming = sessions.single { it.templateID == null }
        assertEquals("Swimming", swimming.name)
        assertEquals(today.adding(3, calendar), swimming.day)
        assertEquals(7 * 60, swimming.minuteOfDay)
        assertTrue(sessions.filter { it.templateID != null }.all { s -> templates.any { it.id == s.templateID && it.name == s.name } })

        // Once there are sessions, it does nothing.
        assertEquals(0, DebugSeeds.insertSampleSchedule(db, calendar, now))
    }
}
