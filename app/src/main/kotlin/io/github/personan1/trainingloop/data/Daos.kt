package io.github.personan1.trainingloop.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.Flow

/*
 * Conventions: `observe…` return a Flow (Room runs them off the main thread); everything else is `suspend`.
 * Dates are `Instant` (epoch millis), IDs are `UUID` (uppercase strings in the store), see Converters.
 * Queries with an `IN (:ids)` list are limited by SQLite's bound variables (999 before SQLite 3.32, i.e. the
 * framework SQLite up to Android 11); lists that can be long go in chunks of [MAX_BOUND_IDS].
 */

/** At most this many IDs in one `IN (:ids)` list: under the 999 bound variables of older framework SQLite. */
internal const val MAX_BOUND_IDS = 900

@Dao
interface ExerciseDao {
    @Query("SELECT * FROM exercise")
    fun observeAll(): Flow<List<ExerciseEntity>>

    @Query("SELECT * FROM exercise")
    suspend fun getAll(): List<ExerciseEntity>

    /** The catalog and the picker: neither hidden nor archived (iOS ExercisesView, ExercisePickerView). */
    @Query("SELECT * FROM exercise WHERE isHidden = 0 AND isArchived = 0")
    fun observeVisible(): Flow<List<ExerciseEntity>>

    /** Settings: hidden built-in exercises. */
    @Query("SELECT * FROM exercise WHERE isHidden = 1 AND builtinKey IS NOT NULL")
    fun observeHiddenBuiltins(): Flow<List<ExerciseEntity>>

    /** Settings: archived custom exercises. */
    @Query("SELECT * FROM exercise WHERE isArchived = 1 AND builtinKey IS NULL")
    fun observeArchivedCustom(): Flow<List<ExerciseEntity>>

    @Query("SELECT * FROM exercise WHERE id = :id")
    suspend fun get(id: UUID): ExerciseEntity?

    @Query("SELECT * FROM exercise WHERE id = :id")
    fun observe(id: UUID): Flow<ExerciseEntity?>

    @Query("SELECT * FROM exercise WHERE id IN (:ids)")
    suspend fun getByIds(ids: Collection<UUID>): List<ExerciseEntity>

    @Query("SELECT * FROM exercise WHERE builtinKey IS NOT NULL")
    suspend fun builtins(): List<ExerciseEntity>

    @Query("SELECT * FROM exercise WHERE builtinKey IS NULL")
    suspend fun customs(): List<ExerciseEntity>

    @Query("SELECT COUNT(*) FROM exercise WHERE builtinKey IS NULL")
    suspend fun customCount(): Int

    @Query("SELECT COUNT(*) FROM exercise WHERE builtinKey IS NULL")
    fun observeCustomCount(): Flow<Int>

    @Insert
    suspend fun insert(exercise: ExerciseEntity)

    /** Seeding: rows already there (same ID) are kept. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMissing(exercises: List<ExerciseEntity>)

    @Update
    suspend fun update(exercise: ExerciseEntity)

    @Update
    suspend fun updateAll(exercises: List<ExerciseEntity>)

    @Delete
    suspend fun delete(exercise: ExerciseEntity)

    @Query("DELETE FROM exercise WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: Collection<UUID>)
}

@Dao
interface TemplateDao {
    /** The template list's order (iOS `sortIndex`, then `createdAt`). */
    @Query("SELECT * FROM template ORDER BY sortIndex, createdAt")
    fun observeAll(): Flow<List<TemplateEntity>>

    @Query("SELECT * FROM template ORDER BY sortIndex, createdAt")
    suspend fun getAll(): List<TemplateEntity>

    @Query("SELECT * FROM template WHERE id = :id")
    suspend fun get(id: UUID): TemplateEntity?

    @Query("SELECT * FROM template WHERE id = :id")
    fun observe(id: UUID): Flow<TemplateEntity?>

    @Query("SELECT COUNT(*) FROM template")
    suspend fun count(): Int

    @Query("SELECT EXISTS(SELECT 1 FROM template WHERE id = :id)")
    suspend fun exists(id: UUID): Boolean

    /** For a new template at the end of the list; null when there are none. */
    @Query("SELECT MAX(sortIndex) FROM template")
    suspend fun maxSortIndex(): Int?

    @Query("SELECT name FROM template")
    suspend fun names(): List<String>

    /** Names of the other templates, for the uniqueness check while editing one. */
    @Query("SELECT name FROM template WHERE id != :id")
    suspend fun namesExcept(id: UUID): List<String>

    /** The user's own templates and copies (Seeding: examples are the ones with a key). */
    @Query("SELECT * FROM template WHERE exampleKey IS NULL ORDER BY sortIndex, createdAt")
    suspend fun withoutExampleKey(): List<TemplateEntity>

    @Query("SELECT * FROM template WHERE exampleKey IS NOT NULL ORDER BY sortIndex, createdAt")
    suspend fun examples(): List<TemplateEntity>

    @Insert
    suspend fun insert(template: TemplateEntity)

    @Insert
    suspend fun insertAll(templates: List<TemplateEntity>)

    @Update
    suspend fun update(template: TemplateEntity)

    @Update
    suspend fun updateAll(templates: List<TemplateEntity>)

    @Query("UPDATE template SET sortIndex = :sortIndex WHERE id = :id")
    suspend fun setSortIndex(id: UUID, sortIndex: Int)

    /** "Last done" on the card (iOS `refreshLastPerformed`). */
    @Query("UPDATE template SET lastPerformedAt = :at WHERE id = :id")
    suspend fun setLastPerformedAt(id: UUID, at: Instant?)

    @Query("UPDATE template SET definitionData = :definitionData, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setDefinitionData(id: UUID, definitionData: String, updatedAt: Instant)

    @Delete
    suspend fun delete(template: TemplateEntity)

    @Query("DELETE FROM template WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: Collection<UUID>)
}

/** A finished entry of an exercise with its workout's list fields (iOS `exerciseWorkouts`, `workoutCount(of:)`). */
data class FinishedEntryRow(
    @Embedded val entry: WorkoutEntryEntity,
    val workoutName: String,
    val workoutStartedAt: Instant,
)

/** A set with its entry's position, for "last time's sets" (iOS `lastSets`). */
data class SetWithEntryOrder(
    @Embedded val set: WorkoutSetEntity,
    val entryOrder: Int,
)

/** The values of a set that the catalog line needs (iOS `exerciseSummaries`), without loading whole rows. */
data class SetValuesRow(
    val exerciseID: UUID,
    val reps: Int?,
    val seconds: Int?,
    val weightKg: Double?,
    val bySide: Boolean,
    val rightReps: Int?,
    val rightSeconds: Int?,
    val rightWeightKg: Double?,
    val workoutStartedAt: Instant,
)

/** Sets of one entry of a finished workout, for sets by group and muscle in the History summary (D9, D11). */
data class EntrySetCountRow(
    val workoutId: UUID,
    val exerciseID: UUID,
    val setCount: Int,
)

/** An entry's record count (iOS `recordCountChanges` / `applyRecordCounts`). */
data class EntryRecordCount(
    val id: UUID,
    val recordCount: Int,
)

/**
 * Workouts, their entries and sets (iOS `Workout`, `WorkoutEntry`, `WorkoutSet`). An abstract class for the
 * `@Transaction` helpers that write a whole workout.
 */
@Dao
abstract class WorkoutDao {
    // ---- Workouts ----

    /** History: finished workouts, newest first (iOS HistoryView). */
    @Query("SELECT * FROM workout WHERE isActive = 0 ORDER BY startedAt DESC")
    abstract fun observeFinished(): Flow<List<WorkoutEntity>>

    /**
     * History paging (TECH T12): the newest [limit] finished workouts; the list grows `limit` by 200
     * (`HISTORY_PAGE_SIZE`) as it scrolls. Ties on `startedAt` go by `id` for a stable order.
     */
    @Query("SELECT * FROM workout WHERE isActive = 0 ORDER BY startedAt DESC, id LIMIT :limit")
    abstract fun observeFinishedPage(limit: Int): Flow<List<WorkoutEntity>>

    @Query("SELECT * FROM workout WHERE isActive = 0 ORDER BY startedAt DESC, id LIMIT :limit OFFSET :offset")
    abstract suspend fun finishedPage(limit: Int, offset: Int): List<WorkoutEntity>

    /**
     * History keyset paging: the next [limit] finished workouts after the row ([startedAt], [id]) in the list
     * order (`startedAt DESC, id`). The `startedAt <=` bound keeps the `(isActive, startedAt)` index in use.
     */
    @Query(
        "SELECT * FROM workout WHERE isActive = 0 AND startedAt <= :startedAt AND (startedAt < :startedAt OR id > :id) " +
            "ORDER BY startedAt DESC, id LIMIT :limit",
    )
    abstract suspend fun finishedPageAfter(startedAt: Instant, id: UUID, limit: Int): List<WorkoutEntity>

    /** History window: every finished workout from the newest through the row ([startedAt], [id]), list order. */
    @Query(
        "SELECT * FROM workout WHERE isActive = 0 AND startedAt >= :startedAt AND (startedAt > :startedAt OR id <= :id) " +
            "ORDER BY startedAt DESC, id",
    )
    abstract suspend fun finishedThrough(startedAt: Instant, id: UUID): List<WorkoutEntity>

    /** [entrySummaries] of the same window as [finishedThrough], in one query (no ID list to bind). */
    @Query(
        "SELECT e.workoutId, e.exerciseID, e.recordCount FROM workout_entry e JOIN workout w ON w.id = e.workoutId " +
            "WHERE w.isActive = 0 AND w.startedAt >= :startedAt AND (w.startedAt > :startedAt OR w.id <= :id) " +
            "ORDER BY e.workoutId, e.`order`",
    )
    abstract suspend fun entrySummariesThrough(startedAt: Instant, id: UUID): List<EntrySummary>

    @Query("SELECT * FROM workout WHERE isActive = 0")
    abstract suspend fun finished(): List<WorkoutEntity>

    @Query("SELECT * FROM workout WHERE isActive = 0 AND startedAt >= :from AND startedAt < :to ORDER BY startedAt")
    abstract suspend fun finishedBetween(from: Instant, to: Instant): List<WorkoutEntity>

    @Query("SELECT COUNT(*) FROM workout WHERE isActive = 0")
    abstract suspend fun finishedCount(): Int

    @Query("SELECT id FROM workout WHERE isActive = 0")
    abstract suspend fun finishedIds(): List<UUID>

    /** Which of [ids] are still in the database (History: deletes from the list that are not written yet). */
    @Query("SELECT id FROM workout WHERE id IN (:ids)")
    abstract suspend fun existingIds(ids: Collection<UUID>): List<UUID>

    /** Entry columns only (no sets) for history rows, in entry order per workout. */
    @Query("SELECT workoutId, exerciseID, recordCount FROM workout_entry WHERE workoutId IN (:ids) ORDER BY workoutId, `order`")
    abstract suspend fun entrySummaries(ids: List<UUID>): List<EntrySummary>

    @Query("SELECT COUNT(*) FROM workout WHERE isActive = 0")
    abstract fun observeFinishedCount(): Flow<Int>

    /** The record "Save" would remove at the History limit (D16): the oldest finished workout. */
    @Query("SELECT * FROM workout WHERE isActive = 0 ORDER BY startedAt, id LIMIT 1")
    abstract suspend fun oldestFinished(): WorkoutEntity?

    @Query("SELECT * FROM workout WHERE isActive = 1")
    abstract suspend fun active(): List<WorkoutEntity>

    @Query("SELECT * FROM workout WHERE id = :id")
    abstract suspend fun get(id: UUID): WorkoutEntity?

    @Query("SELECT * FROM workout WHERE id IN (:ids)")
    abstract suspend fun getByIds(ids: Collection<UUID>): List<WorkoutEntity>

    @Transaction
    @Query("SELECT * FROM workout WHERE id = :id")
    abstract suspend fun getWithEntries(id: UUID): WorkoutWithEntries?

    @Transaction
    @Query("SELECT * FROM workout WHERE id = :id")
    abstract fun observeWithEntries(id: UUID): Flow<WorkoutWithEntries?>

    @Transaction
    @Query("SELECT * FROM workout WHERE id IN (:ids)")
    abstract suspend fun getWithEntriesByIds(ids: Collection<UUID>): List<WorkoutWithEntries>

    /** Finished workouts in a range with all their rows (History summary facts, sample seeds). */
    @Transaction
    @Query("SELECT * FROM workout WHERE isActive = 0 AND startedAt >= :from AND startedAt < :to ORDER BY startedAt")
    abstract suspend fun finishedWithEntriesBetween(from: Instant, to: Instant): List<WorkoutWithEntries>

    /** "Last done" of a template: its newest finished workout's start (iOS `refreshLastPerformed`). */
    @Query("SELECT MAX(startedAt) FROM workout WHERE templateID = :templateId AND isActive = 0")
    abstract suspend fun latestFinishedStart(templateId: UUID): Instant?

    /** Other workouts starting at exactly this time (iOS `freeStartTime`). */
    @Query("SELECT COUNT(*) FROM workout WHERE startedAt = :startedAt AND id != :exceptId")
    abstract suspend fun countStartingAt(startedAt: Instant, exceptId: UUID): Int

    /** Workouts that count for the session (D26), active ones included as on iOS. */
    @Query("SELECT COUNT(*) FROM workout WHERE sessionID = :sessionId")
    abstract suspend fun countLinkedTo(sessionId: UUID): Int

    /** Of these sessions, the ones some workout counts for. */
    @Query("SELECT DISTINCT sessionID FROM workout WHERE sessionID IN (:sessionIds)")
    abstract suspend fun linkedSessionIds(sessionIds: Collection<UUID>): List<UUID>

    /** Finished workouts in `[from, to)` that count for no session, oldest first ("Count it?", D26). */
    @Query(
        "SELECT * FROM workout WHERE isActive = 0 AND startedAt >= :from AND startedAt < :to " +
            "AND sessionID IS NULL ORDER BY startedAt",
    )
    abstract suspend fun unlinkedFinished(from: Instant, to: Instant): List<WorkoutEntity>

    @Query("UPDATE workout SET sessionID = :sessionId WHERE id = :workoutId")
    abstract suspend fun setSession(workoutId: UUID, sessionId: UUID?)

    @Insert
    abstract suspend fun insert(workout: WorkoutEntity)

    @Update
    abstract suspend fun update(workout: WorkoutEntity)

    @Update
    abstract suspend fun updateAll(workouts: List<WorkoutEntity>)

    @Query(
        "UPDATE workout SET totalVolumeKg = :volumeKg, totalSets = :sets, totalExercises = :exercises " +
            "WHERE id = :id",
    )
    abstract suspend fun setTotals(id: UUID, volumeKg: Double, sets: Int, exercises: Int)

    /** Deletes the workouts; their entries and sets go with them (FK cascade). */
    @Query("DELETE FROM workout WHERE id IN (:ids)")
    abstract suspend fun deleteByIds(ids: Collection<UUID>)

    // ---- Entries ----

    @Query("SELECT * FROM workout_entry WHERE workoutId = :workoutId ORDER BY `order`")
    abstract suspend fun entriesOf(workoutId: UUID): List<WorkoutEntryEntity>

    @Query("SELECT * FROM workout_entry WHERE id = :id")
    abstract suspend fun entry(id: UUID): WorkoutEntryEntity?

    /** Any entry of the exercise (iOS `hasHistory`, SPEC D8): such an exercise is archived, not deleted. */
    @Query("SELECT EXISTS(SELECT 1 FROM workout_entry WHERE exerciseID = :exerciseId)")
    abstract suspend fun hasEntries(exerciseId: UUID): Boolean

    /** Exercises of these workouts (record recount after deleting them). */
    @Query("SELECT DISTINCT exerciseID FROM workout_entry WHERE workoutId IN (:workoutIds)")
    abstract suspend fun exerciseIdsOf(workoutIds: Collection<UUID>): List<UUID>

    /** Every exercise with an entry (iOS `RecordCounts.countOnce`). */
    @Query("SELECT DISTINCT exerciseID FROM workout_entry")
    abstract suspend fun allEntryExerciseIds(): List<UUID>

    /** An exercise's entries in finished workouts, oldest workout first, then by position (iOS `exerciseWorkouts`). */
    @Query(
        "SELECT e.*, w.name AS workoutName, w.startedAt AS workoutStartedAt FROM workout_entry e " +
            "JOIN workout w ON w.id = e.workoutId WHERE e.exerciseID = :exerciseId AND w.isActive = 0 " +
            "ORDER BY w.startedAt, w.id, e.`order`",
    )
    abstract suspend fun finishedEntriesOf(exerciseId: UUID): List<FinishedEntryRow>

    /** Finished workouts with the exercise (merge dialog, iOS `workoutCount(of:)`). */
    @Query(
        "SELECT COUNT(DISTINCT w.id) FROM workout_entry e JOIN workout w ON w.id = e.workoutId " +
            "WHERE e.exerciseID = :exerciseId AND w.isActive = 0",
    )
    abstract suspend fun finishedWorkoutCountOf(exerciseId: UUID): Int

    @Query("SELECT id, recordCount FROM workout_entry WHERE exerciseID IN (:exerciseIds)")
    abstract suspend fun recordCountsOf(exerciseIds: Collection<UUID>): List<EntryRecordCount>

    /** Writes one count; an entry deleted meanwhile is simply not found. */
    @Query("UPDATE workout_entry SET recordCount = :count WHERE id = :entryId")
    abstract suspend fun setRecordCount(entryId: UUID, count: Int)

    @Query("UPDATE workout_entry SET note = :note WHERE id = :entryId")
    abstract suspend fun setEntryNote(entryId: UUID, note: String)

    /** Merge (D24): the entries of one exercise move to another. */
    @Query("UPDATE workout_entry SET exerciseID = :newId WHERE exerciseID = :oldId")
    abstract suspend fun reassignEntries(oldId: UUID, newId: UUID)

    @Insert
    abstract suspend fun insertEntries(entries: List<WorkoutEntryEntity>)

    @Update
    abstract suspend fun updateEntries(entries: List<WorkoutEntryEntity>)

    /** Deletes the workout's entries and, by cascade, their sets. */
    @Query("DELETE FROM workout_entry WHERE workoutId = :workoutId")
    abstract suspend fun deleteEntriesOf(workoutId: UUID)

    // ---- Sets ----

    @Query("SELECT * FROM workout_set WHERE entryId = :entryId ORDER BY `order`")
    abstract suspend fun setsOf(entryId: UUID): List<WorkoutSetEntity>

    /** All sets of an exercise by workout, then position (iOS `recordHistory`; any workout, as on iOS). */
    @Query("SELECT * FROM workout_set WHERE exerciseID = :exerciseId ORDER BY workoutStartedAt, `order`")
    abstract suspend fun setsOfExercise(exerciseId: UUID): List<WorkoutSetEntity>

    /**
     * An exercise's sets in finished workouts only, by workout then entry then position
     * (iOS `exerciseWorkouts`: records, statistics D10).
     */
    @Query(
        "SELECT s.* FROM workout_set s JOIN workout_entry e ON e.id = s.entryId JOIN workout w ON w.id = e.workoutId " +
            "WHERE s.exerciseID = :exerciseId AND w.isActive = 0 ORDER BY w.startedAt, w.id, e.`order`, s.`order`",
    )
    abstract suspend fun finishedSetsOfExercise(exerciseId: UUID): List<WorkoutSetEntity>

    /**
     * The newest [limit] sets of an exercise with their entry's position (iOS `lastSets`, D7: limit 60),
     * newest workout first.
     */
    @Query(
        "SELECT s.*, e.`order` AS entryOrder FROM workout_set s JOIN workout_entry e ON e.id = s.entryId " +
            "WHERE s.exerciseID = :exerciseId ORDER BY s.workoutStartedAt DESC, s.`order` LIMIT :limit",
    )
    abstract suspend fun latestSetsOf(exerciseId: UUID, limit: Int = LAST_SETS_LIMIT): List<SetWithEntryOrder>

    /** Of these exercises, the ones with a recorded weight (iOS `exerciseIDsWithWeightHistory`, D7). */
    @Query("SELECT DISTINCT exerciseID FROM workout_set WHERE exerciseID IN (:exerciseIds) AND weightKg IS NOT NULL")
    abstract suspend fun exerciseIdsWithWeight(exerciseIds: Collection<UUID>): List<UUID>

    /** Every set's values for the catalog lines (iOS `exerciseSummaries`, D8). */
    @Query(
        "SELECT exerciseID, reps, seconds, weightKg, bySide, rightReps, rightSeconds, rightWeightKg, " +
            "workoutStartedAt FROM workout_set",
    )
    abstract suspend fun allSetValues(): List<SetValuesRow>

    /** Sets per entry of the finished workouts in `[from, to)` (History summary, D9/D11), without loading sets. */
    @Query(
        "SELECT e.workoutId AS workoutId, e.exerciseID AS exerciseID, COUNT(s.id) AS setCount " +
            "FROM workout_entry e JOIN workout w ON w.id = e.workoutId " +
            "LEFT JOIN workout_set s ON s.entryId = e.id " +
            "WHERE w.isActive = 0 AND w.startedAt >= :from AND w.startedAt < :to GROUP BY e.id",
    )
    abstract suspend fun entrySetCountsBetween(from: Instant, to: Instant): List<EntrySetCountRow>

    /** Merge (D24): the sets repeat the entry's exercise. */
    @Query("UPDATE workout_set SET exerciseID = :newId WHERE exerciseID = :oldId")
    abstract suspend fun reassignSets(oldId: UUID, newId: UUID)

    /** The sets repeat their workout's start; call when it moves. */
    @Query(
        "UPDATE workout_set SET workoutStartedAt = :startedAt " +
            "WHERE entryId IN (SELECT id FROM workout_entry WHERE workoutId = :workoutId)",
    )
    abstract suspend fun setWorkoutStartedAt(workoutId: UUID, startedAt: Instant)

    /** Workouts with sets of the exercise not marked by sides (Seeding's by-side fix, D23). */
    @Query(
        "SELECT DISTINCT e.workoutId FROM workout_set s JOIN workout_entry e ON e.id = s.entryId " +
            "WHERE s.exerciseID = :exerciseId AND s.bySide = 0",
    )
    abstract suspend fun workoutIdsWithSetsNotBySide(exerciseId: UUID): List<UUID>

    @Query("UPDATE workout_set SET bySide = 1 WHERE exerciseID = :exerciseId AND bySide = 0")
    abstract suspend fun markSetsBySide(exerciseId: UUID): Int

    @Insert
    abstract suspend fun insertSets(sets: List<WorkoutSetEntity>)

    @Update
    abstract suspend fun updateSets(sets: List<WorkoutSetEntity>)

    // ---- Whole workouts ----

    /** Inserts a workout with its rows in one transaction. */
    @Transaction
    open suspend fun insertWorkout(workout: WorkoutEntity, entries: List<WorkoutEntryEntity>, sets: List<WorkoutSetEntity>) {
        insert(workout)
        insertEntries(entries)
        insertSets(sets)
    }

    /** Inserts a workout built by `workoutRows` (Mappers.kt). */
    @Transaction
    open suspend fun insertWorkout(workout: WorkoutEntity, contents: WorkoutRows) =
        insertWorkout(workout, contents.entries, contents.sets)

    /**
     * iOS `setContents` + save: the workout row updated, its entries and sets replaced by [contents]
     * (whose rows must point at [workout]), all in one transaction.
     */
    @Transaction
    open suspend fun replaceContents(workout: WorkoutEntity, contents: WorkoutRows) {
        update(workout)
        deleteEntriesOf(workout.id)
        insertEntries(contents.entries)
        insertSets(contents.sets)
    }

    /** Applies record counts from a recount; entries deleted meanwhile are skipped (the UPDATE finds no row). */
    @Transaction
    open suspend fun applyRecordCounts(changes: Map<UUID, Int>) {
        for ((entryId, count) in changes) setRecordCount(entryId, count)
    }

    companion object {
        /** iOS `lastSets` fetch limit. */
        const val LAST_SETS_LIMIT = 60

        /** History list page (iOS HistoryView `page`, TECH T12). */
        const val HISTORY_PAGE_SIZE = 200
    }
}

@Dao
interface SessionDao {
    @Query("SELECT * FROM session")
    fun observeAll(): Flow<List<SessionEntity>>

    @Query("SELECT * FROM session")
    suspend fun getAll(): List<SessionEntity>

    /** Sessions of the days `from…to`, inclusive (iOS `sessions(from:to:)`), as `CalendarDay.key` values. */
    @Query("SELECT * FROM session WHERE dayKey >= :fromKey AND dayKey <= :toKey")
    suspend fun between(fromKey: Int, toKey: Int): List<SessionEntity>

    @Query("SELECT * FROM session WHERE dayKey >= :fromKey AND dayKey <= :toKey")
    fun observeBetween(fromKey: Int, toKey: Int): Flow<List<SessionEntity>>

    @Query("SELECT * FROM session WHERE id = :id")
    suspend fun get(id: UUID): SessionEntity?

    @Query("SELECT * FROM session WHERE id = :id")
    fun observe(id: UUID): Flow<SessionEntity?>

    @Query("SELECT COUNT(*) FROM session")
    suspend fun count(): Int

    /** Sessions that plan this template. */
    @Query("SELECT COUNT(*) FROM session WHERE templateID = :templateId")
    suspend fun countForTemplate(templateId: UUID): Int

    @Query("SELECT * FROM session WHERE templateID = :templateId")
    suspend fun forTemplate(templateId: UUID): List<SessionEntity>

    /** Before a template is deleted, its sessions keep its name (iOS `keepSessionNames`, D26). */
    @Query("UPDATE session SET name = :name WHERE templateID = :templateId AND name != :name")
    suspend fun keepNames(templateId: UUID, name: String)

    @Insert
    suspend fun insert(session: SessionEntity)

    @Insert
    suspend fun insertAll(sessions: List<SessionEntity>)

    @Update
    suspend fun update(session: SessionEntity)

    @Delete
    suspend fun delete(session: SessionEntity)

    @Query("DELETE FROM session WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: Collection<UUID>)
}

/** A light projection of `workout_entry` for the history list. */
data class EntrySummary(val workoutId: UUID, val exerciseID: UUID, val recordCount: Int)
