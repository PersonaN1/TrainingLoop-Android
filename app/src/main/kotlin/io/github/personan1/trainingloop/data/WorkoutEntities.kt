package io.github.personan1.trainingloop.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import io.github.personan1.trainingloop.core.PlannedSet
import java.time.Instant
import java.util.UUID

/**
 * A performed workout, stored as rows so statistics can query sets directly (TECH T2, ADR 0001).
 * Mirrors iOS `Workout`; its entries (and their sets) are deleted with it (SwiftData `.cascade`).
 */
@Entity(
    tableName = "workout",
    indices = [
        Index(value = ["isActive", "startedAt"]),
        Index("startedAt"),
        Index("templateID"),
        Index("sessionID"),
    ],
)
data class WorkoutEntity(
    @PrimaryKey val id: UUID = UUID.randomUUID(),
    val name: String = "",
    val note: String = "",
    val startedAt: Instant = Instant.now(),
    val endedAt: Instant? = null,
    /** Last mark or edit; finds a forgotten workout (SPEC D19). */
    val lastActivityAt: Instant = startedAt,
    val isActive: Boolean = false,
    /** The template it started from, for "Update template"; null for a free workout. */
    val templateID: UUID? = null,
    /** The calendar session it counts for (SPEC D26); null when none. */
    val sessionID: UUID? = null,
    // Totals cached for the history list.
    val totalVolumeKg: Double = 0.0,
    val totalSets: Int = 0,
    val totalExercises: Int = 0,
) {
    /** iOS `durationSeconds`. */
    val durationSeconds: Int
        get() = maxOf(0L, java.time.Duration.between(startedAt, endedAt ?: lastActivityAt).seconds).toInt()

    companion object {
        /** iOS `Workout(name:startedAt:templateID:)`: a running workout. */
        fun start(
            name: String,
            startedAt: Instant = Instant.now(),
            templateID: UUID? = null,
            id: UUID = UUID.randomUUID(),
        ): WorkoutEntity = WorkoutEntity(
            id = id,
            name = name,
            startedAt = startedAt,
            lastActivityAt = startedAt,
            templateID = templateID,
            isActive = true,
        )
    }
}

/** One exercise in a workout. Mirrors iOS `WorkoutEntry`; its sets are deleted with it. */
@Entity(
    tableName = "workout_entry",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutEntity::class,
            parentColumns = ["id"],
            childColumns = ["workoutId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("workoutId"), Index("exerciseID")],
)
data class WorkoutEntryEntity(
    @PrimaryKey val id: UUID = UUID.randomUUID(),
    val workoutId: UUID,
    val exerciseID: UUID,
    /** Position in the workout. SQL keyword: write it as `` `order` `` in queries. */
    val order: Int = 0,
    /** Entries with the same number form a superset; null outside one. */
    val supersetGroup: Int? = null,
    val restSeconds: Int = 0,
    val restWithinSeconds: Int? = null,
    val restAfterSeconds: Int? = null,
    /**
     * Records this exercise set in the workout (DESIGN V9), kept by the record recount. An exercise done twice
     * in a workout keeps its count on the first entry.
     */
    val recordCount: Int = 0,
    /** The comment typed under the exercise's sets during the workout (SPEC D7); empty for none. */
    val note: String = "",
)

/**
 * One completed set. Mirrors iOS `WorkoutSet`. [exerciseID] and [workoutStartedAt] repeat the entry's and
 * workout's values, so "all sets of an exercise by date" is one indexed query; keep them in sync on edits.
 */
@Entity(
    tableName = "workout_set",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutEntryEntity::class,
            parentColumns = ["id"],
            childColumns = ["entryId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("entryId"), Index(value = ["exerciseID", "workoutStartedAt"])],
)
data class WorkoutSetEntity(
    @PrimaryKey val id: UUID = UUID.randomUUID(),
    val entryId: UUID,
    /** Position in the entry. SQL keyword: write it as `` `order` `` in queries. */
    val order: Int = 0,
    val reps: Int? = null,
    val seconds: Int? = null,
    /** Always kilograms, unrounded; pounds are for input and display only (SPEC D15). */
    val weightKg: Double? = null,
    /**
     * A set of both arms or legs (SPEC D23): the values above are each side's. A split set has the left side
     * above and the right one in the `right…` fields.
     */
    val bySide: Boolean = false,
    val rightReps: Int? = null,
    val rightSeconds: Int? = null,
    val rightWeightKg: Double? = null,
    val completedAt: Instant = Instant.now(),
    val exerciseID: UUID,
    val workoutStartedAt: Instant,
) {
    /** iOS `WorkoutSet.planned`. */
    val planned: PlannedSet
        get() {
            val isSplit = bySide && (rightReps != null || rightSeconds != null || rightWeightKg != null)
            return PlannedSet(
                reps = reps,
                seconds = seconds,
                weightKg = weightKg,
                bothSides = bySide,
                right = if (isSplit) PlannedSet.Side(rightReps, rightSeconds, rightWeightKg) else null,
            )
        }

    companion object {
        /** iOS `WorkoutSet(order:_:exerciseID:workoutStartedAt:)` from a planned set. */
        fun from(
            set: PlannedSet,
            entryId: UUID,
            order: Int,
            exerciseID: UUID,
            workoutStartedAt: Instant,
            completedAt: Instant = Instant.now(),
            id: UUID = UUID.randomUUID(),
        ): WorkoutSetEntity = WorkoutSetEntity(
            id = id,
            entryId = entryId,
            order = order,
            reps = set.reps,
            seconds = set.seconds,
            weightKg = set.weightKg,
            bySide = set.bothSides,
            rightReps = set.right?.reps,
            rightSeconds = set.right?.seconds,
            rightWeightKg = set.right?.weightKg,
            completedAt = completedAt,
            exerciseID = exerciseID,
            workoutStartedAt = workoutStartedAt,
        )
    }
}

/** An entry with its sets (unordered as loaded; use [orderedSets]). */
data class EntryWithSets(
    @Embedded val entry: WorkoutEntryEntity,
    @Relation(parentColumn = "id", entityColumn = "entryId")
    val sets: List<WorkoutSetEntity>,
) {
    val orderedSets: List<WorkoutSetEntity> get() = sets.sortedBy { it.order }
}

/** A workout with its entries and their sets: what iOS reaches through `workout.entries`. */
data class WorkoutWithEntries(
    @Embedded val workout: WorkoutEntity,
    @Relation(entity = WorkoutEntryEntity::class, parentColumn = "id", entityColumn = "workoutId")
    val entries: List<EntryWithSets>,
)
