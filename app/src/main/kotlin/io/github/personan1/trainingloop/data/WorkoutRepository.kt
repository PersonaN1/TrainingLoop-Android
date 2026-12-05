package io.github.personan1.trainingloop.data

import androidx.room.withTransaction
import io.github.personan1.trainingloop.core.ActiveWorkout
import io.github.personan1.trainingloop.core.Limits
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.core.cappedName
import io.github.personan1.trainingloop.core.cappedNote
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.Flow

/** Adding a record to History refused at [Limits.maxWorkouts] (SPEC D16: the "+" is disabled there). */
class HistoryFullException : IllegalStateException("History holds ${Limits.maxWorkouts} workouts")

/** What "Repeat" starts from (D16): the record's contents, its name, and its template while that exists. */
data class RepeatPlan(val definition: TemplateDefinition, val name: String, val templateID: UUID?)

/**
 * Writing History: saving the running workout, editing, adding and deleting records (SPEC D7, D16), "last done" on
 * template cards. Ports iOS `WorkoutHistory.swift` (ModelContext extension) and the store part of
 * `WorkoutController.save`. Record counts follow in the background through [recount].
 */
class WorkoutRepository(
    private val database: TrainingLoopDatabase,
    private val recount: RecordRecount,
    private val now: () -> Instant = Instant::now,
    private val maxWorkouts: Int = Limits.maxWorkouts,
) {
    private val workouts = database.workoutDao()
    private val templates = database.templateDao()

    fun observeWithEntries(id: UUID): Flow<WorkoutWithEntries?> = workouts.observeWithEntries(id)

    suspend fun get(id: UUID): WorkoutEntity? = workouts.get(id)

    suspend fun getWithEntries(id: UUID): WorkoutWithEntries? = workouts.getWithEntries(id)

    suspend fun finishedCount(): Int = workouts.finishedCount()

    /** Adding a record by hand is allowed below the History limit (D16). */
    suspend fun canAddRecord(): Boolean = workouts.finishedCount() < maxWorkouts

    /** The record "Save" would remove at the History limit (D16), or null while there is room. */
    suspend fun oldestWorkoutIfFull(): WorkoutEntity? =
        if (workouts.finishedCount() >= maxWorkouts) workouts.oldestFinished() else null

    // ---- Saving the running workout ----

    /**
     * Writes the ticked sets of [active] as a History record (D7, D16; iOS `WorkoutController.save`). [endedAt] is
     * now, or the last tick for a forgotten workout (D19). When History is full, the oldest record goes (the summary
     * screen names it, [oldestWorkoutIfFull]). With [updateTemplate] the template takes the workout's list; with
     * [saveAsTemplate] a workout without a (still existing) template becomes a new one, below the template limit.
     * All in one transaction. Returns null when nothing was ticked: there is nothing to save.
     */
    suspend fun saveActive(
        active: ActiveWorkout,
        name: String,
        note: String,
        endedAt: Instant,
        updateTemplate: Boolean = false,
        saveAsTemplate: Boolean = false,
    ): WorkoutEntity? {
        if (active.doneSetCount <= 0) return null
        val startedAt = active.startedAt.storedInstant()
        val end = endedAt.storedInstant()
        var oldestTemplateID: UUID? = null
        val exerciseIDs = active.items.flatMap { it.exercises }.map { it.exerciseID }.toMutableSet()
        val record = database.withTransaction {
            oldestWorkoutIfFull()?.let { oldest ->
                oldestTemplateID = oldest.templateID
                exerciseIDs += workouts.entriesOf(oldest.id).map { it.exerciseID }
                workouts.deleteByIds(listOf(oldest.id))
            }
            val id = UUID.randomUUID()
            val rows = activeWorkoutRows(id, active, end)
            val record = WorkoutEntity(
                id = id,
                name = name.cappedName,
                note = note.cappedNote,
                startedAt = startedAt,
                endedAt = end,
                lastActivityAt = end,
                isActive = false,
                templateID = active.templateID,
                sessionID = active.sessionID,
            ).withTotals(rows.totals)
            workouts.insertWorkout(record, rows)
            val template = active.templateID?.let { templates.get(it) }
            if (template != null) {
                val last = template.lastPerformedAt
                var updated = template.copy(
                    lastPerformedAt = if (last == null || last < startedAt) startedAt else last,
                )
                if (updateTemplate) updated = updated.withDefinition(active.asTemplate, now().storedInstant())
                templates.update(updated)
            } else if (saveAsTemplate && templates.count() < Limits.maxTemplates) {
                val sortIndex = (templates.maxSortIndex() ?: -1) + 1
                templates.insert(
                    TemplateEntity.create(name.cappedName, active.asTemplate, sortIndex, now = now().storedInstant())
                        .copy(lastPerformedAt = startedAt),
                )
            }
            record
        }
        oldestTemplateID?.let { refreshLastPerformed(setOf(it)) }
        recount.start(exerciseIDs)
        return record
    }

    // ---- Editing and adding records (D16) ----

    /**
     * Writes an edited record ([recordId]), or adds a new one to History when it is null (D16; iOS `saveRecord`).
     * Its sets are written anew when they changed or the start moved (they repeat it); records and "last done"
     * follow. [exerciseNotes] are one per exercise of [contents], in its order; null keeps the old ones.
     * Adding at the History limit throws [HistoryFullException].
     */
    suspend fun saveRecord(
        recordId: UUID?,
        name: String,
        note: String,
        startedAt: Instant,
        durationSeconds: Int,
        contents: TemplateDefinition,
        original: TemplateDefinition,
        exerciseNotes: List<String>? = null,
    ): WorkoutEntity {
        val saved = database.withTransaction {
            val existing = recordId?.let { workouts.getWithEntries(it) }
            if (existing == null && workouts.finishedCount() >= maxWorkouts) throw HistoryFullException()
            val base = existing?.workout ?: WorkoutEntity(id = recordId ?: UUID.randomUUID(), startedAt = startedAt.storedInstant())
            val start = freeStartTime(startedAt.storedInstant(), base.id)
            val moved = start != base.startedAt
            val endedAt = start.plusSeconds(durationSeconds.toLong())
            var workout = base.copy(
                name = name.cappedName,
                note = note.cappedNote,
                startedAt = start,
                endedAt = endedAt,
                lastActivityAt = endedAt,
                isActive = false,
            )
            val rebuild = existing == null || contents != original || moved
            if (rebuild) {
                var rows = workoutRows(workout.id, contents, start, completedAt = endedAt, existing?.entryNotes.orEmpty())
                if (exerciseNotes != null) {
                    val entries = rows.entries.mapIndexed { index, entry ->
                        exerciseNotes.getOrNull(index)?.let { entry.copy(note = it.trim().cappedNote) } ?: entry
                    }
                    rows = rows.copy(entries = entries)
                }
                workout = workout.withTotals(rows.totals)
                if (existing == null) workouts.insertWorkout(workout, rows) else workouts.replaceContents(workout, rows)
            } else {
                workouts.update(workout)
                if (exerciseNotes != null) {
                    for ((item, text) in existing.orderedEntries.zip(exerciseNotes)) {
                        val trimmed = text.trim().cappedNote
                        if (item.entry.note != trimmed) workouts.setEntryNote(item.entry.id, trimmed)
                    }
                }
            }
            workout
        }
        saved.templateID?.let { refreshLastPerformed(setOf(it)) }
        recount.start(original.exerciseIDs.toSet() + contents.exerciseIDs)
        return saved
    }

    /** A start time no other workout has: an exercise's history tells workouts apart by it (iOS `freeStartTime`). */
    suspend fun freeStartTime(date: Instant, workoutId: UUID): Instant {
        var start = date
        while (workouts.countStartingAt(start, workoutId) > 0) start = start.plusSeconds(1)
        return start
    }

    /** "Repeat" (D16): the record's exercises and sets as the plan, its template while that exists. */
    suspend fun repeatPlan(workoutId: UUID): RepeatPlan? {
        val record = workouts.getWithEntries(workoutId) ?: return null
        val templateID = record.workout.templateID?.takeIf { templates.exists(it) }
        return RepeatPlan(record.definition, record.workout.name, templateID)
    }

    // ---- Deleting ----

    /** Deletes workouts with their sets, and moves "last done" on their templates' cards back (iOS `deleteWorkouts`). */
    suspend fun deleteWorkouts(ids: Collection<UUID>) {
        if (ids.isEmpty()) return
        val idSet = ids.toSet()
        val (templateIDs, exerciseIDs) = database.withTransaction {
            // In chunks: History select-all can pass up to Limits.maxWorkouts IDs (see MAX_BOUND_IDS).
            val templateIDs = HashSet<UUID>()
            val exerciseIDs = HashSet<UUID>()
            for (chunk in idSet.chunked(MAX_BOUND_IDS)) {
                workouts.getByIds(chunk).mapNotNullTo(templateIDs) { it.templateID }
                exerciseIDs.addAll(workouts.exerciseIdsOf(chunk))
                workouts.deleteByIds(chunk)
            }
            templateIDs to exerciseIDs
        }
        refreshLastPerformed(templateIDs)
        recount.start(exerciseIDs)
    }

    /** "Last done" on the templates' cards, from the workouts left in History (iOS `refreshLastPerformed`). */
    suspend fun refreshLastPerformed(templateIDs: Set<UUID>) {
        for (id in templateIDs) {
            val latest = workouts.latestFinishedStart(id)
            val template = templates.get(id) ?: continue
            if (template.lastPerformedAt != latest) templates.setLastPerformedAt(id, latest)
        }
    }
}

/**
 * Rows of the done part of [active] (iOS `WorkoutController.save`): only ticked sets; a superset's members share
 * the item's index and rests; comments trimmed; a set's `completedAt` is its tick, else [endedAt].
 */
internal fun activeWorkoutRows(workoutId: UUID, active: ActiveWorkout, endedAt: Instant): WorkoutRows {
    val entries = mutableListOf<WorkoutEntryEntity>()
    val sets = mutableListOf<WorkoutSetEntity>()
    var order = 0
    active.doneItems.forEachIndexed { group, item ->
        val superset = (item as? ActiveWorkout.Item.Superset)?.superset
        for (exercise in item.exercises) {
            val entry = WorkoutEntryEntity(
                workoutId = workoutId,
                exerciseID = exercise.exerciseID,
                order = order,
                supersetGroup = if (superset == null) null else group,
                restSeconds = exercise.restSeconds,
                restWithinSeconds = superset?.restWithinSeconds,
                restAfterSeconds = superset?.restAfterSeconds,
                note = exercise.note.trim().cappedNote,
            )
            entries += entry
            exercise.sets.forEachIndexed { index, set ->
                sets += WorkoutSetEntity.from(
                    set = set.value,
                    entryId = entry.id,
                    order = index,
                    exerciseID = exercise.exerciseID,
                    workoutStartedAt = active.startedAt.storedInstant(),
                    completedAt = (set.doneAt ?: endedAt).storedInstant(),
                )
            }
            order += 1
        }
    }
    return WorkoutRows(entries, sets)
}
