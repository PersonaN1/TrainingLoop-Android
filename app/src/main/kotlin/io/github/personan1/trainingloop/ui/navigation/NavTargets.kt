package io.github.personan1.trainingloop.ui.navigation

import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.MuscleGroup
import java.util.UUID

/** iOS `ExercisePickerView.Mode`. */
enum class ExercisePickerMode {
    /** Several exercises at once, in the order they were ticked: "Add (N)". */
    Add,

    /** Exactly one; a tap picks it and closes the picker. */
    Replace,
}

/** What the custom exercise editor opens with (iOS `ExerciseDraft` initializers). */
sealed interface ExerciseEditorTarget {
    /** iOS `ExerciseDraft(primaryGroup:equipment:)` plus the picker's search text as [name]. */
    data class New(
        val primaryGroup: MuscleGroup = MuscleGroup.FullBody,
        val equipment: Equipment = Equipment.Bodyweight,
        val name: String = "",
    ) : ExerciseEditorTarget

    /** iOS `ExerciseDraft(editing:)`: a custom exercise. */
    data class Edit(val exerciseId: UUID) : ExerciseEditorTarget

    /** iOS `ExerciseDraft(copying:name:)` ("Duplicate", SPEC D8): a new exercise with [source]'s fields. */
    data class Copy(val sourceId: UUID, val name: String) : ExerciseEditorTarget
}

internal fun Route.ExerciseEditor.toTarget(): ExerciseEditorTarget {
    exerciseId?.let { return ExerciseEditorTarget.Edit(UUID.fromString(it)) }
    copyOfId?.let { return ExerciseEditorTarget.Copy(UUID.fromString(it), name.orEmpty()) }
    return ExerciseEditorTarget.New(
        primaryGroup = primaryGroup?.let(MuscleGroup::fromRawValue) ?: MuscleGroup.FullBody,
        equipment = equipment?.let(Equipment::fromRawValue) ?: Equipment.Bodyweight,
        name = name.orEmpty(),
    )
}

internal fun ExerciseEditorTarget.toRoute(): Route.ExerciseEditor = when (this) {
    is ExerciseEditorTarget.New -> Route.ExerciseEditor(
        name = name.ifEmpty { null },
        primaryGroup = primaryGroup.rawValue,
        equipment = equipment.rawValue,
    )
    is ExerciseEditorTarget.Edit -> Route.ExerciseEditor(exerciseId = exerciseId.toString())
    is ExerciseEditorTarget.Copy -> Route.ExerciseEditor(copyOfId = sourceId.toString(), name = name)
}
