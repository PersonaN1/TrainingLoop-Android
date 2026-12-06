package io.github.personan1.trainingloop.ui.history

import androidx.compose.runtime.Immutable
import androidx.room.withTransaction
import io.github.personan1.trainingloop.core.TextExport
import io.github.personan1.trainingloop.data.EntrySummary
import io.github.personan1.trainingloop.data.MAX_BOUND_IDS
import io.github.personan1.trainingloop.data.TrainingLoopDatabase
import io.github.personan1.trainingloop.data.WorkoutDao
import io.github.personan1.trainingloop.data.WorkoutEntity
import io.github.personan1.trainingloop.data.WorkoutWithEntries
import io.github.personan1.trainingloop.data.definition
import io.github.personan1.trainingloop.data.orderedEntries
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** A row of the history list (iOS `HistoryView.row`): totals, 🏆 count and the exercises in order. */
@Immutable
data class HistoryRow(
    val id: UUID,
    val name: String,
    val startedAt: Instant,
    val durationSeconds: Int,
    val volumeKg: Double,
    val recordCount: Int,
    val exerciseIds: List<UUID>,
)

/** The rows of one day, newest first (iOS `HistoryView.days`). [date] is the start of the day. */
data class HistoryDay(val date: Instant, val rows: List<HistoryRow>)

/** Rows grouped by day in [zone]; [rows] are newest first, and so are the days. */
fun historyDays(rows: List<HistoryRow>, zone: ZoneId = ZoneId.systemDefault()): List<HistoryDay> {
    val result = mutableListOf<HistoryDay>()
    for (row in rows) {
        val day = row.startedAt.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant()
        val last = result.lastOrNull()
        if (last?.date == day) result[result.lastIndex] = last.copy(rows = last.rows + row) else result += HistoryDay(day, listOf(row))
    }
    return result
}

/** iOS `Workout.exported`: a record as the text export reads it. */
val WorkoutWithEntries.exported: TextExport.Workout
    get() = TextExport.Workout(
        name = workout.name,
        startedAt = workout.startedAt,
        durationSeconds = workout.durationSeconds,
        note = workout.note,
        definition = definition,
        exerciseNotes = orderedEntries.map { it.entry.note },
    )

/**
 * The reads of the History tab that the repositories don't offer yet: the list rows with their entries (names
 * and 🏆 need them), changes to any workout table (records are recounted in the background into entries), and
 * whole records of a period for the export. The list is read a page at a time by keyset and, after a change, as
 * one window through its last loaded row (TECH T12). Ports parts of iOS `HistoryView` / `HistoryExportView` queries.
 * Candidates to move into `HistoryRepository`.
 */
class HistoryStore(
    private val database: TrainingLoopDatabase,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val workouts = database.workoutDao()

    /**
     * Emits once at once and after every change to workouts, their entries or sets, or to exercises: the summary
     * counts sets by the exercises' current groups and muscles (iOS: every save bumps `revision`).
     */
    fun changes(): Flow<Unit> =
        database.invalidationTracker.createFlow(WORKOUT, ENTRY, SET, EXERCISE).map { }

    /**
     * Which of the workout tables changed: all of them at once, then the ones each write touched. The list needs
     * only [WORKOUT] (rows, totals, finishing) and [ENTRY] (exercises, 🏆); sets alone never change a row.
     */
    fun tableChanges(): Flow<Set<String>> =
        database.invalidationTracker.createFlow(WORKOUT, ENTRY, SET).map { tables -> tables.mapTo(HashSet()) { it.lowercase() } }

    /**
     * The newest [limit] finished workouts as rows. Sets are not read: the workout row has the totals, and the
     * entries give the exercises in order and the 🏆 count: a deep-scrolled History is thousands of workouts with
     * tens of thousands of sets.
     */
    suspend fun rows(limit: Int): List<HistoryRow> = withContext(io) {
        val page = workouts.finishedPage(limit, 0)
        val entries = entrySummaries(page.map { it.id })
        page.map { row(it, entries[it.id].orEmpty()) }
    }

    /** The [limit] rows after [last] in the list order (keyset paging: a page is added, nothing is read again). */
    suspend fun rowsAfter(last: HistoryRow, limit: Int): List<HistoryRow> = withContext(io) {
        val page = workouts.finishedPageAfter(last.startedAt, last.id, limit)
        val entries = entrySummaries(page.map { it.id })
        page.map { row(it, entries[it.id].orEmpty()) }
    }

    /**
     * The loaded window read again after a change: every row from the newest through [through], the last row
     * loaded (new, edited and finished workouts inside it come in, deleted ones go, an edited date moves a row).
     * Entries are read again only when [entriesChanged]; otherwise a row keeps its exercises and 🏆 from
     * [previous] and only new rows read theirs. Rows equal to their [previous] selves stay the same objects.
     */
    suspend fun refresh(through: HistoryRow, previous: List<HistoryRow>, entriesChanged: Boolean): List<HistoryRow> = withContext(io) {
        val window = workouts.finishedThrough(through.startedAt, through.id)
        val old = previous.associateBy { it.id }
        val entries = if (entriesChanged) {
            group(workouts.entrySummariesThrough(through.startedAt, through.id))
        } else {
            entrySummaries(window.mapNotNull { w -> w.id.takeIf { it !in old } })
        }
        window.map { workout ->
            val before = old[workout.id]
            val row = if (entriesChanged || before == null) {
                row(workout, entries[workout.id].orEmpty())
            } else {
                row(workout, emptyList()).copy(recordCount = before.recordCount, exerciseIds = before.exerciseIds)
            }
            if (row == before) before else row
        }
    }

    private fun row(workout: WorkoutEntity, entries: List<Pair<UUID, Int>>) = HistoryRow(
        id = workout.id,
        name = workout.name,
        startedAt = workout.startedAt,
        durationSeconds = workout.durationSeconds,
        volumeKg = workout.totalVolumeKg,
        recordCount = entries.sumOf { it.second },
        exerciseIds = entries.map { it.first },
    )

    /** Every finished workout's ID: Select All covers all of History, as on iOS (`allIDs`). */
    suspend fun allIds(): Set<UUID> = withContext(io) { workouts.finishedIds().toSet() }

    /** Per workout: (exerciseID, recordCount) of its entries in order. Entry columns only, no sets. */
    private suspend fun entrySummaries(ids: List<UUID>): Map<UUID, List<Pair<UUID, Int>>> {
        if (ids.isEmpty()) return emptyMap()
        return group(ids.chunked(MAX_BOUND_IDS).flatMap { workouts.entrySummaries(it) })
    }

    /** Entry summaries by workout, in the order read. */
    private fun group(summaries: List<EntrySummary>): Map<UUID, List<Pair<UUID, Int>>> {
        val result = HashMap<UUID, MutableList<Pair<UUID, Int>>>()
        for (e in summaries) result.getOrPut(e.workoutId) { mutableListOf() } += e.exerciseID to e.recordCount
        return result
    }

    suspend fun count(): Int = withContext(io) { workouts.finishedCount() }

    /** [count] with the deletes it already includes: of the IDs [pending] gave, the ones that are [gone]. */
    data class CountRead(val count: Int, val gone: Set<UUID>)

    /**
     * [count] and which of the [pending] IDs (deletes from the list not known to be written) are gone, read in one
     * transaction: no delete can land between the two, so a count that already lacks a workout always names it in
     * [CountRead.gone]. [pending] is read inside the transaction too: a delete adds its IDs before it writes.
     */
    suspend fun countWithPending(pending: () -> Set<UUID>): CountRead = withContext(io) {
        database.withTransaction {
            val asked = pending()
            val count = workouts.finishedCount()
            val present = HashSet<UUID>()
            for (chunk in asked.chunked(MAX_BOUND_IDS)) present.addAll(workouts.existingIds(chunk))
            CountRead(count, asked - present)
        }
    }

    /** Finished workouts started in `[from, to)`, oldest first; light rows for counting. */
    suspend fun between(from: Instant, to: Instant): List<WorkoutEntity> = withContext(io) { workouts.finishedBetween(from, to) }

    /** Whole records of `[from, to)`, oldest first; all of History without bounds. */
    suspend fun recordsBetween(from: Instant?, to: Instant?): List<WorkoutWithEntries> = withContext(io) {
        workouts.finishedWithEntriesBetween(from ?: Instant.ofEpochMilli(Long.MIN_VALUE / 4), to ?: Instant.ofEpochMilli(Long.MAX_VALUE / 4))
    }

    /** Whole records by ID (selection "Share (N)"), in chunks below the SQLite bound-argument limit. */
    suspend fun withEntries(ids: Collection<UUID>): List<WorkoutWithEntries> = withContext(io) {
        ids.toSet().chunked(MAX_BOUND_IDS).flatMap { workouts.getWithEntriesByIds(it) }.filter { !it.workout.isActive }
    }

    companion object {
        /** Rows are added as the list scrolls (iOS `HistoryView.page`, TECH T12). */
        const val PAGE = WorkoutDao.HISTORY_PAGE_SIZE

        const val WORKOUT = "workout"
        const val ENTRY = "workout_entry"
        const val SET = "workout_set"
        const val EXERCISE = "exercise"
    }
}
