package io.github.personan1.trainingloop.data

import io.github.personan1.trainingloop.core.ActiveWorkout
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.ExerciseStats
import io.github.personan1.trainingloop.core.HistorySummary
import io.github.personan1.trainingloop.core.Limits
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.SummaryPeriod
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.core.TemplateExercise
import io.github.personan1.trainingloop.core.TemplateItem
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The repositories over an in-memory database, as iOS `TestStore` sets up a store: [addWorkout] and [edit] go
 * through the record editor's save (D16) and wait for the record recount.
 */
class RepositoryHarness(maxWorkouts: Int = Limits.maxWorkouts) {
    val db = inMemoryDatabase()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val recount = RecordRecount(db, scope)
    val workouts = WorkoutRepository(db, recount, maxWorkouts = maxWorkouts)
    val history = HistoryRepository(db)
    val exercises = ExerciseRepository(db, recount)
    val templates = TemplateRepository(db)

    suspend fun exercise(name: String = "Squat"): ExerciseEntity =
        customExercise(name).also { db.exerciseDao().insert(it) }

    suspend fun addWorkout(day: Int, exerciseID: UUID, weightKg: Double, reps: Int = 5, sets: Int = 1): WorkoutEntity {
        val workout = workouts.saveRecord(
            null, "Day $day", "", day(day), 3600,
            contents(exerciseID, weightKg, reps, sets), TemplateDefinition(),
        )
        recount.finish()
        return workout
    }

    suspend fun edit(id: UUID, exerciseID: UUID, weightKg: Double, day: Int? = null, reps: Int = 5, sets: Int = 1) {
        val record = assertNotNull(workouts.getWithEntries(id))
        workouts.saveRecord(
            id, record.workout.name, record.workout.note, day?.let(::day) ?: record.workout.startedAt,
            record.workout.durationSeconds, contents(exerciseID, weightKg, reps, sets), record.definition,
        )
        recount.finish()
    }

    suspend fun record(id: UUID): WorkoutWithEntries = assertNotNull(workouts.getWithEntries(id))

    suspend fun recordCount(id: UUID): Int = record(id).recordCount

    fun close() {
        scope.cancel()
        db.closeAndDrain()
    }
}

/** Editing, adding, moving and deleting past workouts (iOS EditingHistoryTests) and saving the running one (SavingWorkoutTests). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class WorkoutRepositoryTest {
    private lateinit var h: RepositoryHarness

    @BeforeTest
    fun setUp() {
        h = RepositoryHarness()
    }

    @AfterTest
    fun tearDown() = h.close()

    private suspend fun stats(id: UUID): ExerciseStats = h.history.exerciseHistory(id).stats

    // ---- EditingHistoryTests ----

    @Test
    fun editingEarlierWorkoutTakesLaterRecordsAway() = runTest {
        val squat = h.exercise()
        val first = h.addWorkout(1, squat.id, 60.0)
        val second = h.addWorkout(3, squat.id, 70.0)
        assertEquals(0, h.recordCount(first.id))
        assertTrue(h.recordCount(second.id) > 0)

        h.edit(first.id, squat.id, 80.0)

        assertEquals(0, h.recordCount(first.id))
        assertEquals(0, h.recordCount(second.id))
        val edited = h.record(first.id).workout
        assertEquals(400.0, edited.totalVolumeKg)
        assertEquals(1, edited.totalSets)
        val stats = stats(squat.id)
        assertEquals(80.0, stats.bestWeight?.value)
        assertEquals(edited.startedAt, stats.bestWeight?.date)
        assertEquals(2, stats.workoutCount)
    }

    @Test
    fun editingKeepsExerciseComment() = runTest {
        val squat = h.exercise()
        val workout = h.addWorkout(1, squat.id, 60.0)
        h.db.workoutDao().setEntryNote(h.record(workout.id).orderedEntries.first().entry.id, "Knee fine")

        h.edit(workout.id, squat.id, 65.0, sets = 2)

        assertEquals(listOf("Knee fine"), h.record(workout.id).orderedEntries.map { it.entry.note })
    }

    @Test
    fun editorChangesExerciseComment() = runTest {
        val squat = h.exercise()
        val workout = h.addWorkout(1, squat.id, 60.0)
        val definition = h.record(workout.id).definition
        h.workouts.saveRecord(
            workout.id, workout.name, workout.note, workout.startedAt, workout.durationSeconds,
            definition, definition, exerciseNotes = listOf("  Knee fine \n"),
        )
        assertEquals(listOf("Knee fine"), h.record(workout.id).orderedEntries.map { it.entry.note })

        h.workouts.saveRecord(
            workout.id, workout.name, workout.note, workout.startedAt, workout.durationSeconds,
            definition, definition, exerciseNotes = listOf(""),
        )
        assertEquals(listOf(""), h.record(workout.id).orderedEntries.map { it.entry.note })
        h.recount.finish()
    }

    @Test
    fun unchangedContentsKeepTheRows() = runTest {
        val squat = h.exercise()
        val workout = h.addWorkout(1, squat.id, 60.0)
        val before = h.record(workout.id).orderedEntries.map { it.entry.id }
        val definition = h.record(workout.id).definition
        h.workouts.saveRecord(workout.id, "Renamed", "Note", workout.startedAt, 1800, definition, definition)
        h.recount.finish()
        val after = h.record(workout.id)
        assertEquals(before, after.orderedEntries.map { it.entry.id })
        assertEquals("Renamed", after.workout.name)
        assertEquals(1800, after.workout.durationSeconds)
    }

    @Test
    fun editingLaterWorkoutGivesItRecords() = runTest {
        val squat = h.exercise()
        h.addWorkout(1, squat.id, 60.0)
        val second = h.addWorkout(3, squat.id, 55.0)
        assertEquals(0, h.recordCount(second.id))

        h.edit(second.id, squat.id, 62.5, sets = 2)

        assertTrue(h.recordCount(second.id) > 0)
        assertEquals(2, h.record(second.id).workout.totalSets)
        assertEquals(625.0, h.record(second.id).workout.totalVolumeKg)
        assertEquals(62.5, stats(squat.id).bestWeight?.value)
    }

    @Test
    fun movingWorkoutEarlierMovesRecords() = runTest {
        val squat = h.exercise()
        val first = h.addWorkout(2, squat.id, 70.0)
        val second = h.addWorkout(4, squat.id, 60.0)
        assertEquals(0, h.recordCount(first.id))
        assertEquals(0, h.recordCount(second.id))

        h.edit(second.id, squat.id, 60.0, day = 1)

        assertEquals(day(1), h.record(second.id).workout.startedAt)
        assertEquals(0, h.recordCount(second.id))
        assertTrue(h.recordCount(first.id) > 0)
        // The sets repeat the start time, so a moved workout's sets move with it.
        val sets = h.db.workoutDao().setsOfExercise(squat.id)
        assertEquals(setOf(day(1), day(2)), sets.map { it.workoutStartedAt }.toSet())
        assertEquals(listOf(day(1), day(2)), h.history.exerciseWorkouts(squat.id).map { it.startedAt })
    }

    @Test
    fun deletingWorkoutGivesLaterOneRecords() = runTest {
        val squat = h.exercise()
        h.addWorkout(1, squat.id, 60.0)
        val heavy = h.addWorkout(2, squat.id, 70.0)
        val third = h.addWorkout(3, squat.id, 65.0)
        assertEquals(0, h.recordCount(third.id))

        h.workouts.deleteWorkouts(listOf(heavy.id))
        h.recount.finish()

        assertTrue(h.recordCount(third.id) > 0)
        assertNull(h.workouts.get(heavy.id))
        assertTrue(h.db.workoutDao().setsOfExercise(squat.id).none { it.workoutStartedAt == day(2) })
        val stats = stats(squat.id)
        assertEquals(2, stats.workoutCount)
        assertEquals(65.0, stats.bestWeight?.value)
    }

    @Test
    fun deletingMoreWorkoutsThanOneIdListHoldsDeletesThemAll() = runTest {
        // History select-all: up to Limits.maxWorkouts IDs, more than old SQLite's 999 bound variables.
        val squat = h.exercise()
        val ids = (0 until 1500).map { n ->
            h.db.insertFinishedWorkout(day(1).plusSeconds(n * 60L), contents(squat.id, 60.0)).id
        }
        val kept = h.db.insertFinishedWorkout(day(20), contents(squat.id, 50.0))

        h.workouts.deleteWorkouts(ids)
        h.recount.finish()

        assertEquals(1, h.history.count())
        assertNotNull(h.workouts.get(kept.id))
        assertEquals(1, h.db.workoutDao().setsOfExercise(squat.id).size)
    }

    @Test
    fun workoutsOnSameMinuteGetDistinctStarts() = runTest {
        val squat = h.exercise()
        val first = h.addWorkout(1, squat.id, 60.0)
        val second = h.addWorkout(1, squat.id, 70.0)
        assertNotEquals(first.startedAt, second.startedAt)
        assertEquals(first.startedAt.plusSeconds(1), second.startedAt)
        assertTrue(h.recordCount(second.id) > 0)
    }

    @Test
    fun editedTotalsReachSummary() = runTest {
        val squat = h.exercise()
        val workout = h.addWorkout(1, squat.id, 60.0, sets = 3)
        h.edit(workout.id, squat.id, 100.0, sets = 3)
        val summary = h.history.summary(SummaryPeriod.Month, day(20), CoreCalendar(ZoneOffset.UTC))
        assertEquals(1, summary.workoutCount)
        assertEquals(1500.0, summary.volumeKg)
        assertEquals(3, summary.setsByGroup.first().sets)
    }

    // ---- History limit, "last done", Repeat ----

    @Test
    fun addingAtTheLimitIsRefused() = runTest {
        h.close()
        h = RepositoryHarness(maxWorkouts = 2)
        val squat = h.exercise()
        h.addWorkout(1, squat.id, 60.0)
        assertTrue(h.workouts.canAddRecord())
        assertNull(h.workouts.oldestWorkoutIfFull())
        h.addWorkout(2, squat.id, 60.0)
        assertTrue(!h.workouts.canAddRecord())
        assertEquals(day(1), h.workouts.oldestWorkoutIfFull()?.startedAt)
        assertFailsWith<HistoryFullException> { h.addWorkout(3, squat.id, 60.0) }
        assertEquals(2, h.workouts.finishedCount())
    }

    @Test
    fun lastPerformedFollowsHistory() = runTest {
        val squat = h.exercise()
        val template = assertNotNull(h.templates.save(null, "Legs", contents(squat.id, 50.0), "New Workout"))
        val early = h.db.insertFinishedWorkout(day(1), contents(squat.id, 50.0), templateID = template.id)
        val late = h.db.insertFinishedWorkout(day(5), contents(squat.id, 50.0), templateID = template.id)
        h.workouts.refreshLastPerformed(setOf(template.id))
        assertEquals(day(5), h.templates.get(template.id)?.lastPerformedAt)

        h.workouts.deleteWorkouts(listOf(late.id))
        assertEquals(day(1), h.templates.get(template.id)?.lastPerformedAt)
        h.workouts.deleteWorkouts(listOf(early.id))
        assertNull(h.templates.get(template.id)?.lastPerformedAt)
        h.recount.finish()
    }

    @Test
    fun editedRecordMovesLastPerformed() = runTest {
        val squat = h.exercise()
        val template = assertNotNull(h.templates.save(null, "Legs", contents(squat.id, 50.0), "New Workout"))
        val workout = h.db.insertFinishedWorkout(day(3), contents(squat.id, 50.0), templateID = template.id)
        h.edit(workout.id, squat.id, 55.0, day = 7)
        assertEquals(day(7), h.templates.get(template.id)?.lastPerformedAt)
    }

    @Test
    fun repeatKeepsTemplateOnlyWhileItExists() = runTest {
        val squat = h.exercise()
        val template = assertNotNull(h.templates.save(null, "Legs", contents(squat.id, 50.0), "New Workout"))
        val superset = TemplateDefinition(
            items = listOf(
                TemplateItem.Superset(
                    io.github.personan1.trainingloop.core.TemplateSuperset(
                        exercises = listOf(
                            TemplateExercise(exerciseID = squat.id, sets = listOf(PlannedSet(reps = 5, weightKg = 50.0)), restSeconds = 0),
                            TemplateExercise(exerciseID = squat.id, sets = listOf(PlannedSet(reps = 8)), restSeconds = 0),
                        ),
                        restWithinSeconds = 30,
                        restAfterSeconds = 120,
                    ),
                ),
            ),
        )
        val workout = h.db.insertFinishedWorkout(day(3), superset, name = "Legs", templateID = template.id)
        val plan = assertNotNull(h.workouts.repeatPlan(workout.id))
        assertEquals(template.id, plan.templateID)
        assertEquals("Legs", plan.name)
        assertTrue(plan.definition.hasSameContent(superset))

        h.templates.delete(listOf(template.id))
        assertNull(assertNotNull(h.workouts.repeatPlan(workout.id)).templateID)
    }

    // ---- SavingWorkoutTests ----

    private fun active(exerciseID: UUID, weightKg: Double, templateID: UUID?): ActiveWorkout =
        ActiveWorkout(contents(exerciseID, weightKg, sets = 3), "Legs", templateID, day(1), emptyMap())

    private fun ActiveWorkout.ticked(count: Int): ActiveWorkout {
        var workout = this
        val sets = items[0].exercises[0].sets
        sets.take(count).forEachIndexed { index, set ->
            workout = workout.updateSet(set.id) { it.copy(doneAt = startedAt.plusSeconds(60L * (index + 1))) }
        }
        return workout
    }

    @Test
    fun savesTickedSetsAsRecord() = runTest {
        val squat = h.exercise()
        val template = assertNotNull(h.templates.save(null, "Legs", contents(squat.id, 60.0, sets = 3), "New Workout"))
        val workout = active(squat.id, 60.0, template.id).ticked(1)
        val endedAt = workout.startedAt.plusSeconds(3600)

        val saved = assertNotNull(h.workouts.saveActive(workout, "Legs", "Felt good", endedAt))
        h.recount.finish()

        val all = h.db.workoutDao().finished()
        assertEquals(1, all.size)
        val record = h.record(saved.id)
        assertTrue(!record.workout.isActive)
        assertEquals("Legs", record.workout.name)
        assertEquals("Felt good", record.workout.note)
        assertEquals(template.id, record.workout.templateID)
        assertEquals(3600, record.workout.durationSeconds)
        // Only the ticked set is history.
        assertEquals(1, record.workout.totalSets)
        assertEquals(1, record.workout.totalExercises)
        assertEquals(300.0, record.workout.totalVolumeKg)
        val set = record.orderedEntries.first().orderedSets.single()
        assertEquals(PlannedSet(reps = 5, weightKg = 60.0), set.planned)
        assertEquals(squat.id, set.exerciseID)
        assertEquals(record.workout.startedAt, set.workoutStartedAt)
        assertEquals(workout.startedAt.plusSeconds(60), set.completedAt)
        assertEquals(record.workout.startedAt, h.templates.get(template.id)?.lastPerformedAt)
        // A first workout has nothing to beat.
        assertEquals(0, record.recordCount)
    }

    @Test
    fun exerciseCommentIsTrimmedAndSaved() = runTest {
        val squat = h.exercise()
        var workout = active(squat.id, 60.0, null).ticked(1)
        workout = workout.updateExercise(workout.items[0].exercises[0].id) { it.copy(note = " Knee fine \n") }
        val saved = assertNotNull(h.workouts.saveActive(workout, "Legs", "", workout.startedAt.plusSeconds(600)))
        assertEquals("Knee fine", h.record(saved.id).orderedEntries.first().entry.note)
        h.recount.finish()
    }

    @Test
    fun heavierWorkoutCountsRecords() = runTest {
        val squat = h.exercise()
        val first = active(squat.id, 60.0, null).ticked(3)
        h.workouts.saveActive(first, "Legs", "", first.startedAt.plusSeconds(3600))
        val second = ActiveWorkout(contents(squat.id, 70.0, sets = 3), "Legs", null, day(2), emptyMap()).ticked(3)
        h.workouts.saveActive(second, "Legs", "", second.startedAt.plusSeconds(3600))
        h.recount.finish()

        val records = h.db.workoutDao().finished().sortedBy { it.startedAt }
        assertEquals(2, records.size)
        assertEquals(0, h.recordCount(records.first().id))
        assertTrue(h.recordCount(records.last().id) > 0)
    }

    @Test
    fun nothingTickedSavesNothing() = runTest {
        val squat = h.exercise()
        val workout = active(squat.id, 60.0, null)
        assertNull(h.workouts.saveActive(workout, "Legs", "", workout.startedAt.plusSeconds(60)))
        assertEquals(0, h.db.workoutDao().finishedCount())
    }

    @Test
    fun savingAtTheLimitRemovesTheOldest() = runTest {
        h.close()
        h = RepositoryHarness(maxWorkouts = 1)
        val squat = h.exercise()
        val old = h.db.insertFinishedWorkout(day(1, hour = 8), contents(squat.id, 50.0))
        val workout = active(squat.id, 60.0, null).ticked(1)
        val saved = assertNotNull(h.workouts.saveActive(workout, "Legs", "", workout.startedAt.plusSeconds(600)))
        h.recount.finish()
        assertEquals(listOf(saved.id), h.db.workoutDao().finished().map { it.id })
        assertNull(h.workouts.get(old.id))
    }

    @Test
    fun updateTemplateAndSaveAsTemplate() = runTest {
        val squat = h.exercise()
        val template = assertNotNull(h.templates.save(null, "Legs", contents(squat.id, 60.0, sets = 3), "New Workout"))
        var workout = active(squat.id, 60.0, template.id).ticked(1)
        workout = workout.removeSet(workout.items[0].exercises[0].sets.last().id)
        h.workouts.saveActive(workout, "Legs", "", workout.startedAt.plusSeconds(600), updateTemplate = true)
        assertEquals(2, h.templates.get(template.id)?.definition?.exercises?.single()?.sets?.size)

        val free = ActiveWorkout(contents(squat.id, 40.0), "Free", null, day(4), emptyMap()).ticked(1)
        h.workouts.saveActive(free, "Free", "", free.startedAt.plusSeconds(600), saveAsTemplate = true)
        val created = h.templates.getAll().single { it.name == "Free" }
        assertEquals(1, created.sortIndex)
        assertEquals(day(4), created.lastPerformedAt)
        h.recount.finish()
    }

    @Test
    fun summaryCountsSetsOnlyInThePeriod() = runTest {
        val squat = h.exercise()
        h.db.insertFinishedWorkout(day(1), contents(squat.id, 60.0, sets = 2))
        h.db.insertFinishedWorkout(day(3), contents(squat.id, 70.0, sets = 3))
        h.db.insertFinishedWorkout(day(1).minusSeconds(40L * 86400), contents(squat.id, 70.0, sets = 4))
        val summary: HistorySummary = h.history.summary(SummaryPeriod.Month, day(20), CoreCalendar(ZoneOffset.UTC))
        assertEquals(2, summary.workoutCount)
        assertEquals(600.0 + 1050.0, summary.volumeKg)
        assertEquals(5, summary.setsByGroup.first().sets)
    }
}
