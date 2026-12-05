package io.github.personan1.trainingloop.data

import android.util.Log
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.personan1.trainingloop.core.TemplateDefinition
import java.time.Instant
import java.util.UUID

/**
 * A template: list fields plus the whole structure as one JSON value (TECH T2, ADR 0001). Mirrors iOS `Template`.
 * [definitionData] is the `TemplateDefinition` JSON in the iOS format ([TemplateDefinition.toJson]).
 */
@Entity(tableName = "template", indices = [Index("sortIndex"), Index("exampleKey")])
data class TemplateEntity(
    @PrimaryKey val id: UUID = UUID.randomUUID(),
    val name: String = "",
    val sortIndex: Int = 0,
    val createdAt: Instant = Instant.now(),
    val updatedAt: Instant = Instant.now(),
    /** Cache for the template card (DESIGN V5). */
    val lastPerformedAt: Instant? = null,
    val definitionData: String = TemplateDefinition().toJson(),
    /** Key in `ExampleTemplates` of the example it was created as (SPEC D18); null for own templates and copies. */
    val exampleKey: String? = null,
) {
    /** A damaged template shows up empty instead of stopping the app, as on iOS. */
    val definition: TemplateDefinition
        get() = try {
            TemplateDefinition.fromJson(definitionData)
        } catch (error: IllegalArgumentException) {
            // kotlinx.serialization's SerializationException is an IllegalArgumentException.
            logError(error)
            TemplateDefinition()
        }

    /** iOS setter `definition = …`: also moves [updatedAt]. */
    fun withDefinition(definition: TemplateDefinition, now: Instant = Instant.now()): TemplateEntity =
        copy(definitionData = definition.toJson(), updatedAt = now)

    companion object {
        private const val LOG_TAG = "TemplateEntity"

        /** iOS `Template(name:definition:sortIndex:)`. */
        fun create(
            name: String,
            definition: TemplateDefinition,
            sortIndex: Int,
            id: UUID = UUID.randomUUID(),
            exampleKey: String? = null,
            now: Instant = Instant.now(),
        ): TemplateEntity = TemplateEntity(
            id = id,
            name = name,
            sortIndex = sortIndex,
            createdAt = now,
            updatedAt = now,
            definitionData = definition.toJson(),
            exampleKey = exampleKey,
        )

        private fun logError(error: Throwable) {
            try {
                Log.e(LOG_TAG, "Template definition can't be decoded", error)
            } catch (_: RuntimeException) {
                // android.util.Log is not available in plain JVM tests.
            }
        }
    }
}
