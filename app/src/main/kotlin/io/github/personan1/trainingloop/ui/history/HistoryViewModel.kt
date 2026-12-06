package io.github.personan1.trainingloop.ui.history

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.HistorySummary
import io.github.personan1.trainingloop.core.Limits
import io.github.personan1.trainingloop.core.SummaryPeriod
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.data.AppSettingsValues
import io.github.personan1.trainingloop.data.ExerciseRepository
import io.github.personan1.trainingloop.data.HistoryRepository
import io.github.personan1.trainingloop.data.WorkoutRepository
import io.github.personan1.trainingloop.data.device
import io.github.personan1.trainingloop.ui.common.ExerciseLookup
import io.github.personan1.trainingloop.ui.common.ListSelection
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.withIndex
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Records or Summary under the title (DESIGN V9). */
enum class HistoryMode { Records, Summary }

/** What the History list shows (iOS `HistoryView` queries and state). */
@Immutable
data class HistoryListState(
    /** False until the first page is read. */
    val loaded: Boolean = false,
    /** Finished workouts in all of History. */
    val totalCount: Int = 0,
    /** The rows read so far, newest first. */
    val rows: List<HistoryRow> = emptyList(),
    /** The zone the rows are grouped by days in; the day titles are formatted in it too. */
    val zone: ZoneId = ZoneId.systemDefault(),
    /** Today in [zone], for "Today" and "Yesterday": read again with the zone on a new day (`DayClock`). */
    val today: LocalDate = LocalDate.now(zone),
    /** A delete from here is still being written: no page is read (it could hold only rows on their way out). */
    val deleteInProgress: Boolean = false,
) {
    val days: List<HistoryDay> get() = historyDays(rows, zone)

    /** The lazy list's items: a title per day, then its rows with their place in the day's card. */
    val items: List<HistoryItem> by lazy(LazyThreadSafetyMode.NONE) { historyItems(rows, zone) }

    val ids: List<UUID> get() = rows.map { it.id }

    /** More rows than shown: a spinner at the end reads the next page. */
    val hasMore: Boolean get() = !deleteInProgress && rows.size < totalCount

    /** "N places left" from [Limits.historyWarningFrom] (SPEC D16). */
    val placesLeft: Int? get() = if (totalCount >= Limits.historyWarningFrom) (Limits.maxWorkouts - totalCount).coerceAtLeast(0) else null

    /** "+" adds a workout by hand below the History limit (D16). */
    val canAdd: Boolean get() = loaded && totalCount < Limits.maxWorkouts
}

/**
 * A summary with the moment and calendar it was worked out for: its labels, the current bar and the month calendar
 * are drawn against them, not against the clock at drawing time, so they never disagree with its numbers.
 */
@Immutable
data class ShownSummary(val summary: HistorySummary, val now: Instant, val calendar: CoreCalendar)

/** One item of the History list, with a stable [key] and a [contentType] for the lazy list. */
@Immutable
sealed interface HistoryItem {
    val key: Any
    val contentType: String

    data class Day(val date: Instant) : HistoryItem {
        override val key: Any = "day-${date.toEpochMilli()}"
        override val contentType: String get() = "day"
    }

    /** [first] and [last] round the corners of the day's card. */
    data class Row(val row: HistoryRow, val first: Boolean, val last: Boolean) : HistoryItem {
        override val key: Any get() = row.id
        override val contentType: String get() = "row"
    }
}

/** [historyDays] flattened into lazy-list items. */
fun historyItems(rows: List<HistoryRow>, zone: ZoneId = ZoneId.systemDefault()): List<HistoryItem> {
    val result = ArrayList<HistoryItem>(rows.size + rows.size / 2 + 1)
    for (day in historyDays(rows, zone)) {
        result += HistoryItem.Day(day.date)
        day.rows.forEachIndexed { index, row -> result += HistoryItem.Row(row, first = index == 0, last = index == day.rows.lastIndex) }
    }
    return result
}

/**
 * The rows read so far: what [HistoryViewModel] pages and refreshes. [pending]: workouts deleted here whose delete
 * is not written yet; [totalCount] still counts them, loaded or not. Kept with the rows so that the read after the
 * delete and the end of [pending] land in one write, and the count is never off by them in between.
 */
internal data class HistoryWindow(
    val loaded: Boolean = false,
    val totalCount: Int = 0,
    val rows: List<HistoryRow> = emptyList(),
    val pending: Set<UUID> = emptySet(),
) {
    /**
     * The list as shown: [gone] (deleted here, maybe not written yet) left out at once, as the iOS row goes at once,
     * in [zone] with [today].
     */
    fun shown(gone: Set<UUID>, zone: ZoneId, today: LocalDate): HistoryListState {
        if (gone.isEmpty()) return HistoryListState(loaded, totalCount, rows, zone, today)
        val shownRows = rows.filter { it.id !in gone }
        // While a delete is written, the count still holds all its workouts, the ones never loaded too (iOS
        // `deleteWorkouts` changes the query at once: the count and "places left" are right at once).
        val total = if (pending.isEmpty()) {
            totalCount - (rows.size - shownRows.size)
        } else {
            (totalCount - pending.size).coerceAtLeast(shownRows.size)
        }
        return HistoryListState(loaded, total, shownRows, zone, today, deleteInProgress = pending.isNotEmpty())
    }

    companion object {
        /**
         * The window a read gives: [rows], then the count. Deletes the count already lacks ([HistoryStore.CountRead.gone])
         * leave [pending] and the rows with it (the rows may have been read just before they were written): any read,
         * the change tracker's too, may run before the delete's own, and must not take them off the count again.
         */
        fun read(rows: List<HistoryRow>, count: HistoryStore.CountRead, pending: Set<UUID>): HistoryWindow {
            val kept = if (count.gone.isEmpty()) rows else rows.filter { it.id !in count.gone }
            return HistoryWindow(loaded = true, totalCount = count.count, rows = kept, pending = pending - count.gone)
        }
    }
}

/**
 * The History tab (iOS `HistoryView`, SPEC D11, D12, D16, DESIGN V9): the finished workouts by day, read a page
 * at a time; select mode with Share (N) and Delete (N); delete one; the summary for the current week, month or
 * year.
 *
 * Paging (TECH T12): the first page, then a page after the last row on each "load more" (keyset; the rows read
 * stay). After a change to History (an edit, a recount of records, a save, a delete) the loaded window, newest
 * through the last row, is read again once: changes are gathered while a read runs, never cancel it, and changes
 * to sets alone are skipped. Reads and pages take turns, so a page never lands on a stale window.
 *
 * Select All picks every finished workout, loaded or not, as on iOS (`allIDs` is every workout of the query).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModel(
    private val store: HistoryStore,
    private val history: HistoryRepository,
    private val workouts: WorkoutRepository,
    exercises: ExerciseRepository,
    settings: Flow<AppSettingsValues>,
    private val calendar: () -> CoreCalendar = { CoreCalendar.device() },
    private val now: () -> Instant = Instant::now,
    /**
     * Emits when the day, time zone or first weekday may have changed (`DayClock.day`): the list is grouped again
     * and the summary worked out again for the new day, as iOS reads `Calendar.current` and `.now` when drawing.
     */
    dayChanges: Flow<Any?> = flowOf(Unit),
) : ViewModel() {
    private val window = MutableStateFlow(HistoryWindow())

    /** Tables changed since the last read; the initial emission names all of them. */
    private val dirty = MutableStateFlow<Set<String>>(emptySet())
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val reading = Mutex()
    private var loadingMore = false

    private val _mode = MutableStateFlow(HistoryMode.Records)
    val mode: StateFlow<HistoryMode> = _mode.asStateFlow()

    private val _selection = MutableStateFlow(ListSelection<UUID>())
    val selection: StateFlow<ListSelection<UUID>> = _selection.asStateFlow()

    private val _period = MutableStateFlow(SummaryPeriod.Month)
    val period: StateFlow<SummaryPeriod> = _period.asStateFlow()

    /** A period shows its last summary until a new one is ready (iOS `summaries`). */
    private val _summaries = MutableStateFlow<Map<SummaryPeriod, ShownSummary>>(emptyMap())
    val summaries: StateFlow<Map<SummaryPeriod, ShownSummary>> = _summaries.asStateFlow()

    /** The day and calendar the list and summary are read for; a new value when [dayChanges] brings a change. */
    private val days = dayChanges.map { calendar().let { it to it.localDate(now()) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, calendar().let { it to it.localDate(now()) })

    val unit: StateFlow<WeightUnit> =
        settings.map { it.weightUnit }.stateIn(viewModelScope, SharingStarted.Eagerly, WeightUnit.Kg)

    /** All exercises, archived and hidden included: old workouts may use them. */
    val lookup: StateFlow<ExerciseLookup> =
        exercises.observeAll().map(::ExerciseLookup).stateIn(viewModelScope, SharingStarted.Eagerly, ExerciseLookup.Empty)

    // Numbered: a StateFlow drops a value equal to the last one, and every change is `Unit`.
    private val changes = store.changes().withIndex().map { it.index }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Deleted here and maybe not gone from the last read yet: left out at once, as the iOS row goes at once. */
    private val deleting = MutableStateFlow<Set<UUID>>(emptySet())

    // The zone and today are read on every emission, so a workout saved after midnight lands under "Today".
    val list: StateFlow<HistoryListState> = combine(window, deleting, days) { state, gone, _ ->
        val calendar = calendar()
        state.shown(gone, calendar.zone, calendar.localDate(now()))
    }.stateIn(viewModelScope, SharingStarted.Eagerly, HistoryListState())

    /** Every finished workout's ID, for Select All and Delete (N) over all of History (iOS `allIDs`). */
    val allIds: StateFlow<Set<UUID>> = combine(changes, deleting) { change, gone -> change to gone }
        .mapLatest { (change, gone) -> if (change == null) emptySet() else store.allIds() - gone }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    init {
        viewModelScope.launch {
            store.tableChanges().collect { tables ->
                dirty.update { it + tables }
                wake.trySend(Unit)
            }
        }
        viewModelScope.launch {
            for (signal in wake) {
                val tables = dirty.getAndUpdate { emptySet() }
                if (tables.isNotEmpty()) reading.withLock { sync(tables) }
            }
        }
        // Items deleted elsewhere (from the record screen) leave the selection.
        viewModelScope.launch {
            allIds.drop(1).collect { ids -> _selection.update { it.retain(ids) } }
        }
        // The summary of the chosen period, worked out again after every change (iOS `.task(id:)` + didSave).
        viewModelScope.launch {
            // Only while the Summary shows (iOS `HistorySummaryView.task`): a hidden one is not worked out on
            // every edit. Coming back to it works it out again. A new day, week or month ([days]) works it out
            // for the new period; exercise edits (groups and muscles) are among the [changes].
            combine(_period, changes, _mode, days) { period, change, mode, _ -> Triple(period, change, mode) }
                .mapLatest { (period, change, mode) ->
                    if (change == null || mode != HistoryMode.Summary) return@mapLatest
                    val at = now()
                    val calendar = calendar()
                    val summary = history.summary(period, at, calendar)
                    _summaries.update { it + (period to ShownSummary(summary, at, calendar)) }
                }
                .collect {}
        }
    }

    fun setMode(mode: HistoryMode) {
        if (_selection.value.active) return
        _mode.value = mode
    }

    fun setPeriod(period: SummaryPeriod) {
        _period.value = period
    }

    /** The spinner at the end of the list came into view (iOS `shownCount += page`): the next page is added. */
    fun loadMore() {
        val state = list.value
        if (!state.loaded || !state.hasMore || loadingMore) return
        loadingMore = true
        viewModelScope.launch {
            try {
                reading.withLock { appendPage() }
            } finally {
                loadingMore = false
            }
        }
    }

    /**
     * Reads what [tables] changed: the first page at first, else the loaded window. [written]: a delete from here
     * that is now written; it leaves [HistoryWindow.pending] in the same write as the rows and count read after it.
     */
    private suspend fun sync(tables: Set<String>, written: Set<UUID> = emptySet()) {
        val current = window.value
        if (!current.loaded || current.rows.isEmpty()) {
            val rows = store.rows(HistoryStore.PAGE)
            val read = store.countWithPending { window.value.pending }
            window.update { HistoryWindow.read(rows, read, it.pending - written) }
            return
        }
        val workoutsChanged = HistoryStore.WORKOUT in tables
        val entriesChanged = HistoryStore.ENTRY in tables
        if (!workoutsChanged && !entriesChanged) return
        val rows = store.refresh(current.rows.last(), current.rows, entriesChanged)
        // Read after the rows, so the two agree even when one write is still on its way as a later change.
        val read = store.countWithPending { window.value.pending }
        window.update { HistoryWindow.read(rows, read, it.pending - written) }
    }

    private suspend fun appendPage() {
        val current = window.value
        if (!current.loaded || current.rows.size >= current.totalCount) return
        val last = current.rows.lastOrNull()
        if (last == null) {
            val count = store.count()
            val rows = store.rows(HistoryStore.PAGE)
            window.update { it.copy(totalCount = count, rows = rows) }
            return
        }
        val page = store.rowsAfter(last, HistoryStore.PAGE)
        if (page.isEmpty()) {
            // Nothing after the last row: the count was ahead of the rows; a change on its way reads both again.
            val count = store.count().coerceAtMost(current.rows.size)
            window.update { it.copy(totalCount = count) }
            return
        }
        window.update { it.copy(rows = current.rows + page) }
    }

    // ---- Selection (iOS selectionToolbar) ----

    fun startSelecting() {
        if (list.value.rows.isEmpty()) return
        _selection.value = _selection.value.start()
    }

    fun finishSelecting() {
        _selection.value = _selection.value.finish()
    }

    fun toggle(id: UUID) = _selection.update { it.toggle(id) }

    fun toggleAll() = _selection.update { it.toggleAll(allIds.value) }

    /** Delete (N) confirmed. */
    fun deleteSelected() {
        val selection = _selection.value
        val ids = selection.selected
        if (ids.isEmpty()) return
        _selection.value = selection.afterDelete(ids, allIds.value)
        delete(ids)
    }

    /** One workout from the row's swipe or long-press menu, after "Delete this workout?". */
    fun delete(ids: Collection<UUID>) {
        val gone = ids.toSet()
        deleting.update { it + gone }
        window.update { it.copy(pending = it.pending + gone) }
        viewModelScope.launch {
            // IDs are never reused, so they stay left out; only a failed delete shows them again.
            try {
                withContext(NonCancellable) { workouts.deleteWorkouts(gone.toList()) }
            } catch (error: Exception) {
                deleting.update { it - gone }
                window.update { it.copy(pending = it.pending - gone) }
                if (error is kotlinx.coroutines.CancellationException) throw error
                return@launch
            }
            // Written: the window and count read after the delete, and the end of pending, in one write.
            try {
                reading.withLock { sync(setOf(HistoryStore.WORKOUT, HistoryStore.ENTRY), written = gone) }
            } finally {
                window.update { it.copy(pending = it.pending - gone) }
            }
        }
    }

    /** How many workouts [interval] holds (all of History for null), read without their sets: shown at once. */
    suspend fun exportCount(interval: io.github.personan1.trainingloop.core.DateInterval?): Int =
        if (interval == null) store.count() else store.between(interval.start, interval.end).size

    /** The export sheet's workouts: whole records of [interval], oldest first; all of History for null. */
    suspend fun exportRecords(interval: io.github.personan1.trainingloop.core.DateInterval?) =
        store.recordsBetween(interval?.start, interval?.end)

    /** Share (N): the chosen workouts as one text, oldest first (SPEC D12; iOS `DeferredText.workouts`). */
    suspend fun shareText(ids: Collection<UUID>, export: HistoryTextExport): String? {
        val records = store.withEntries(ids)
        if (records.isEmpty()) return null
        return export.period(records, lookup.value, unit.value, interval = null)
    }
}
