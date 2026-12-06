package io.github.personan1.trainingloop.ui.history

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ApplicationProvider
import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.MuscleGroup
import io.github.personan1.trainingloop.core.SummaryPeriod
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.data.AppSettingsValues
import io.github.personan1.trainingloop.data.RepositoryHarness
import io.github.personan1.trainingloop.data.SessionEntity
import io.github.personan1.trainingloop.data.SessionRepository
import io.github.personan1.trainingloop.data.TEST_SDK
import io.github.personan1.trainingloop.data.contents
import io.github.personan1.trainingloop.data.day
import io.github.personan1.trainingloop.data.insertFinishedWorkout
import io.github.personan1.trainingloop.ui.templates.PickerTarget
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The History list, the record screen and the record editor over an in-memory database. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class HistoryViewModelsTest {
    private lateinit var h: RepositoryHarness
    private val store = ViewModelStore()
    private val calendar = CoreCalendar(ZoneOffset.UTC)
    private val now: Instant = day(20)
    private val settings = flowOf(AppSettingsValues())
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

    private inline fun <reified T : ViewModel> create(noinline make: () -> T): T =
        ViewModelProvider.create(store, viewModelFactory { initializer { make() } })[T::class.java.name + store.keys().size, T::class]

    private suspend fun <T> Flow<T>.await(predicate: (T) -> Boolean): T = withTimeout(5_000) { first(predicate) }

    private fun history() = create {
        HistoryViewModel(HistoryStore(h.db), h.history, h.workouts, h.exercises, settings, calendar = { calendar }, now = { now })
    }

    private fun sessions() = SessionRepository(h.db, calendar = { calendar }, now = { now })

    private fun record(id: UUID, running: Flow<Boolean> = WorkoutRecordViewModel.NoWorkout) = create {
        WorkoutRecordViewModel(id, h.workouts, sessions(), h.exercises, settings, running, calendar = { calendar })
    }

    private fun editor(id: UUID?) = create {
        RecordEditorViewModel(id, h.workouts, h.exercises, settings, freeName = "Free Workout", now = { now })
    }

    // ---- History list ----

    @Test
    fun listShowsFinishedWorkoutsNewestFirstByDay() = runBlocking {
        val squat = h.exercise("Squat")
        h.addWorkout(10, squat.id, 100.0, sets = 3)
        h.addWorkout(12, squat.id, 110.0)
        h.db.insertFinishedWorkout(day(12, hour = 8), contents(squat.id, 50.0), name = "Morning")
        h.db.insertFinishedWorkout(day(13), TemplateDefinition(), name = "Running", isActive = true)
        val vm = history()
        val list = vm.list.await { it.loaded && it.totalCount == 3 }
        assertEquals(listOf("Day 12", "Morning", "Day 10"), list.rows.map { it.name })
        assertEquals(listOf(2, 1), list.days.map { it.rows.size })
        assertFalse(list.hasMore)
        assertNull(list.placesLeft)
        assertTrue(list.canAdd)
        assertEquals(1500.0, list.rows.last().volumeKg)
        assertEquals(listOf(squat.id), list.rows.first().exerciseIds)
    }

    @Test
    fun selectAllThenDeleteRemovesTheWorkouts() = runBlocking {
        val squat = h.exercise("Squat")
        h.addWorkout(10, squat.id, 100.0)
        h.addWorkout(11, squat.id, 100.0)
        val vm = history()
        vm.list.await { it.totalCount == 2 && it.rows.size == 2 }
        vm.startSelecting()
        vm.toggleAll()
        assertEquals(2, vm.selection.value.selected.size)
        vm.setMode(HistoryMode.Summary)
        assertEquals(HistoryMode.Records, vm.mode.value, "no mode switch while selecting")
        vm.deleteSelected()
        vm.list.await { it.totalCount == 0 }
        assertFalse(vm.selection.value.active)
    }

    @Test
    fun selectAllCoversWorkoutsNotLoadedYet() = runBlocking {
        val squat = h.exercise("Squat")
        val total = HistoryStore.PAGE + 5
        repeat(total) { i -> h.db.insertFinishedWorkout(day(1).plusSeconds(i * 60L), contents(squat.id, 50.0), name = "W$i") }
        val vm = history()
        val list = vm.list.await { it.totalCount == total }
        assertEquals(HistoryStore.PAGE, list.rows.size, "one page read")
        vm.allIds.await { it.size == total }
        vm.startSelecting()
        vm.toggleAll()
        assertEquals(total, vm.selection.value.selected.size, "iOS selects all of History, not the rows shown")
        assertTrue(vm.selection.value.allSelected(vm.allIds.value))
        // Delete (N) of a part: select mode stays while older workouts remain.
        vm.toggleAll()
        list.rows.take(3).forEach { vm.toggle(it.id) }
        vm.deleteSelected()
        assertTrue(vm.selection.value.active)
        vm.list.await { it.totalCount == total - 3 }
        // All of them: the mode ends.
        vm.allIds.await { it.size == total - 3 }
        vm.toggleAll()
        vm.deleteSelected()
        assertFalse(vm.selection.value.active)
        vm.list.await { it.totalCount == 0 && it.rows.isEmpty() }
        Unit
    }

    @Test
    fun aDeletedRowLeavesTheListAtOnce() = runBlocking {
        val squat = h.exercise("Squat")
        val first = h.addWorkout(10, squat.id, 100.0)
        h.addWorkout(11, squat.id, 100.0)
        val vm = history()
        vm.list.await { it.rows.size == 2 }
        vm.delete(listOf(first.id))
        // Left out at once, and it stays out once the database is read again.
        assertEquals(listOf("Day 11"), vm.list.await { it.rows.size == 1 }.rows.map { it.name })
        assertEquals(1, vm.list.value.totalCount)
        withTimeout(5_000) { while (h.db.workoutDao().finishedCount() != 1) yield() }
        assertEquals(listOf("Day 11"), vm.list.await { it.totalCount == 1 }.rows.map { it.name })
    }

    @Test
    fun rowsCarryExercisesInOrderAndTheRecordCount() = runBlocking {
        val squat = h.exercise("Squat")
        val bench = h.exercise("Bench")
        val two = TemplateDefinition(items = contents(bench.id, 40.0).items + contents(squat.id, 60.0).items)
        h.db.insertFinishedWorkout(day(5), two, name = "Two")
        val vm = history()
        val row = vm.list.await { it.rows.isNotEmpty() }.rows.single()
        assertEquals(listOf(bench.id, squat.id), row.exerciseIds)
        assertEquals(h.record(row.id).entries.sumOf { it.entry.recordCount }, row.recordCount)
    }

    @Test
    fun exportCountComesWithoutTheText() = runBlocking {
        val squat = h.exercise("Squat")
        h.addWorkout(3, squat.id, 100.0)
        h.addWorkout(19, squat.id, 100.0)
        val vm = history()
        val week = exportInterval(ExportPeriod.Week, day(1).atZone(ZoneOffset.UTC).toLocalDate(), day(1).atZone(ZoneOffset.UTC).toLocalDate(), now, calendar)
        assertEquals(1, vm.exportCount(week))
        assertEquals(2, vm.exportCount(null))
    }

    @Test
    fun deletingOneKeepsTheOthersSelectable() = runBlocking {
        val squat = h.exercise("Squat")
        val first = h.addWorkout(10, squat.id, 100.0)
        val second = h.addWorkout(11, squat.id, 100.0)
        val vm = history()
        vm.list.await { it.rows.size == 2 }
        vm.startSelecting()
        vm.toggle(first.id)
        vm.toggle(second.id)
        vm.delete(listOf(first.id))
        vm.list.await { it.rows.size == 1 }
        // The selection follows the list in its own collector: wait for it rather than read it right away.
        val selection = vm.selection.await { first.id !in it.selected }
        assertEquals(setOf(second.id), selection.selected.toSet())
    }

    @Test
    fun shareTextHoldsTheChosenWorkoutsOldestFirst() = runBlocking {
        val squat = h.exercise("Squat")
        val first = h.addWorkout(10, squat.id, 100.0)
        val second = h.addWorkout(11, squat.id, 100.0)
        val vm = history()
        vm.list.await { it.rows.size == 2 }
        vm.lookup.await { it[squat.id] != null }
        val text = assertNotNull(vm.shareText(listOf(second.id, first.id), HistoryTextExport(resources)))
        assertTrue(text.indexOf("Day 10") in 0 until text.indexOf("Day 11"), text)
        assertTrue("Squat" in text, text)
        assertNull(vm.shareText(listOf(UUID.randomUUID()), HistoryTextExport(resources)))
    }

    @Test
    fun exportRecordsFollowTheInterval() = runBlocking {
        val squat = h.exercise("Squat")
        h.addWorkout(3, squat.id, 100.0)
        h.addWorkout(19, squat.id, 100.0)
        val vm = history()
        val week = exportInterval(ExportPeriod.Week, day(1).atZone(ZoneOffset.UTC).toLocalDate(), day(1).atZone(ZoneOffset.UTC).toLocalDate(), now, calendar)
        assertEquals(listOf("Day 19"), vm.exportRecords(week).map { it.workout.name })
        assertEquals(2, vm.exportRecords(null).size)
    }

    @Test
    fun summaryIsWorkedOutForTheChosenPeriod() = runBlocking {
        val squat = h.exercise("Squat")
        h.addWorkout(19, squat.id, 100.0, sets = 2)
        val vm = history()
        // Worked out only while the Summary shows.
        vm.list.await { it.loaded }
        assertTrue(vm.summaries.value.isEmpty())
        vm.setMode(HistoryMode.Summary)
        val month = vm.summaries.await { SummaryPeriod.Month in it }.getValue(SummaryPeriod.Month).summary
        assertEquals(1, month.workoutCount)
        assertEquals(1000.0, month.volumeKg)
        vm.setPeriod(SummaryPeriod.Year)
        val year = vm.summaries.await { SummaryPeriod.Year in it }.getValue(SummaryPeriod.Year).summary
        assertEquals(1, year.workoutCount)
    }

    /** A view model whose zone, clock and day signal the test moves (the app's `DayClock`). */
    private class Clock(var calendar: CoreCalendar, var now: Instant) {
        val changes = MutableStateFlow(0)

        fun move(calendar: CoreCalendar = this.calendar, now: Instant = this.now) {
            this.calendar = calendar
            this.now = now
            changes.value += 1
        }
    }

    private fun history(clock: Clock) = create {
        HistoryViewModel(
            HistoryStore(h.db), h.history, h.workouts, h.exercises, settings,
            calendar = { clock.calendar }, now = { clock.now }, dayChanges = clock.changes,
        )
    }

    @Test
    fun listIsGroupedAgainInANewTimeZoneAndDay() = runBlocking {
        val squat = h.exercise("Squat")
        h.db.insertFinishedWorkout(day(12, hour = 1), contents(squat.id, 50.0), name = "Night")
        h.db.insertFinishedWorkout(day(11, hour = 22), contents(squat.id, 50.0), name = "Evening")
        val clock = Clock(calendar, day(12))
        val vm = history(clock)
        val utc = vm.list.await { it.loaded && it.rows.size == 2 }
        assertEquals(2, utc.days.size)
        assertEquals(day(12).atZone(ZoneOffset.UTC).toLocalDate(), utc.today)
        // Moscow: 22:00 UTC on the 11th is 01:00 on the 12th, the same day as the other.
        val moscow = java.time.ZoneId.of("Europe/Moscow")
        clock.move(calendar = CoreCalendar(moscow))
        val moved = vm.list.await { it.zone == moscow }
        assertEquals(listOf(2), moved.days.map { it.rows.size })
        assertEquals(day(12, hour = 0).atZone(moscow).toLocalDate().atStartOfDay(moscow).toInstant(), moved.days.single().date)
        // Past midnight: today moves with the clock.
        clock.move(now = day(13, hour = 6))
        assertEquals(day(13).atZone(moscow).toLocalDate(), vm.list.await { it.today.dayOfMonth == 13 }.today)
    }

    @Test
    fun summaryIsWorkedOutAgainInANewWeek() = runBlocking {
        val squat = h.exercise("Squat")
        // 2026-10-19 is a Monday; the 20th a Tuesday.
        h.addWorkout(19, squat.id, 100.0)
        val clock = Clock(calendar, day(20))
        val vm = history(clock)
        vm.setPeriod(SummaryPeriod.Week)
        vm.setMode(HistoryMode.Summary)
        val before = vm.summaries.await { SummaryPeriod.Week in it }.getValue(SummaryPeriod.Week)
        assertEquals(1, before.summary.workoutCount)
        assertEquals(day(20), before.now)
        // The app stays alive into the next week: the summary is of the new (empty) week, drawn against its now.
        clock.move(now = day(26, hour = 9))
        val after = vm.summaries.await { it[SummaryPeriod.Week]?.now == day(26, hour = 9) }.getValue(SummaryPeriod.Week)
        assertEquals(0, after.summary.workoutCount)
        assertEquals(day(26, hour = 0), after.summary.interval.start)
    }

    @Test
    fun summaryFollowsAnEditedMuscleGroup() = runBlocking {
        val squat = h.exercise("Squat")
        h.addWorkout(19, squat.id, 100.0, sets = 3)
        val vm = history()
        vm.setMode(HistoryMode.Summary)
        val legs = vm.summaries.await { it[SummaryPeriod.Month]?.summary?.setsByGroup?.isNotEmpty() == true }
        assertEquals(MuscleGroup.Legs, legs.getValue(SummaryPeriod.Month).summary.setsByGroup.single().group)
        // Only the exercise changes, no workout table: the summary is still worked out again.
        h.db.exerciseDao().update(squat.copy(primaryGroupRaw = MuscleGroup.Shoulders.rawValue))
        val shoulders = vm.summaries.await { month ->
            month[SummaryPeriod.Month]?.summary?.setsByGroup?.map { it.group } == listOf(MuscleGroup.Shoulders)
        }
        assertEquals(3, shoulders.getValue(SummaryPeriod.Month).summary.setsByGroup.single().sets)
    }

    // ---- Record screen ----

    @Test
    fun recordLoadsAndGoesMissingWhenDeleted() = runBlocking {
        val squat = h.exercise("Squat")
        val workout = h.addWorkout(10, squat.id, 100.0)
        val vm = record(workout.id)
        val loaded = vm.record.await { it is RecordLoad.Loaded } as RecordLoad.Loaded
        assertEquals("Day 10", loaded.record.workout.name)
        assertTrue(vm.canRepeat.value)
        vm.delete()
        assertTrue(vm.deleted)
        vm.record.await { it is RecordLoad.Missing }
        assertNull(h.workouts.getWithEntries(workout.id))
    }

    @Test
    fun repeatIsOffWhileAWorkoutRuns() = runBlocking {
        val squat = h.exercise("Squat")
        val workout = h.addWorkout(10, squat.id, 100.0)
        val running = MutableStateFlow(true)
        val vm = record(workout.id, running)
        assertFalse(vm.canRepeat.value)
        running.value = false
        vm.canRepeat.await { it }
        Unit
    }

    @Test
    fun countingForASessionAndBack() = runBlocking {
        val squat = h.exercise("Squat")
        val workout = h.addWorkout(19, squat.id, 100.0)
        val session = SessionEntity.create(CalendarDay(day(18), calendar), "Legs")
        h.db.sessionDao().insert(session)
        val vm = record(workout.id)
        vm.sessionLink.await { it.canLink }
        vm.openCandidates()
        val candidates = vm.candidates.await { it != null }!!
        assertEquals(listOf("Legs"), candidates.map { it.title })
        vm.link(session.id)
        assertNull(vm.candidates.value)
        val linked = vm.sessionLink.await { it.linked != null }.linked!!
        assertEquals(session.id, linked.session.id)
        assertTrue(linked.moved, "the session is a day before the workout")
        vm.link(null)
        vm.sessionLink.await { it.linked == null && it.canLink }
        Unit
    }

    // ---- Record editor ----

    @Test
    fun addingAPastWorkout() = runBlocking {
        val squat = h.exercise("Squat")
        val vm = editor(null)
        val start = vm.state.value
        assertTrue(start.loaded)
        assertEquals(now.minusSeconds(3600), start.startedAt)
        assertEquals(3600, start.durationSeconds)
        assertFalse(start.canSave)
        vm.applyPick(PickerTarget.Add.requestKey, listOf(squat.id))
        val picked = vm.state.await { it.draft.items.isNotEmpty() }
        val item = picked.draft.exercises.single()
        vm.setComment(item.id, "felt easy")
        vm.saveDuration(45 * 60)
        vm.setStartedAt(now.plusSeconds(600))
        assertEquals(now, vm.state.value.startedAt, "not in the future")
        vm.save()
        vm.closeEvents.await { true }
        val saved = h.db.workoutDao().finishedPage(10, 0).single()
        assertEquals("Free Workout", saved.name)
        assertEquals(45 * 60, saved.durationSeconds)
        assertEquals("felt easy", h.record(saved.id).orderedEntriesNotes().single())
    }

    @Test
    fun editingARecordKeepsItsCommentsAndName() = runBlocking {
        val squat = h.exercise("Squat")
        val workout = h.addWorkout(10, squat.id, 100.0, sets = 2)
        val first = h.record(workout.id)
        h.db.workoutDao().setEntryNote(first.entries.single().entry.id, "knees out")
        val vm = editor(workout.id)
        val loaded = vm.state.await { it.loaded }
        assertEquals("Day 10", loaded.name)
        assertEquals(listOf("knees out"), loaded.notes.values.toList())
        assertFalse(loaded.hasChanges)
        val item = loaded.draft.exercises.single()
        vm.addSet(item.id)
        vm.setName("  ")
        vm.setNote("good")
        assertTrue(vm.state.value.hasChanges)
        vm.save()
        vm.closeEvents.await { true }
        val saved = h.record(workout.id)
        assertEquals("Day 10", saved.workout.name, "a blank name keeps the old one")
        assertEquals("good", saved.workout.note)
        assertEquals(3, saved.workout.totalSets)
        assertEquals("knees out", saved.orderedEntriesNotes().single())
    }

    @Test
    fun recordEditorReordersAndMergesKeepingComments() = runBlocking {
        val squat = h.exercise("Squat")
        val bench = h.exercise("Bench")
        val row = h.exercise("Row")
        val vm = editor(null)
        vm.applyPick(PickerTarget.Add.requestKey, listOf(squat.id, bench.id, row.id))
        val picked = vm.state.await { it.draft.exercises.size == 3 }.draft.exercises
        val (sq, be, ro) = picked.map { it.id }
        vm.setComment(ro, "row first")
        vm.startSelecting()
        assertTrue(vm.state.value.selecting)
        // Row dragged to the top.
        vm.dragRow(ro, sq)
        assertEquals(listOf(ro, sq, be), vm.state.value.flatRows.map { it.exercise.id })
        vm.finishDrag()
        assertEquals(listOf(row.id, squat.id, bench.id), vm.state.value.draft.exercises.map { it.exerciseID })
        assertNull(vm.state.value.dragOrder)
        // TalkBack's "Move down": Squat after Bench.
        vm.moveRowBy(sq, 1)
        assertEquals(listOf(ro, be, sq), vm.state.value.draft.exercises.map { it.id })
        // Row and Squat are not neighbours.
        vm.toggleSelected(ro)
        vm.toggleSelected(sq)
        vm.merge()
        assertNotNull(vm.state.value.mergeError)
        vm.dismissMergeError()
        vm.toggleSelected(sq)
        vm.toggleSelected(be)
        vm.merge()
        val merged = vm.state.value
        assertFalse(merged.selecting)
        val superset = assertNotNull(merged.draft.items[0] as? io.github.personan1.trainingloop.core.TemplateItem.Superset).superset
        assertEquals(listOf(ro, be), superset.exercises.map { it.id })
        assertEquals("row first", merged.notes[ro], "comments follow their exercise")
        vm.save()
        vm.closeEvents.await { true }
        val saved = h.record(h.db.workoutDao().finishedPage(10, 0).single().id)
        assertEquals(listOf("row first", "", ""), saved.orderedEntriesNotes())
    }

    @Test
    fun editorOfADeletedRecordCloses() = runBlocking {
        val vm = editor(UUID.randomUUID())
        vm.closeEvents.await { true }
        assertFalse(vm.state.value.loaded)
    }

    // ---- Pure parts ----

    @Test
    fun exportDatesAreWholeDaysInclusive() {
        val from = day(5).atZone(ZoneOffset.UTC).toLocalDate()
        val interval = assertNotNull(exportInterval(ExportPeriod.Dates, from, from.plusDays(2), now, calendar))
        assertEquals(calendar.startOf(from), interval.start)
        assertEquals(calendar.startOf(from.plusDays(3)), interval.end)
        // To before From counts as From alone.
        val reversed = assertNotNull(exportInterval(ExportPeriod.Dates, from, from.minusDays(3), now, calendar))
        assertEquals(calendar.startOf(from.plusDays(1)), reversed.end)
        assertNull(exportInterval(ExportPeriod.All, from, from, now, calendar))
    }

    @Test
    fun historyDaysGroupByLocalDay() {
        fun row(at: Instant) = HistoryRow(UUID.randomUUID(), "W", at, 60, 0.0, 0, emptyList())
        val rows = listOf(row(day(12, hour = 23)), row(day(12, hour = 1)), row(day(11, hour = 23)))
        assertEquals(listOf(2, 1), historyDays(rows, ZoneOffset.UTC).map { it.rows.size })
        // Three hours east, 23:00 UTC is the next day.
        assertEquals(listOf(1, 2), historyDays(rows, ZoneOffset.ofHours(3)).map { it.rows.size })
    }
}

private fun io.github.personan1.trainingloop.data.WorkoutWithEntries.orderedEntriesNotes(): List<String> =
    entries.sortedBy { it.entry.order }.map { it.entry.note }
