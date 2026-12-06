package io.github.personan1.trainingloop.ui.history

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ApplicationProvider
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.data.AppSettingsValues
import io.github.personan1.trainingloop.data.RepositoryHarness
import io.github.personan1.trainingloop.data.TEST_SDK
import io.github.personan1.trainingloop.data.contents
import io.github.personan1.trainingloop.data.day
import io.github.personan1.trainingloop.data.definition
import io.github.personan1.trainingloop.data.insertFinishedWorkout
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** History paging (TECH T12): pages are added by keyset, and the loaded window follows changes. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class HistoryPagingTest {
    private lateinit var h: RepositoryHarness
    private val store = ViewModelStore()
    private val calendar = CoreCalendar(ZoneOffset.UTC)
    private val settings = flowOf(AppSettingsValues())
    private val page = HistoryStore.PAGE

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

    private fun history(): HistoryViewModel =
        ViewModelProvider.create(store, viewModelFactory { initializer { HistoryViewModel(HistoryStore(h.db), h.history, h.workouts, h.exercises, settings, calendar = { calendar }, now = { day(20) }) } })[
            "history" + store.keys().size, HistoryViewModel::class,
        ]

    private suspend fun <T> Flow<T>.await(predicate: (T) -> Boolean): T = withTimeout(10_000) { first(predicate) }

    /** [count] workouts a minute apart from day 1, the newest last; or all at one time with [sameTime]. */
    private suspend fun insert(count: Int, exerciseID: UUID, sameTime: Boolean = false): List<UUID> = List(count) { i ->
        val at = if (sameTime) day(1) else day(1).plusSeconds(i * 60L)
        h.db.insertFinishedWorkout(at, contents(exerciseID, 50.0), name = "W$i").id
    }

    /** The whole History in list order, read in one go. */
    private suspend fun allInOrder(): List<UUID> = HistoryStore(h.db).rows(10_000).map { it.id }

    @Test
    fun loadMoreAddsTheNextPageAndKeepsTheRowsRead() = runBlocking {
        val squat = h.exercise("Squat")
        insert(2 * page + 10, squat.id)
        val vm = history()
        val first = vm.list.await { it.loaded }
        assertEquals(page, first.rows.size)
        vm.loadMore()
        val second = vm.list.await { it.rows.size == 2 * page }
        // The first page is not read again: the same row objects.
        first.rows.forEachIndexed { i, row -> assertSame(row, second.rows[i]) }
        vm.loadMore()
        val all = vm.list.await { it.rows.size == 2 * page + 10 }
        assertFalse(all.hasMore)
        assertEquals(allInOrder(), all.ids)
        // Nothing more to read.
        vm.loadMore()
        assertEquals(all, vm.list.value)
    }

    @Test
    fun pagesFollowTheIdOrderWhenStartTimesTie() = runBlocking {
        val squat = h.exercise("Squat")
        val ids = insert(page + 30, squat.id, sameTime = true)
        val vm = history()
        vm.list.await { it.loaded }
        vm.loadMore()
        val list = vm.list.await { it.rows.size == ids.size }
        assertEquals(ids.size, list.ids.toSet().size, "no row twice")
        assertEquals(allInOrder(), list.ids)
    }

    @Test
    fun anEditInsideTheWindowShowsWithoutLosingPages() = runBlocking {
        val squat = h.exercise("Squat")
        insert(page + 50, squat.id)
        val vm = history()
        vm.list.await { it.loaded }
        vm.loadMore()
        val loaded = vm.list.await { it.rows.size == page + 50 }
        // A row on the second page is renamed through the record editor's save.
        val deep = loaded.rows[page + 10]
        val record = h.record(deep.id)
        h.workouts.saveRecord(deep.id, "Renamed", "", record.workout.startedAt, record.workout.durationSeconds, record.definition, record.definition)
        h.recount.finish()
        val after = vm.list.await { list -> list.rows.any { it.name == "Renamed" } }
        assertEquals(page + 50, after.rows.size, "the window stays as deep as it was")
        assertEquals(deep.id, after.rows[page + 10].id)
        assertSame(loaded.rows[0], after.rows[0], "unchanged rows stay the same objects")
    }

    @Test
    fun newWorkoutsComeInAndDeletedOnesGo() = runBlocking {
        val squat = h.exercise("Squat")
        insert(page + 5, squat.id)
        val vm = history()
        val first = vm.list.await { it.loaded }
        // A newer workout lands at the top; the window grows by it.
        val added = h.addWorkout(25, squat.id, 80.0)
        val withNew = vm.list.await { it.totalCount == page + 6 && it.rows.firstOrNull()?.id == added.id }
        assertEquals(page + 1, withNew.rows.size)
        assertEquals(first.rows.last().id, withNew.rows.last().id)
        // One deleted from elsewhere (the record screen) leaves.
        val gone = withNew.rows[3].id
        h.workouts.deleteWorkouts(listOf(gone))
        val afterDelete = vm.list.await { list -> list.rows.none { it.id == gone } }
        assertEquals(page + 5, afterDelete.totalCount)
        assertEquals(page, afterDelete.rows.size)
        // The rest still pages in, each once.
        vm.loadMore()
        val all = vm.list.await { !it.hasMore }
        assertEquals(allInOrder(), all.ids)
    }

    @Test
    fun aRowMovedPastTheWindowComesBackOnItsPage() = runBlocking {
        val squat = h.exercise("Squat")
        insert(page + 20, squat.id)
        val vm = history()
        val first = vm.list.await { it.loaded }
        // The newest workout is dated before all others: it leaves the loaded window for the last page.
        val moved = first.rows.first()
        val record = h.record(moved.id)
        h.workouts.saveRecord(moved.id, record.workout.name, "", day(1).minusSeconds(3600), record.workout.durationSeconds, record.definition, record.definition)
        h.recount.finish()
        val after = vm.list.await { list -> list.rows.none { it.id == moved.id } }
        assertEquals(page - 1, after.rows.size)
        assertTrue(after.hasMore)
        vm.loadMore()
        val all = vm.list.await { !it.hasMore }
        assertEquals(moved.id, all.rows.last().id)
        assertEquals(allInOrder(), all.ids)
    }

    @Test
    fun deletingTheWholeWindowReadsTheNextRows() = runBlocking {
        val squat = h.exercise("Squat")
        insert(page + 3, squat.id)
        val vm = history()
        val first = vm.list.await { it.loaded }
        h.workouts.deleteWorkouts(first.ids)
        val left = vm.list.await { it.totalCount == 3 }
        // The spinner shows while rows are missing and its load reads them.
        if (left.rows.size < 3) vm.loadMore()
        assertEquals(allInOrder(), vm.list.await { it.rows.size == 3 }.ids)
    }

    @Test
    fun aDeleteOfUnloadedRowsCountsThemGoneWhileItIsWritten() = runBlocking {
        val squat = h.exercise("Squat")
        insert(page + 40, squat.id)
        val vm = history()
        val first = vm.list.await { it.loaded }
        assertTrue(first.hasMore)
        // Select All, keep two loaded rows, Delete (N): most of what goes was never loaded.
        val kept = first.ids.take(2).toSet()
        val doomed = vm.allIds.await { it.size == page + 40 } - kept
        // A transaction held on another thread keeps the delete from being written.
        val holding = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val holder = Thread {
            val db = h.db.openHelper.writableDatabase
            db.beginTransaction()
            holding.countDown()
            release.await()
            db.endTransaction()
        }.apply { start() }
        holding.await()
        vm.delete(doomed)
        val during = vm.list.value
        release.countDown()
        holder.join()
        assertEquals(kept, during.ids.toSet())
        assertEquals(2, during.totalCount, "the unloaded rows being deleted are not counted")
        assertFalse(during.hasMore, "no page of rows on their way out is read")
        // Written: the same from the store.
        val after = vm.list.await { it.rows.size == 2 && !it.deleteInProgress }
        assertEquals(2, after.totalCount)
        assertFalse(after.hasMore)
        assertEquals(kept, after.ids.toSet())
    }

    /**
     * The change tracker's read can run after the delete is written but before the delete's own read: the count it
     * reads already lacks the workout, so the workout must leave pending with it, never be taken off twice.
     */
    @Test
    fun theCountNeverDropsTwiceForOneDelete() = runBlocking {
        val squat = h.exercise("Squat")
        val ids = insert(5, squat.id)
        val vm = history()
        vm.list.await { it.loaded && it.totalCount == 5 }
        val seen = java.util.Collections.synchronizedList(mutableListOf<Int>())
        val watcher = launch(Dispatchers.Unconfined) { vm.list.collect { seen += it.totalCount } }
        vm.delete(listOf(ids.first()))
        vm.list.await { it.totalCount == 4 && !it.deleteInProgress }
        watcher.cancel()
        assertTrue(seen.all { it >= 4 }, "counts seen: $seen")
    }

    /** STAT-3, step by step: whichever read comes first, the count goes from N to N-1 once. */
    @Test
    fun aReadAfterTheDeleteIsWrittenTakesItOffTheCountOnce() {
        val rows = List(5) { i -> HistoryRow(UUID.randomUUID(), "W$i", day(10 - i), 60, 0.0, 0, emptyList()) }
        val doomed = setOf(rows[1].id)
        val zone = ZoneOffset.UTC
        val today = java.time.LocalDate.of(2026, 10, 20)
        // Deleted here, not written yet: N-1 at once.
        val before = HistoryWindow(loaded = true, totalCount = 5, rows = rows, pending = doomed)
        assertEquals(4, before.shown(doomed, zone, today).totalCount)
        // A read whose count was taken before the write still holds the workout as pending.
        val early = HistoryWindow.read(rows, HistoryStore.CountRead(5, gone = emptySet()), before.pending)
        assertEquals(4, early.shown(doomed, zone, today).totalCount)
        // The change tracker's read: rows from just before the write, the count from after it.
        val tracker = HistoryWindow.read(rows, HistoryStore.CountRead(4, gone = doomed), before.pending)
        val shown = tracker.shown(doomed, zone, today)
        assertEquals(4, shown.totalCount)
        assertEquals(rows.map { it.id } - doomed, shown.ids)
        assertFalse(shown.deleteInProgress)
        // Then the delete's own read.
        val own = HistoryWindow.read(rows - rows[1], HistoryStore.CountRead(4, gone = emptySet()), tracker.pending - doomed)
        assertEquals(4, own.shown(doomed, zone, today).totalCount)
    }

    @Test
    fun countWithPendingNamesTheDeletesItAlreadyLacks() = runBlocking {
        val squat = h.exercise("Squat")
        val (kept, gone) = insert(2, squat.id)
        h.workouts.deleteWorkouts(listOf(gone))
        val read = HistoryStore(h.db).countWithPending { setOf(kept, gone) }
        assertEquals(1, read.count)
        assertEquals(setOf(gone), read.gone)
        assertEquals(emptySet(), HistoryStore(h.db).countWithPending { emptySet() }.gone)
    }

    @Test
    fun recordCountsFollowARecount() = runBlocking {
        val squat = h.exercise("Squat")
        insert(page + 2, squat.id)
        val vm = history()
        vm.list.await { it.loaded }
        vm.loadMore()
        val before = vm.list.await { it.rows.size == page + 2 }
        // A recount writes only workout_entry: the row on the second page shows its new 🏆.
        val deep = before.rows[page + 1]
        val entry = h.db.workoutDao().entriesOf(deep.id).single()
        h.db.workoutDao().setRecordCount(entry.id, 7)
        val after = vm.list.await { list -> list.rows[page + 1].recordCount == 7 }
        assertEquals(deep.id, after.rows[page + 1].id)
        assertEquals(page + 2, after.rows.size)
    }

    @Test
    fun aRunningWorkoutStaysOut() = runBlocking {
        val squat = h.exercise("Squat")
        insert(3, squat.id)
        val vm = history()
        vm.list.await { it.rows.size == 3 }
        h.db.insertFinishedWorkout(day(15), TemplateDefinition(), name = "Running", isActive = true)
        val other = h.addWorkout(14, squat.id, 60.0)
        val list = vm.list.await { list -> list.rows.any { it.id == other.id } }
        assertEquals(4, list.totalCount)
        assertTrue(list.rows.none { it.name == "Running" })
    }

    // ---- HistoryStore ----

    @Test
    fun refreshReadsEntriesOnlyWhenTheyChanged() = runBlocking {
        val squat = h.exercise("Squat")
        h.addWorkout(10, squat.id, 100.0)
        val store = HistoryStore(h.db)
        val rows = store.rows(page)
        val row = rows.single()
        // An entry's 🏆 changes behind the list's back.
        val entry = h.db.workoutDao().entriesOf(row.id).single()
        h.db.workoutDao().setRecordCount(entry.id, row.recordCount + 5)
        val kept = store.refresh(row, rows, entriesChanged = false).single()
        assertSame(row, kept, "workout changes alone keep the entries read before")
        val read = store.refresh(row, rows, entriesChanged = true).single()
        assertEquals(row.recordCount + 5, read.recordCount)
        assertEquals(row.exerciseIds, read.exerciseIds)
    }

    @Test
    fun rowsAfterContinuesTheOrder() = runBlocking {
        val squat = h.exercise("Squat")
        insert(7, squat.id, sameTime = true)
        insert(5, squat.id)
        val store = HistoryStore(h.db)
        val all = store.rows(100).map { it.id }
        val pieces = mutableListOf<HistoryRow>()
        pieces += store.rows(4)
        while (true) {
            val next = store.rowsAfter(pieces.last(), 4)
            if (next.isEmpty()) break
            pieces += next
        }
        assertEquals(all, pieces.map { it.id })
    }

    // ---- Items and texts ----

    @Test
    fun itemsGiveEachDayATitleAndItsCardCorners() {
        fun row(at: Instant) = HistoryRow(UUID.randomUUID(), "W", at, 60, 0.0, 0, emptyList())
        val rows = listOf(row(day(12, hour = 19)), row(day(12, hour = 8)), row(day(11)))
        val items = historyItems(rows, ZoneOffset.UTC)
        assertEquals(listOf("day", "row", "row", "day", "row"), items.map { it.contentType })
        val cards = items.filterIsInstance<HistoryItem.Row>().map { it.first to it.last }
        assertEquals(listOf(true to false, false to true, true to true), cards)
        assertEquals(items.size, items.map { it.key }.toSet().size, "keys are unique")
        assertEquals(rows[0].id, items[1].key)
    }

    @Test
    fun listTextsMatchHistoryFormat() {
        val resources = ApplicationProvider.getApplicationContext<Context>().resources
        val zone = ZoneId.of("Europe/Moscow")
        val format = HistoryListFormat(resources, zone)
        val now = day(20)
        for ((seconds, volume) in listOf(0 to 0.0, 59 to 12.5, 3120 to 4220.0, 3600 to 100_000.0, 9480 to 1.4)) {
            val row = HistoryRow(UUID.randomUUID(), "W", day(5, hour = 6), seconds, volume, 0, emptyList())
            for (unit in WeightUnit.entries) {
                assertEquals(HistoryFormat.meta(resources, row, unit, zone), format.meta(row, unit))
            }
        }
        for (date in listOf(now, now.minusSeconds(86_400), day(3), Instant.parse("2025-03-01T10:00:00Z"))) {
            assertEquals(HistoryFormat.day(resources, date, now, zone), format.day(date, now))
        }
    }
}
