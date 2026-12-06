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
import io.github.personan1.trainingloop.ui.common.ExerciseLookup
import io.github.personan1.trainingloop.ui.common.ListSelection
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.withIndex
import kotlinx.coroutines.launch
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
    val zone: ZoneId = ZoneId.systemDefault(),
) {
    val days: List<HistoryDay> get() = historyDays(rows, zone)

    val ids: List<UUID> get() = rows.map { it.id }

    /** More rows than shown: a spinner at the end reads the next page. */
    val hasMore: Boolean get() = rows.size < totalCount

    /** "N places left" from [Limits.historyWarningFrom] (SPEC D16). */
    val placesLeft: Int? get() = if (totalCount >= Limits.historyWarningFrom) (Limits.maxWorkouts - totalCount).coerceAtLeast(0) else null

    /** "+" adds a workout by hand below the History limit (D16). */
    val canAdd: Boolean get() = loaded && totalCount < Limits.maxWorkouts
}

/**
 * The History tab (iOS `HistoryView`, SPEC D11, D12, D16, DESIGN V9): the finished workouts by day, read a page
 * at a time; select mode with Share (N) and Delete (N); delete one; the summary for the current week, month or
 * year. Everything is read again after any change to History (an edit, a recount of records, a save).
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
    private val calendar: () -> CoreCalendar = { CoreCalendar.current() },
    private val now: () -> Instant = Instant::now,
) : ViewModel() {
    private val pages = MutableStateFlow(1)

    private val _mode = MutableStateFlow(HistoryMode.Records)
    val mode: StateFlow<HistoryMode> = _mode.asStateFlow()

    private val _selection = MutableStateFlow(ListSelection<UUID>())
    val selection: StateFlow<ListSelection<UUID>> = _selection.asStateFlow()

    private val _period = MutableStateFlow(SummaryPeriod.Month)
    val period: StateFlow<SummaryPeriod> = _period.asStateFlow()

    /** A period shows its last summary until a new one is ready (iOS `summaries`). */
    private val _summaries = MutableStateFlow<Map<SummaryPeriod, HistorySummary>>(emptyMap())
    val summaries: StateFlow<Map<SummaryPeriod, HistorySummary>> = _summaries.asStateFlow()

    val unit: StateFlow<WeightUnit> =
        settings.map { it.weightUnit }.stateIn(viewModelScope, SharingStarted.Eagerly, WeightUnit.Kg)

    /** All exercises, archived and hidden included: old workouts may use them. */
    val lookup: StateFlow<ExerciseLookup> =
        exercises.observeAll().map(::ExerciseLookup).stateIn(viewModelScope, SharingStarted.Eagerly, ExerciseLookup.Empty)

    // Numbered: a StateFlow drops a value equal to the last one, and every change is `Unit`.
    private val changes = store.changes().withIndex().map { it.index }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Deleted here and maybe not gone from the last read yet: left out at once, as the iOS row goes at once. */
    private val deleting = MutableStateFlow<Set<UUID>>(emptySet())

    private val read: Flow<HistoryListState> = combine(changes, pages) { change, count -> change to count }
        .mapLatest { (change, count) ->
            if (change == null) return@mapLatest null
            HistoryListState(
                loaded = true,
                totalCount = store.count(),
                rows = store.rows(count * HistoryStore.PAGE),
                zone = calendar().zone,
            )
        }
        .map { it ?: HistoryListState() }

    val list: StateFlow<HistoryListState> = combine(read, deleting) { state, gone ->
        if (gone.isEmpty()) return@combine state
        val rows = state.rows.filter { it.id !in gone }
        state.copy(rows = rows, totalCount = state.totalCount - (state.rows.size - rows.size))
    }.stateIn(viewModelScope, SharingStarted.Eagerly, HistoryListState())

    /** Every finished workout's ID, for Select All and Delete (N) over all of History (iOS `allIDs`). */
    val allIds: StateFlow<Set<UUID>> = combine(changes, deleting) { change, gone -> change to gone }
        .mapLatest { (change, gone) -> if (change == null) emptySet() else store.allIds() - gone }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    init {
        // Items deleted elsewhere (from the record screen) leave the selection.
        viewModelScope.launch {
            allIds.drop(1).collect { ids -> _selection.update { it.retain(ids) } }
        }
        // The summary of the chosen period, worked out again after every change (iOS `.task(id:)` + didSave).
        viewModelScope.launch {
            // Only while the Summary shows (iOS `HistorySummaryView.task`): a hidden one is not worked out on
            // every edit. Coming back to it works it out again.
            combine(_period, changes, _mode) { period, change, mode -> Triple(period, change, mode) }
                .mapLatest { (period, change, mode) ->
                    if (change == null || mode != HistoryMode.Summary) return@mapLatest
                    val summary = history.summary(period, now(), calendar())
                    _summaries.update { it + (period to summary) }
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

    /** The spinner at the end of the list came into view (iOS `shownCount += page`). */
    fun loadMore() {
        val state = list.value
        if (!state.loaded || !state.hasMore) return
        val needed = state.rows.size / HistoryStore.PAGE + 1
        pages.update { maxOf(it, needed) }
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
        viewModelScope.launch {
            // IDs are never reused, so they stay left out; only a failed delete shows them again.
            try {
                withContext(NonCancellable) { workouts.deleteWorkouts(gone.toList()) }
            } catch (error: Exception) {
                deleting.update { it - gone }
                if (error is kotlinx.coroutines.CancellationException) throw error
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
