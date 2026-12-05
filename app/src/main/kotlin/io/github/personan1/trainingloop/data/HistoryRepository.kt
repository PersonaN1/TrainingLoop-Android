package io.github.personan1.trainingloop.data

import android.util.Log
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.ExerciseStats
import io.github.personan1.trainingloop.core.ExerciseSummary
import io.github.personan1.trainingloop.core.HistorySummary
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.PerformedSet
import io.github.personan1.trainingloop.core.PersonalBests
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.SummaryPeriod
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** An exercise's finished workouts, oldest first, and its statistics (D10; iOS `HistoryReader.exerciseHistory`). */
data class ExerciseHistory(val workouts: List<ExerciseWorkout>, val stats: ExerciseStats)

/**
 * Reads that walk much of History (iOS `HistoryReader`, TECH T12) and the queries the running workout needs
 * (iOS `lastSets`, `recordHistory`, `exerciseIDsWithWeightHistory`). With a full History (3000 workouts,
 * ≈ 60k sets) these take a while, so they run on [io]. Results are plain values.
 */
class HistoryRepository(
    private val database: TrainingLoopDatabase,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val workouts = database.workoutDao()
    private val exercises = database.exerciseDao()

    // ---- The History list ----

    /** History, newest first: the first [pages] pages of [WorkoutDao.HISTORY_PAGE_SIZE] (iOS HistoryView paging). */
    fun observePages(pages: Int): Flow<List<WorkoutEntity>> =
        workouts.observeFinishedPage(pages.coerceAtLeast(1) * WorkoutDao.HISTORY_PAGE_SIZE)

    /** Page [page] (from 0) of History, newest first. */
    suspend fun page(page: Int): List<WorkoutEntity> = withContext(io) {
        workouts.finishedPage(WorkoutDao.HISTORY_PAGE_SIZE, page.coerceAtLeast(0) * WorkoutDao.HISTORY_PAGE_SIZE)
    }

    fun observeCount(): Flow<Int> = workouts.observeFinishedCount()

    suspend fun count(): Int = workouts.finishedCount()

    // ---- Summaries ----

    /** The History summary for the current period (SPEC D11; iOS `HistoryReader.summary`). */
    suspend fun summary(period: SummaryPeriod, now: Instant, calendar: CoreCalendar): HistorySummary = withContext(io) {
        val finished = workouts.finished()
        val muscles = HashMap<UUID, ExerciseMuscles>()
        for (exercise in exercises.getAll()) muscles.putIfAbsent(exercise.id, exercise.groupAndMuscles)
        // Sets by group and muscle only matter in the period: counting them elsewhere would load every set.
        val interval = period.interval(containing = now, calendar = calendar)
        val setCounts = workouts.entrySetCountsBetween(interval.start, interval.end).groupBy { it.workoutId }
        val facts = finished.map { workout ->
            val inPeriod = interval.start <= workout.startedAt && workout.startedAt < interval.end
            if (inPeriod) workout.facts(muscles, setCounts[workout.id].orEmpty()) else workout.facts(null)
        }
        HistorySummary(workouts = facts, period = period, now = now, calendar = calendar)
    }

    /** An exercise's finished workouts, oldest first, and its statistics (D10). */
    suspend fun exerciseHistory(exerciseId: UUID): ExerciseHistory = withContext(io) {
        val list = exerciseWorkouts(exerciseId)
        ExerciseHistory(list, ExerciseStats(list.map { ExerciseStats.Session(it.startedAt, it.sets) }))
    }

    /** An exercise's finished workouts, oldest first (iOS `exerciseWorkouts`). */
    suspend fun exerciseWorkouts(exerciseId: UUID): List<ExerciseWorkout> = withContext(io) {
        exerciseWorkouts(workouts.finishedEntriesOf(exerciseId), workouts.finishedSetsOfExercise(exerciseId))
    }

    /** Each exercise's catalog line (D8), from one pass over all recorded sets. */
    suspend fun exerciseSummaries(measures: Map<UUID, Measure>): Map<UUID, ExerciseSummary> = withContext(io) {
        workouts.allSetValues().groupBy { it.exerciseID }.mapValues { (id, sets) ->
            // Each side of a set by sides counts on its own: the best is the better side (SPEC D23).
            val performed = sets.flatMap { set ->
                set.planned.sides.map {
                    PerformedSet(reps = it.reps, seconds = it.seconds, weightKg = it.weightKg, workoutStartedAt = set.workoutStartedAt)
                }
            }
            ExerciseSummary(performed, measures[id] ?: Measure.Reps)
        }
    }

    // ---- For the running workout ----

    /** Each exercise's sets from the last workout that had it, by any template (D7; iOS `lastSets`). */
    suspend fun lastSets(exerciseIds: Collection<UUID>): Map<UUID, List<PlannedSet>> = withContext(io) {
        val result = LinkedHashMap<UUID, List<PlannedSet>>()
        for (id in exerciseIds.toSet()) {
            val sets = workouts.latestSetsOf(id)
            val latest = sets.firstOrNull()?.set?.workoutStartedAt ?: continue
            // An exercise done twice in that workout: its entries one after another, not mixed by set number.
            result[id] = sets.filter { it.set.workoutStartedAt == latest }
                .sortedWith(compareBy({ it.entryOrder }, { it.set.order }))
                .map { it.set.planned }
        }
        result
    }

    /** Each exercise's earlier workouts, for records (D10): one list of sets per workout (iOS `recordHistory`). */
    suspend fun recordHistory(exerciseIds: Collection<UUID>): Map<UUID, List<List<PlannedSet>>> = withContext(io) {
        exerciseIds.toSet().associateWith { id ->
            workouts.setsOfExercise(id).groupBy { it.workoutStartedAt }.toSortedMap().values.map { sets ->
                sets.map { it.planned }
            }
        }
    }

    /** Which of these exercises have a recorded weight: only those have "last time's weight" (SPEC D7). */
    suspend fun exerciseIdsWithWeightHistory(exerciseIds: Collection<UUID>): Set<UUID> = withContext(io) {
        if (exerciseIds.isEmpty()) emptySet() else workouts.exerciseIdsWithWeight(exerciseIds.toSet()).toSet()
    }
}

/**
 * Records are counted again after History changes (D10, DESIGN V9) in the background on [scope], one count after
 * another, so a later change is never overwritten by an earlier one (iOS `RecordRecount`). Only the counts that
 * changed, usually a few, are written.
 */
class RecordRecount(
    private val database: TrainingLoopDatabase,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val workouts = database.workoutDao()
    private val lock = Any()
    private var last: Job? = null

    /** Call once the change is saved. */
    fun start(exerciseIds: Collection<UUID>) {
        val ids = exerciseIds.toSet()
        if (ids.isEmpty()) return
        synchronized(lock) {
            val previous = last
            last = scope.launch(io) {
                previous?.join()
                // Record badges are cached data: a failed count leaves the old ones (iOS reads with `try?`)
                // and must not take the app down from the application scope.
                logFailure("Record recount failed") { workouts.applyRecordCounts(recordCountChanges(ids)) }
            }
        }
    }

    /** Waits for the counts started so far. */
    suspend fun finish() {
        while (true) {
            val job = synchronized(lock) { last } ?: return
            job.join()
            if (synchronized(lock) { last } === job) return
        }
    }

    /** Counts here and now (iOS `refreshRecords`), e.g. after seeding sample History. */
    suspend fun refresh(exerciseIds: Collection<UUID>) {
        logFailure("Record refresh failed") {
            withContext(io) { workouts.applyRecordCounts(recordCountChanges(exerciseIds.toSet())) }
        }
    }

    /** Every exercise with history counted again (iOS `RecordCounts.countOnce` without its once-flag). */
    suspend fun startAll() {
        val ids = logFailure("Record recount failed") { withContext(io) { workouts.allEntryExerciseIds() } } ?: return
        start(ids)
    }

    /** Runs [block]; an error other than cancellation is logged and gives null. */
    private inline fun <T> logFailure(message: String, block: () -> T): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, message, e)
            null
        }

    private companion object {
        const val TAG = "RecordRecount"
    }

    /** The entries whose record count differs from a fresh count, with the new count (iOS `recordCountChanges`). */
    suspend fun recordCountChanges(exerciseIds: Set<UUID>): Map<UUID, Int> = withContext(io) {
        val changes = HashMap<UUID, Int>()
        for (id in exerciseIds) {
            val list = exerciseWorkouts(workouts.finishedEntriesOf(id), workouts.finishedSetsOfExercise(id))
            val records = PersonalBests.records(list.map { it.sets })
            for ((workout, record) in list.zip(records)) {
                workout.entries.forEachIndexed { index, entry ->
                    val count = if (index == 0) record.lines.size else 0
                    if (entry.recordCount != count) changes[entry.id] = count
                }
            }
        }
        changes
    }
}
