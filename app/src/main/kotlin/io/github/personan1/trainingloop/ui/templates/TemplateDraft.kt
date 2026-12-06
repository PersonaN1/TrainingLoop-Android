package io.github.personan1.trainingloop.ui.templates

import io.github.personan1.trainingloop.core.MergeError
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.core.TemplateExercise
import io.github.personan1.trainingloop.core.TemplateItem
import io.github.personan1.trainingloop.core.appendExercises
import io.github.personan1.trainingloop.core.default
import io.github.personan1.trainingloop.core.mergeExercisesIntoSuperset
import io.github.personan1.trainingloop.core.moveExercises
import io.github.personan1.trainingloop.core.new
import io.github.personan1.trainingloop.core.replaceExercise
import io.github.personan1.trainingloop.core.updateExercise
import io.github.personan1.trainingloop.core.updateSuperset
import java.util.UUID

/** Which rest the duration sheet edits (iOS `RestEditing.Kind`). */
sealed interface RestKind {
    /** A plain exercise's rest after each set. */
    data class Exercise(val exerciseItemId: UUID) : RestKind

    /** Between exercises inside a superset's round. */
    data class Within(val supersetId: UUID) : RestKind

    /** After a superset's round. */
    data class After(val supersetId: UUID) : RestKind
}

/** What the picker was opened for (iOS `PickerTarget`); travels as the picker's request key. */
sealed interface PickerTarget {
    data object Add : PickerTarget

    data class AddToSuperset(val supersetId: UUID) : PickerTarget

    /** A template exercise's ID. */
    data class Replace(val exerciseItemId: UUID) : PickerTarget

    val requestKey: String
        get() = when (this) {
            Add -> ADD
            is AddToSuperset -> "$SUPERSET$supersetId"
            is Replace -> "$REPLACE$exerciseItemId"
        }

    val isReplace: Boolean get() = this is Replace

    companion object {
        private const val ADD = "add"
        private const val SUPERSET = "superset:"
        private const val REPLACE = "replace:"

        fun fromRequestKey(key: String): PickerTarget? = runCatching {
            when {
                key == ADD -> Add
                key.startsWith(SUPERSET) -> AddToSuperset(UUID.fromString(key.removePrefix(SUPERSET)))
                key.startsWith(REPLACE) -> Replace(UUID.fromString(key.removePrefix(REPLACE)))
                else -> null
            }
        }.getOrNull()
    }
}

/** A picked exercise as the editor needs it. */
data class PickedExercise(val id: UUID, val measure: Measure, val weighted: Boolean)

/**
 * The editing done on a template's working copy (iOS `TemplateEditorView` without the views): the editor writes
 * only on Done (SPEC D3–D5, DESIGN V6). Pure, so the view model and its tests share it.
 */
object TemplateDraft {
    /** 30 s between exercises as in the examples (SPEC D18); the usual rest after a round. */
    const val MERGE_REST_WITHIN_SECONDS = 30

    /** Rest wheels: up to 10 minutes. */
    val restRange: IntRange = 0..600

    /** iOS `measure(of:)`: the exercise's, or guessed from the sets when the exercise is gone. */
    fun measure(item: TemplateExercise, known: Measure?): Measure =
        known ?: if (item.sets.firstOrNull()?.seconds != null) Measure.Time else Measure.Reps

    /** The picker's result (iOS `apply(_:picked:)`). */
    fun apply(
        definition: TemplateDefinition,
        target: PickerTarget,
        picked: List<PickedExercise>,
        defaultRestSeconds: Int,
    ): TemplateDefinition {
        fun newExercises() = picked.map { TemplateExercise.new(it.id, it.measure, defaultRestSeconds) }
        return when (target) {
            PickerTarget.Add -> definition.copy(items = definition.items + newExercises().map { TemplateItem.Exercise(it) })
            is PickerTarget.AddToSuperset -> definition.appendExercises(newExercises(), target.supersetId)
            is PickerTarget.Replace -> {
                val exercise = picked.firstOrNull() ?: return definition
                val replaced = definition.replaceExercise(target.exerciseItemId, exercise.id, exercise.measure)
                if (exercise.weighted) {
                    replaced
                } else {
                    replaced.updateExercise(target.exerciseItemId) { item ->
                        item.copy(sets = item.sets.map { it.copy(weightKg = null) })
                    }
                }
            }
        }
    }

    /** "Add Set" copies the last set (SPEC D4), so a pyramid only needs the changed value. */
    fun addSet(definition: TemplateDefinition, exerciseItemId: UUID, measure: Measure): TemplateDefinition =
        definition.updateExercise(exerciseItemId) { item ->
            item.copy(sets = item.sets + (item.sets.lastOrNull() ?: PlannedSet.default(measure)))
        }

    /** The set sheet's Done; null is "Delete Set", refused for the only set. */
    fun setSet(definition: TemplateDefinition, exerciseItemId: UUID, index: Int, set: PlannedSet?): TemplateDefinition =
        definition.updateExercise(exerciseItemId) { item ->
            when {
                index !in item.sets.indices -> item
                set != null -> item.copy(sets = item.sets.toMutableList().also { it[index] = set })
                item.sets.size > 1 -> item.copy(sets = item.sets.filterIndexed { i, _ -> i != index })
                else -> item
            }
        }

    fun restSeconds(definition: TemplateDefinition, kind: RestKind): Int = when (kind) {
        is RestKind.Exercise -> definition.allExercises().firstOrNull { it.id == kind.exerciseItemId }?.restSeconds ?: 0
        is RestKind.Within -> supersetOf(definition, kind.supersetId)?.restWithinSeconds ?: 0
        is RestKind.After -> supersetOf(definition, kind.supersetId)?.restAfterSeconds ?: 0
    }

    fun setRest(definition: TemplateDefinition, kind: RestKind, seconds: Int): TemplateDefinition {
        val value = seconds.coerceIn(restRange)
        return when (kind) {
            is RestKind.Exercise -> definition.updateExercise(kind.exerciseItemId) { it.copy(restSeconds = value) }
            is RestKind.Within -> definition.updateSuperset(kind.supersetId) { it.copy(restWithinSeconds = value) }
            is RestKind.After -> definition.updateSuperset(kind.supersetId) { it.copy(restAfterSeconds = value) }
        }
    }

    /** "Merge into Superset" with exercises picked in select mode; the error explains a refusal. */
    fun merge(definition: TemplateDefinition, selection: Set<UUID>, defaultRestSeconds: Int): Result<TemplateDefinition> =
        try {
            Result.success(
                definition.mergeExercisesIntoSuperset(selection, MERGE_REST_WITHIN_SECONDS, defaultRestSeconds),
            )
        } catch (error: MergeError) {
            Result.failure(error)
        }

    /**
     * A drag in select mode ended: [exerciseItemId] went from its row to [toIndex] of the flat rows. Swift's
     * `onMove` destination counts the rows before the move.
     */
    fun moveRow(definition: TemplateDefinition, exerciseItemId: UUID, toIndex: Int): TemplateDefinition {
        val ids = FlatExerciseRow.rows(definition.items).map { it.exercise.id }
        val from = ids.indexOf(exerciseItemId)
        if (from < 0 || toIndex !in ids.indices || from == toIndex) return definition
        return definition.moveExercises(listOf(from), if (toIndex > from) toIndex + 1 else toIndex)
    }

    private fun TemplateDefinition.allExercises() = exercises

    private fun supersetOf(definition: TemplateDefinition, id: UUID) =
        definition.items.firstNotNullOfOrNull { (it as? TemplateItem.Superset)?.superset?.takeIf { s -> s.id == id } }
}
