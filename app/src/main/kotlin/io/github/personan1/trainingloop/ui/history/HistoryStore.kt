package io.github.personan1.trainingloop.ui.history

import io.github.personan1.trainingloop.core.TextExport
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
 * whole records of a period for the export. Ports parts of iOS `HistoryView` / `HistoryExportView` queries.
 * Candidates to move into `HistoryRepository`.
 */
class HistoryStore(
    private val database: TrainingLoopDatabase,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val workouts = database.workoutDao()

    /** Emits once at once and after every change to workouts, their entries or sets. */
    fun changes(): Flow<Unit> =
        database.invalidationTracker.createFlow("workout", "workout_entry", "workout_set").map { }

    /**
     * The newest [limit] finished workouts as rows. Sets are not read: the workout row has the totals, and the
     * entries give the exercises in order and the 🏆 count. After every change this runs for all loaded pages,
     * so it stays light (a deep-scrolled History is thousands of workouts with tens of thousands of sets).
     */
    suspend fun rows(limit: Int): List<HistoryRow> = withContext(io) {
        val page = workouts.finishedPage(limit, 0)
        val entries = entrySummaries(page.map { it.id })
        page.map { workout ->
            val list = entries[workout.id].orEmpty()
            HistoryRow(
                id = workout.id,
                name = workout.name,
                startedAt = workout.startedAt,
                durationSeconds = workout.durationSeconds,
                volumeKg = workout.totalVolumeKg,
                recordCount = list.sumOf { it.second },
                exerciseIds = list.map { it.first },
            )
        }
    }

    /** Every finished workout's ID: Select All covers all of History, as on iOS (`allIDs`). */
    suspend fun allIds(): Set<UUID> = withContext(io) { workouts.finishedIds().toSet() }

    /** Per workout: (exerciseID, recordCount) of its entries in order. Entry columns only, no sets. */
    private suspend fun entrySummaries(ids: List<UUID>): Map<UUID, List<Pair<UUID, Int>>> {
        val result = HashMap<UUID, MutableList<Pair<UUID, Int>>>()
        for (chunk in ids.chunked(MAX_BOUND_IDS)) {
            for (e in workouts.entrySummaries(chunk)) {
                result.getOrPut(e.workoutId) { mutableListOf() } += e.exerciseID to e.recordCount
            }
        }
        return result
    }

    suspend fun count(): Int = withContext(io) { workouts.finishedCount() }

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
    }
}
