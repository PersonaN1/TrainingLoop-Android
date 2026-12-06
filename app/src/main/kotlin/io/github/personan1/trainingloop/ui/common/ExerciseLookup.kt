package io.github.personan1.trainingloop.ui.common

import android.content.res.Resources
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.data.ExerciseEntity
import java.util.UUID

/**
 * All exercises by ID, archived and hidden included: a template may still use them (iOS `ExerciseLookup`).
 * Build it from `ExerciseRepository.observeAll()`, not `observeVisible()`.
 */
class ExerciseLookup(exercises: List<ExerciseEntity>) {
    private val byId: Map<UUID, ExerciseEntity> = exercises.reversed().associateBy { it.id }

    operator fun get(id: UUID): ExerciseEntity? = byId[id]

    /** The exercise's name, or "Unknown Exercise". */
    fun name(id: UUID, resources: Resources): String =
        byId[id]?.name ?: resources.getString(R.string.common_unknown_exercise)

    companion object {
        val Empty = ExerciseLookup(emptyList())
    }
}
