package io.github.personan1.trainingloop.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.personan1.trainingloop.core.ActiveWorkout
import io.github.personan1.trainingloop.core.BuiltinExercise
import io.github.personan1.trainingloop.core.BuiltinExercises
import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.Muscle
import io.github.personan1.trainingloop.core.MuscleGroup
import java.time.Instant
import java.util.UUID

/**
 * A built-in ([builtinKey] set) or custom exercise (TECH T2). Mirrors iOS `Exercise`. Enums are stored as raw
 * strings, so a value added in a later version doesn't break older rows. A built-in exercise's [id] is the
 * catalog's stable UUID ([BuiltinExercise.exerciseID]), the same as on iOS.
 */
@Entity(tableName = "exercise", indices = [Index("builtinKey")])
data class ExerciseEntity(
    @PrimaryKey val id: UUID = UUID.randomUUID(),
    /** Key in `BuiltinExercises`; null for a custom exercise. */
    val builtinKey: String? = null,
    /** The user's name; null for a built-in exercise, whose name comes from the catalog. */
    val customName: String? = null,
    val measureRaw: String = Measure.Reps.rawValue,
    val weighted: Boolean = true,
    val primaryGroupRaw: String = MuscleGroup.FullBody.rawValue,
    /** Target muscles (SPEC D9), any group's, as raw values. */
    val musclesRaw: List<String> = emptyList(),
    /** Left and right are recorded separately (SPEC D23). */
    val bySide: Boolean = false,
    val equipmentRaw: String = Equipment.Other.rawValue,
    val note: String = "",
    val isHidden: Boolean = false,
    val isArchived: Boolean = false,
    val createdAt: Instant = Instant.now(),
) {
    val measure: Measure get() = Measure.fromRawValue(measureRaw) ?: Measure.Reps

    val primaryGroup: MuscleGroup get() = MuscleGroup.fromStoredRawValue(primaryGroupRaw) ?: MuscleGroup.FullBody

    /** The primary group's muscles first, then the others, each in catalog order. */
    val muscles: List<Muscle>
        get() = Muscle.ordered(musclesRaw.mapNotNull(Muscle::fromRawValue), primaryGroup)

    val equipment: Equipment get() = Equipment.fromStoredRawValue(equipmentRaw) ?: Equipment.Other

    /** The way it records its sets, for the running workout. */
    val kind: ActiveWorkout.Kind get() = ActiveWorkout.Kind(measure, weighted, bySide)

    val builtin: BuiltinExercise? get() = builtinKey?.let(BuiltinExercises::exercise)

    val isCustom: Boolean get() = builtinKey == null

    /** Built-in names follow the interface language (the device locale, `ru` or English). */
    val name: String get() = builtin?.name ?: customName.orEmpty()

    fun name(languageCode: String): String = builtin?.name(languageCode) ?: customName.orEmpty()

    /**
     * Names that search and the uniqueness check compare against: a built-in exercise in every language,
     * so a custom "Bench Press" doesn't clash only after the interface language changes.
     */
    val allNames: List<String>
        get() = builtin?.let { b -> listOf("en", "ru").map(b::name) } ?: listOf(customName.orEmpty())

    /** iOS setter `muscles = …`: stored in order for the current primary group. */
    fun withMuscles(muscles: Collection<Muscle>): ExerciseEntity =
        copy(musclesRaw = Muscle.ordered(muscles, primaryGroup).map(Muscle::rawValue))

    /** iOS setter `primaryGroup = …`; muscles keep their stored order as on iOS. */
    fun withPrimaryGroup(group: MuscleGroup): ExerciseEntity = copy(primaryGroupRaw = group.rawValue)

    companion object {
        /** iOS `Exercise(builtin:)`. */
        fun builtin(builtin: BuiltinExercise, now: Instant = Instant.now()): ExerciseEntity {
            val base = ExerciseEntity(
                id = builtin.exerciseID,
                builtinKey = builtin.key,
                measureRaw = builtin.measure.rawValue,
                weighted = builtin.weighted,
                primaryGroupRaw = builtin.primaryGroup.rawValue,
                bySide = builtin.bySide,
                equipmentRaw = builtin.equipment.rawValue,
                createdAt = now,
            )
            return base.withMuscles(builtin.muscles)
        }

        /** iOS `Exercise(name:measure:weighted:primaryGroup:equipment:)`. */
        fun custom(
            name: String,
            measure: Measure,
            weighted: Boolean,
            primaryGroup: MuscleGroup,
            equipment: Equipment,
            id: UUID = UUID.randomUUID(),
            now: Instant = Instant.now(),
        ): ExerciseEntity = ExerciseEntity(
            id = id,
            customName = name,
            measureRaw = measure.rawValue,
            weighted = weighted,
            primaryGroupRaw = primaryGroup.rawValue,
            equipmentRaw = equipment.rawValue,
            createdAt = now,
        )
    }
}
