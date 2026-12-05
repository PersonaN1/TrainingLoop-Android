package io.github.personan1.trainingloop.data

import androidx.room.withTransaction
import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.ExerciseName
import io.github.personan1.trainingloop.core.Limits
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.Muscle
import io.github.personan1.trainingloop.core.MuscleGroup
import io.github.personan1.trainingloop.core.cappedNote
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.Flow

/** The custom exercise editor's fields (iOS `ExerciseDraft`). */
data class ExerciseFields(
    val name: String = "",
    val measure: Measure = Measure.Reps,
    val weighted: Boolean = true,
    val primaryGroup: MuscleGroup = MuscleGroup.FullBody,
    val muscles: Set<Muscle> = emptySet(),
    val bySide: Boolean = false,
    val equipment: Equipment = Equipment.Bodyweight,
    val note: String = "",
) {
    companion object {
        /** iOS `ExerciseDraft(copying:name:)`: everything but the name from [exercise] (D8 "duplicate", editing). */
        fun of(exercise: ExerciseEntity, name: String = exercise.name): ExerciseFields = ExerciseFields(
            name = name,
            measure = exercise.measure,
            weighted = exercise.weighted,
            primaryGroup = exercise.primaryGroup,
            muscles = exercise.muscles.toSet(),
            bySide = exercise.bySide,
            equipment = exercise.equipment,
            note = exercise.note,
        )
    }
}

/** The outcome of saving a custom exercise. */
sealed interface ExerciseSaveResult {
    data class Saved(val exercise: ExerciseEntity) : ExerciseSaveResult

    /** The name is empty or taken (SPEC D8). */
    data class NameProblem(val problem: ExerciseName.Problem) : ExerciseSaveResult

    /** A new custom exercise at [Limits.maxCustomExercises]. */
    data object LimitReached : ExerciseSaveResult
}

/** Why two exercises can't be merged (iOS `ExerciseMerge.Problem`, SPEC D24). */
enum class MergeProblem {
    /** Reps and time can't share a history. */
    Measure,

    /** The running workout has its own copy of the exercise IDs; finish it first. */
    InWorkout,
}

/**
 * Exercises: the catalog, custom exercise CRUD within the limits (SPEC D8, D15), hiding, archiving and merging
 * (D24; iOS `ExerciseMerge`). Whether the running workout uses an exercise is the workout controller's to say; it
 * comes in as `inWorkout`.
 */
class ExerciseRepository(
    private val database: TrainingLoopDatabase,
    private val recount: RecordRecount,
    private val now: () -> Instant = Instant::now,
    private val maxCustomExercises: Int = Limits.maxCustomExercises,
) {
    private val exercises = database.exerciseDao()
    private val workouts = database.workoutDao()
    private val templates = database.templateDao()

    fun observeAll(): Flow<List<ExerciseEntity>> = exercises.observeAll()

    /** The catalog and the picker: neither hidden nor archived. */
    fun observeVisible(): Flow<List<ExerciseEntity>> = exercises.observeVisible()

    fun observeHiddenBuiltins(): Flow<List<ExerciseEntity>> = exercises.observeHiddenBuiltins()

    fun observeArchivedCustom(): Flow<List<ExerciseEntity>> = exercises.observeArchivedCustom()

    fun observe(id: UUID): Flow<ExerciseEntity?> = exercises.observe(id)

    suspend fun get(id: UUID): ExerciseEntity? = exercises.get(id)

    suspend fun getAll(): List<ExerciseEntity> = exercises.getAll()

    suspend fun customCount(): Int = exercises.customCount()

    /** A new custom exercise (or a copy) is refused at the limit (SPEC D8). */
    suspend fun canAddCustom(): Boolean = exercises.customCount() < maxCustomExercises

    /** Why [name] can't be saved for the exercise [exceptId] (null for a new one): every other exercise's names. */
    suspend fun nameProblem(name: String, exceptId: UUID?): ExerciseName.Problem? {
        val others = exercises.getAll().filter { it.id != exceptId }.flatMap { it.allNames }
        return ExerciseName.problem(name, others)
    }

    /** "Duplicate": a free "Name (2)" for a copy of [exercise] (iOS `ExerciseDetailView.duplicate`). */
    suspend fun copyName(exercise: ExerciseEntity): String =
        ExerciseName.copyName(of = exercise.name, otherNames = exercises.getAll().flatMap { it.allNames })

    /**
     * Whether the exercise appears in History (SPEC D8): its type is then locked, and it is archived instead of
     * deleted. iOS `hasHistory`.
     */
    suspend fun hasHistory(id: UUID): Boolean = workouts.hasEntries(id)

    /** Whether a template refers to the exercise (iOS `isInTemplate`). */
    suspend fun isInTemplate(id: UUID): Boolean = templates.getAll().any { id in it.definition.exerciseIDs }

    /**
     * History, a template or the running workout use it: it is archived instead of deleted (SPEC D8; iOS
     * `keepsRecords`).
     */
    suspend fun keepsRecords(id: UUID, inWorkout: Boolean): Boolean = inWorkout || hasHistory(id) || isInTemplate(id)

    /**
     * The custom exercise editor's "Save" (iOS `ExerciseEditorView.save`). [id] null adds one. The type stays when
     * it is locked: the exercise has History, or [measureLocked] (the running workout uses it).
     */
    suspend fun saveCustom(id: UUID?, fields: ExerciseFields, measureLocked: Boolean = false): ExerciseSaveResult =
        database.withTransaction {
            nameProblem(fields.name, id)?.let { return@withTransaction ExerciseSaveResult.NameProblem(it) }
            val existing = id?.let { exercises.get(it) }
            if (existing == null && exercises.customCount() >= maxCustomExercises) {
                return@withTransaction ExerciseSaveResult.LimitReached
            }
            val base = existing ?: ExerciseEntity.custom(
                name = "",
                measure = fields.measure,
                weighted = fields.weighted,
                primaryGroup = fields.primaryGroup,
                equipment = fields.equipment,
                id = id ?: UUID.randomUUID(),
                now = now().storedInstant(),
            )
            val locked = existing != null && (measureLocked || workouts.hasEntries(existing.id))
            val exercise = base.copy(
                customName = ExerciseName.cleaned(fields.name),
                measureRaw = if (locked) base.measureRaw else fields.measure.rawValue,
                weighted = fields.weighted,
                bySide = fields.bySide,
                equipmentRaw = fields.equipment.rawValue,
                note = fields.note.trim().cappedNote,
            ).withPrimaryGroup(fields.primaryGroup).withMuscles(Muscle.entries.filter { it in fields.muscles })
            if (existing == null) exercises.insert(exercise) else exercises.update(exercise)
            ExerciseSaveResult.Saved(exercise)
        }

    /** A built-in exercise's editor: its muscles, sides and note only (iOS `BuiltinExerciseEditorView`). */
    suspend fun updateBuiltin(id: UUID, muscles: Set<Muscle>, bySide: Boolean, note: String): ExerciseEntity? {
        val exercise = exercises.get(id) ?: return null
        val updated = exercise.copy(bySide = bySide, note = note.trim().cappedNote)
            .withMuscles(Muscle.entries.filter { it in muscles })
        exercises.update(updated)
        return updated
    }

    /** "Hide" a built-in exercise; Settings brings it back. */
    suspend fun setHidden(id: UUID, hidden: Boolean) = edit(id) { it.copy(isHidden = hidden) }

    /** "Archive" a custom exercise with History; Settings brings it back. */
    suspend fun setArchived(id: UUID, archived: Boolean) = edit(id) { it.copy(isArchived = archived) }

    /** Deletes an exercise nothing uses (check [keepsRecords] first). */
    suspend fun delete(id: UUID) = exercises.deleteByIds(listOf(id))

    private suspend fun edit(id: UUID, change: (ExerciseEntity) -> ExerciseEntity) {
        val exercise = exercises.get(id) ?: return
        val changed = change(exercise)
        if (changed != exercise) exercises.update(changed)
    }

    // ---- Merge (D24) ----

    /** Finished workouts with the exercise, for the merge dialog (iOS `workoutCount(of:)`). */
    suspend fun workoutCount(id: UUID): Int = workouts.finishedWorkoutCountOf(id)

    /** Why the two can't be merged; [inWorkout] tells whether the running workout uses an exercise. */
    fun mergeProblem(first: ExerciseEntity, second: ExerciseEntity, inWorkout: (UUID) -> Boolean): MergeProblem? {
        if (first.measure != second.measure) return MergeProblem.Measure
        if (inWorkout(first.id) || inWorkout(second.id)) return MergeProblem.InWorkout
        return null
    }

    /**
     * Moves everything of [otherId] to [keptId] (iOS `ExerciseMerge.merge`): entries, sets and template places;
     * the notes are joined. Then a custom `other` is deleted and a built-in one hidden (the catalog would bring it
     * back). Records are counted again over the joined history.
     */
    suspend fun merge(otherId: UUID, keptId: UUID) {
        if (otherId == keptId) return
        val merged = database.withTransaction {
            val other = exercises.get(otherId) ?: return@withTransaction false
            val kept = exercises.get(keptId) ?: return@withTransaction false
            workouts.reassignEntries(otherId, keptId)
            // Sets repeat the entry's exercise for one-query statistics.
            workouts.reassignSets(otherId, keptId)
            val time = now().storedInstant()
            for (template in templates.getAll()) {
                val definition = template.definition
                if (otherId in definition.exerciseIDs) {
                    templates.update(template.withDefinition(definition.replacingExerciseID(otherId, keptId), time))
                }
            }
            val note = other.note.trim()
            if (note.isNotEmpty() && !kept.note.contains(note)) {
                val joined = if (kept.note.isEmpty()) note else kept.note + "\n\n" + note
                exercises.update(kept.copy(note = joined.cappedNote))
            }
            if (other.isCustom) exercises.delete(other) else exercises.update(other.copy(isHidden = true))
            true
        }
        if (merged) recount.start(listOf(keptId))
    }
}
