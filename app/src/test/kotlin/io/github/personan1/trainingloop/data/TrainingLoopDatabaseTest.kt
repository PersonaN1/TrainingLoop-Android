package io.github.personan1.trainingloop.data

import io.github.personan1.trainingloop.core.BuiltinExercises
import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.ExampleTemplates
import io.github.personan1.trainingloop.core.Muscle
import io.github.personan1.trainingloop.core.MuscleGroup
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.core.TemplateExercise
import io.github.personan1.trainingloop.core.TemplateItem
import io.github.personan1.trainingloop.core.TemplateSuperset
import java.time.Instant
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class TrainingLoopDatabaseTest {
    private lateinit var db: TrainingLoopDatabase
    private val workouts get() = db.workoutDao()

    @BeforeTest
    fun setUp() {
        db = inMemoryDatabase()
    }

    @AfterTest
    fun tearDown() = db.closeAndDrain()

    // ---- Exercises ----

    @Test
    fun builtinExerciseKeepsTheIosIdAndFields() = runTest {
        val builtin = BuiltinExercises.all.first()
        val row = ExerciseEntity.builtin(builtin, now = day(1))
        db.exerciseDao().insert(row)

        val stored = assertNotNull(db.exerciseDao().get(builtin.exerciseID))
        assertEquals(row, stored)
        assertEquals(builtin.key, stored.builtinKey)
        assertEquals(builtin.measure, stored.measure)
        assertEquals(Muscle.ordered(builtin.muscles, builtin.primaryGroup), stored.muscles)
        assertFalse(stored.isCustom)
        assertEquals(builtin.name("en"), stored.name("en"))
    }

    @Test
    fun idsAreStoredAsUppercaseStrings() = runTest {
        val row = customExercise()
        db.exerciseDao().insert(row)
        val cursor = db.openHelper.readableDatabase.query("SELECT id FROM exercise")
        cursor.use {
            assertTrue(it.moveToFirst())
            assertEquals(row.id.toString().uppercase(), it.getString(0))
        }
    }

    @Test
    fun unknownRawValuesFallBack() = runTest {
        val row = customExercise().copy(measureRaw = "future", primaryGroupRaw = "future", equipmentRaw = "cable",
            musclesRaw = listOf("future", Muscle.entries.first().rawValue))
        db.exerciseDao().insert(row)
        val stored = assertNotNull(db.exerciseDao().get(row.id))
        assertEquals(io.github.personan1.trainingloop.core.Measure.Reps, stored.measure)
        assertEquals(MuscleGroup.FullBody, stored.primaryGroup)
        assertEquals(io.github.personan1.trainingloop.core.Equipment.Machine, stored.equipment)
        assertEquals(listOf(Muscle.entries.first()), stored.muscles)
    }

    @Test
    fun exerciseFilters() = runTest {
        val dao = db.exerciseDao()
        val builtins = BuiltinExercises.all.take(3).map { ExerciseEntity.builtin(it) }
        dao.insertMissing(builtins)
        dao.insertMissing(builtins) // already there: kept, no error
        dao.update(builtins[0].copy(isHidden = true))
        val visibleCustom = customExercise("A")
        val archived = customExercise("B").copy(isArchived = true)
        dao.insert(visibleCustom)
        dao.insert(archived)

        assertEquals(5, dao.getAll().size)
        assertEquals(setOf(builtins[1].id, builtins[2].id, visibleCustom.id), dao.observeVisible().first().map { it.id }.toSet())
        assertEquals(listOf(builtins[0].id), dao.observeHiddenBuiltins().first().map { it.id })
        assertEquals(listOf(archived.id), dao.observeArchivedCustom().first().map { it.id })
        assertEquals(2, dao.customCount())
        assertEquals(3, dao.builtins().size)
        assertEquals(setOf(visibleCustom.id, archived.id), dao.getByIds(listOf(visibleCustom.id, archived.id)).map { it.id }.toSet())
    }

    // ---- Templates ----

    @Test
    fun templateDefinitionRoundTripsAsIosJson() = runTest {
        val example = ExampleTemplates.all(ExampleTemplates.Names("Full body", "Legs", "Home")).first()
        val template = TemplateEntity.create("Full body", example.definition, sortIndex = 0, exampleKey = example.key, now = day(1))
        db.templateDao().insert(template)

        val stored = assertNotNull(db.templateDao().get(template.id))
        assertEquals(template, stored)
        assertEquals(example.definition, stored.definition)
        assertEquals(listOf(template.id), db.templateDao().examples().map { it.id })
        assertTrue(db.templateDao().withoutExampleKey().isEmpty())
    }

    @Test
    fun damagedDefinitionReadsEmpty() {
        assertEquals(TemplateDefinition(), TemplateEntity(definitionData = "{not json").definition)
    }

    @Test
    fun templatesAreOrderedBySortIndexThenCreation() = runTest {
        val dao = db.templateDao()
        val b = TemplateEntity.create("B", TemplateDefinition(), sortIndex = 1, now = day(1))
        val a2 = TemplateEntity.create("A2", TemplateDefinition(), sortIndex = 0, now = day(3))
        val a1 = TemplateEntity.create("A1", TemplateDefinition(), sortIndex = 0, now = day(2))
        dao.insertAll(listOf(b, a2, a1))
        assertEquals(listOf("A1", "A2", "B"), dao.observeAll().first().map { it.name })
        assertEquals(1, dao.maxSortIndex())
        assertEquals(setOf("A1", "A2"), dao.namesExcept(b.id).toSet())
        dao.setLastPerformedAt(b.id, day(5))
        assertEquals(day(5), dao.get(b.id)?.lastPerformedAt)
    }

    // ---- Workouts ----

    private fun supersetDefinition(a: UUID, b: UUID, c: UUID) = TemplateDefinition(
        items = listOf(
            TemplateItem.Exercise(TemplateExercise(exerciseID = a, sets = listOf(PlannedSet(reps = 5, weightKg = 100.0)), restSeconds = 120)),
            TemplateItem.Superset(
                TemplateSuperset(
                    exercises = listOf(
                        TemplateExercise(exerciseID = b, sets = listOf(PlannedSet(reps = 10, weightKg = 20.0, right = PlannedSet.Side(reps = 8, weightKg = 20.0))), restSeconds = 0),
                        TemplateExercise(exerciseID = c, sets = listOf(PlannedSet(seconds = 30, bothSides = true), PlannedSet(seconds = 40)), restSeconds = 0),
                    ),
                    restWithinSeconds = 15,
                    restAfterSeconds = 90,
                ),
            ),
        ),
    )

    @Test
    fun workoutTreeRoundTripsToTheSameDefinition() = runTest {
        val (a, b, c) = List(3) { UUID.randomUUID() }
        val definition = supersetDefinition(a, b, c)
        val workout = db.insertFinishedWorkout(day(1), definition, name = "Mon")

        val stored = assertNotNull(workouts.getWithEntries(workout.id))
        assertEquals(workout, stored.workout)
        assertEquals(3, stored.entries.size)
        assertEquals(listOf(1, 2), stored.entryGroups.map { it.size })
        assertTrue(stored.definition.hasSameContent(definition))
        assertEquals(4, stored.workout.totalSets)
        assertEquals(3, stored.workout.totalExercises)
        // 5×100 + (10×20 + 8×20) for the split set; timed sets have no volume.
        assertEquals(500.0 + 360.0, stored.workout.totalVolumeKg)
        assertEquals(stored.totals, WorkoutTotals(860.0, 4, 3))
        assertEquals(3600, stored.workout.durationSeconds)
        // Sets repeat the exercise and the start.
        assertTrue(stored.entries.all { e -> e.sets.all { it.exerciseID == e.entry.exerciseID && it.workoutStartedAt == day(1) } })
    }

    @Test
    fun deletingAWorkoutCascadesToEntriesAndSets() = runTest {
        val id = UUID.randomUUID()
        val kept = db.insertFinishedWorkout(day(1), contents(id, 50.0, sets = 2))
        val gone = db.insertFinishedWorkout(day(2), contents(id, 60.0, sets = 3))

        workouts.deleteByIds(listOf(gone.id))

        assertNull(workouts.get(gone.id))
        assertEquals(1, count("workout_entry"))
        assertEquals(2, count("workout_set"))
        assertEquals(2, workouts.setsOfExercise(id).size)
        assertNotNull(workouts.getWithEntries(kept.id))
    }

    @Test
    fun replacingContentsDropsOldRowsAndKeepsNotesInOrder() = runTest {
        val (a, b) = List(2) { UUID.randomUUID() }
        val twice = TemplateDefinition(contents(a, 10.0).items + contents(b, 20.0).items + contents(a, 30.0).items)
        val workout = db.insertFinishedWorkout(day(1), twice)
        val first = assertNotNull(workouts.getWithEntries(workout.id))
        first.orderedEntries.forEachIndexed { index, entry -> workouts.setEntryNote(entry.entry.id, "note $index") }
        val withNotes = assertNotNull(workouts.getWithEntries(workout.id))

        // Edited: b removed, a twice stays.
        val edited = TemplateDefinition(contents(a, 11.0).items + contents(a, 31.0, sets = 2).items)
        val rows = workoutRows(workout.id, edited, workout.startedAt, workout.endedAt!!, withNotes.entryNotes)
        workouts.replaceContents(workout.withTotals(rows.totals), rows)

        val stored = assertNotNull(workouts.getWithEntries(workout.id))
        assertEquals(listOf("note 0", "note 2"), stored.orderedEntries.map { it.entry.note })
        assertEquals(2, count("workout_entry"))
        assertEquals(3, count("workout_set"))
        assertEquals(3, stored.workout.totalSets)
        assertTrue(workouts.setsOfExercise(b).isEmpty())
    }

    @Test
    fun historyPagesAreNewestFirstAndSkipTheRunningWorkout() = runTest {
        val id = UUID.randomUUID()
        val finished = (1..5).map { db.insertFinishedWorkout(day(it), contents(id, 10.0)) }
        db.insertFinishedWorkout(day(6), contents(id, 10.0), isActive = true)
        val newestFirst = finished.reversed().map { it.id }

        assertEquals(newestFirst.take(2), workouts.finishedPage(limit = 2, offset = 0).map { it.id })
        assertEquals(newestFirst.subList(2, 4), workouts.finishedPage(limit = 2, offset = 2).map { it.id })
        assertEquals(newestFirst.take(3), workouts.observeFinishedPage(3).first().map { it.id })
        assertEquals(newestFirst, workouts.observeFinished().first().map { it.id })
        assertEquals(5, workouts.finishedCount())
        assertEquals(finished.first().id, workouts.oldestFinished()?.id)
        assertEquals(1, workouts.active().size)
    }

    @Test
    fun exerciseHistorySkipsRunningWorkoutsAndGroupsByWorkout() = runTest {
        val (a, b) = List(2) { UUID.randomUUID() }
        val second = db.insertFinishedWorkout(day(2), TemplateDefinition(contents(a, 20.0).items + contents(b, 5.0).items + contents(a, 25.0, sets = 2).items))
        val first = db.insertFinishedWorkout(day(1), contents(a, 10.0))
        db.insertFinishedWorkout(day(3), contents(a, 99.0), isActive = true)

        val history = exerciseWorkouts(workouts.finishedEntriesOf(a), workouts.finishedSetsOfExercise(a))
        assertEquals(listOf(first.id, second.id), history.map { it.workoutId })
        assertEquals(listOf(20.0, 25.0, 25.0), history[1].sets.map { it.weightKg })
        assertEquals(2, history[1].entries.size)
        assertEquals(2, workouts.finishedWorkoutCountOf(a))
        assertTrue(workouts.hasEntries(b))
        assertFalse(workouts.hasEntries(UUID.randomUUID()))
        // recordHistory reads every workout, the running one too.
        assertEquals(5, workouts.setsOfExercise(a).size)
    }

    @Test
    fun latestSetsComeNewestFirstWithTheirEntryOrder() = runTest {
        val a = UUID.randomUUID()
        db.insertFinishedWorkout(day(1), contents(a, 10.0, sets = 2))
        db.insertFinishedWorkout(day(2), TemplateDefinition(contents(UUID.randomUUID(), 1.0).items + contents(a, 20.0, sets = 2).items))
        val latest = workouts.latestSetsOf(a)
        assertEquals(listOf(day(2), day(2), day(1), day(1)), latest.map { it.set.workoutStartedAt })
        assertEquals(listOf(1, 1, 0, 0), latest.map { it.entryOrder })
        assertEquals(listOf(0, 1, 0, 1), latest.map { it.set.order })
        assertEquals(2, workouts.latestSetsOf(a, limit = 2).size)
    }

    @Test
    fun weightHistoryAndSetValues() = runTest {
        val (weighted, bodyweight) = List(2) { UUID.randomUUID() }
        db.insertFinishedWorkout(day(1), TemplateDefinition(contents(weighted, 50.0).items + listOf(
            TemplateItem.Exercise(TemplateExercise(exerciseID = bodyweight, sets = listOf(PlannedSet(reps = 10)), restSeconds = 60)),
        )))
        assertEquals(listOf(weighted), workouts.exerciseIdsWithWeight(listOf(weighted, bodyweight)))
        val values = workouts.allSetValues()
        assertEquals(2, values.size)
        assertEquals(PlannedSet(reps = 5, weightKg = 50.0), values.first { it.exerciseID == weighted }.planned)
    }

    @Test
    fun entrySetCountsFeedTheSummaryFacts() = runTest {
        val legs = customExercise("Squat").copy(primaryGroupRaw = MuscleGroup.Legs.rawValue).withMuscles(listOf(Muscle.Quads))
        val inPeriod = db.insertFinishedWorkout(day(10), contents(legs.id, 50.0, sets = 3))
        db.insertFinishedWorkout(day(1), contents(legs.id, 50.0, sets = 4))

        val rows = workouts.entrySetCountsBetween(day(5), day(20))
        assertEquals(listOf(EntrySetCountRow(inPeriod.id, legs.id, 3)), rows)
        val facts = inPeriod.facts(mapOf(legs.id to legs.groupAndMuscles), rows)
        assertEquals(mapOf(MuscleGroup.Legs to 3), facts.setsByGroup)
        assertEquals(mapOf(Muscle.Quads to 3), facts.setsByMuscle)
        assertEquals(inPeriod.totalVolumeKg, facts.volumeKg)
        assertTrue(inPeriod.facts(null, rows).setsByGroup.isEmpty())
    }

    @Test
    fun mergeReassignsEntriesAndSets() = runTest {
        val (old, new) = List(2) { UUID.randomUUID() }
        db.insertFinishedWorkout(day(1), contents(old, 10.0, sets = 2))
        workouts.reassignEntries(old, new)
        workouts.reassignSets(old, new)
        assertFalse(workouts.hasEntries(old))
        assertEquals(2, workouts.setsOfExercise(new).size)
    }

    @Test
    fun recordCountsApplyAndSkipDeletedEntries() = runTest {
        val a = UUID.randomUUID()
        val workout = db.insertFinishedWorkout(day(1), contents(a, 10.0))
        val entry = workouts.entriesOf(workout.id).single()
        workouts.applyRecordCounts(mapOf(entry.id to 2, UUID.randomUUID() to 5))
        assertEquals(listOf(EntryRecordCount(entry.id, 2)), workouts.recordCountsOf(listOf(a)))
        assertEquals(2, workouts.getWithEntries(workout.id)?.recordCount)
    }

    @Test
    fun startTimesLastPerformedAndSessionLinks() = runTest {
        val template = UUID.randomUUID()
        val session = UUID.randomUUID()
        val a = UUID.randomUUID()
        val w1 = db.insertFinishedWorkout(day(1), contents(a, 1.0), templateID = template)
        db.insertFinishedWorkout(day(3), contents(a, 1.0), templateID = template, sessionID = session)
        db.insertFinishedWorkout(day(5), contents(a, 1.0), templateID = template, isActive = true)

        assertEquals(day(3), workouts.latestFinishedStart(template))
        assertNull(workouts.latestFinishedStart(UUID.randomUUID()))
        assertEquals(1, workouts.countStartingAt(day(1), exceptId = UUID.randomUUID()))
        assertEquals(0, workouts.countStartingAt(day(1), exceptId = w1.id))
        assertEquals(1, workouts.countLinkedTo(session))
        assertEquals(listOf(session), workouts.linkedSessionIds(listOf(session, UUID.randomUUID())))
        assertEquals(listOf(w1.id), workouts.unlinkedFinished(day(1, hour = 0), day(2, hour = 0)).map { it.id })
        workouts.setSession(w1.id, session)
        assertTrue(workouts.unlinkedFinished(day(1, hour = 0), day(2, hour = 0)).isEmpty())
    }

    @Test
    fun movingTheStartUpdatesTheSets() = runTest {
        val a = UUID.randomUUID()
        val workout = db.insertFinishedWorkout(day(1), contents(a, 1.0, sets = 2))
        workouts.setWorkoutStartedAt(workout.id, day(2))
        assertEquals(listOf(day(2), day(2)), workouts.setsOfExercise(a).map { it.workoutStartedAt })
    }

    @Test
    fun bySideFixMarksSets() = runTest {
        val a = UUID.randomUUID()
        val workout = db.insertFinishedWorkout(day(1), contents(a, 10.0, sets = 2))
        assertEquals(listOf(workout.id), workouts.workoutIdsWithSetsNotBySide(a))
        assertEquals(2, workouts.markSetsBySide(a))
        assertTrue(workouts.workoutIdsWithSetsNotBySide(a).isEmpty())
        // Both sides now: twice the volume.
        val stored = assertNotNull(workouts.getWithEntries(workout.id))
        assertEquals(200.0, stored.totals.volumeKg)
    }

    // ---- Sessions ----

    @Test
    fun sessionsByDayRangeAndTemplate() = runTest {
        val dao = db.sessionDao()
        val template = UUID.randomUUID()
        val mon = SessionEntity.create(CalendarDay(2026, 10, 5), name = "Legs", minuteOfDay = 18 * 60, templateID = template, now = day(1))
        val tue = SessionEntity.create(CalendarDay(2026, 10, 6), name = "Arms", now = day(1))
        val nov = SessionEntity.create(CalendarDay(2026, 11, 1), name = "Run", templateID = template, now = day(1))
        dao.insertAll(listOf(mon, tue, nov))

        assertEquals(mon, dao.get(mon.id))
        assertEquals(CalendarDay(2026, 10, 5), dao.get(mon.id)?.day)
        assertEquals(setOf(mon.id, tue.id), dao.between(CalendarDay(2026, 10, 1).key, CalendarDay(2026, 10, 31).key).map { it.id }.toSet())
        assertEquals(listOf(tue.id), dao.observeBetween(20261006, 20261006).first().map { it.id })
        assertEquals(2, dao.countForTemplate(template))

        dao.keepNames(template, "Full body")
        assertEquals(listOf("Full body", "Full body"), dao.forTemplate(template).map { it.name })
        assertEquals("Arms", dao.get(tue.id)?.name)

        val scheduled = mon.scheduled(listOf(CalendarDay(2026, 10, 5)))
        assertEquals(mon.id, scheduled.id)
        assertEquals(18 * 60, scheduled.minuteOfDay)
    }

    @Test
    fun instantsKeepMillisecondPrecision() = runTest {
        val precise = Instant.parse("2026-10-01T10:00:00.123456789Z")
        val session = SessionEntity.create(CalendarDay(2026, 10, 1), name = "X", now = precise)
        db.sessionDao().insert(session)
        assertEquals(precise.storedInstant(), db.sessionDao().get(session.id)?.createdAt)
    }

    private fun count(table: String): Int =
        db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table").use { it.moveToFirst(); it.getInt(0) }
}
