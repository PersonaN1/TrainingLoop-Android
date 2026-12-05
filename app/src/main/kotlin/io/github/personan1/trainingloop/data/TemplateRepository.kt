package io.github.personan1.trainingloop.data

import androidx.room.withTransaction
import io.github.personan1.trainingloop.core.ExerciseName
import io.github.personan1.trainingloop.core.Limits
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.core.TemplateNaming
import io.github.personan1.trainingloop.core.cappedName
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.Flow

/**
 * Templates: create, edit, duplicate, reorder, delete, within the template limit (SPEC D8, D15). Ports the store
 * work of iOS `TemplateListView`, `TemplateEditorView.save`, `ModelContext.duplicate` and the template delete with
 * `keepSessionNames` (D26). The iCloud-only `ExampleDeletions` is not ported.
 */
class TemplateRepository(
    private val database: TrainingLoopDatabase,
    private val now: () -> Instant = Instant::now,
    private val maxTemplates: Int = Limits.maxTemplates,
) {
    private val templates = database.templateDao()
    private val sessions = database.sessionDao()

    /** The list's order: `sortIndex`, then `createdAt`. */
    fun observeAll(): Flow<List<TemplateEntity>> = templates.observeAll()

    fun observe(id: UUID): Flow<TemplateEntity?> = templates.observe(id)

    suspend fun getAll(): List<TemplateEntity> = templates.getAll()

    suspend fun get(id: UUID): TemplateEntity? = templates.get(id)

    suspend fun count(): Int = templates.count()

    /** "New Template" and "Duplicate" are refused at the limit (SPEC D8). */
    suspend fun canAdd(): Boolean = templates.count() < maxTemplates

    /** Sessions that plan the template, for "Delete this template?" (D26; iOS `templateDeleteMessage`). */
    suspend fun sessionCount(templateId: UUID): Int = sessions.countForTemplate(templateId)

    /**
     * The editor's "Save" (iOS `TemplateEditorView.save`): the name trimmed, a blank one becomes [defaultName]
     * ("New Workout") made unique among the other templates; the definition is written only when it changed
     * (that moves `updatedAt`). [id] null adds a template at the end of the list; null is returned when that is
     * refused at the limit.
     */
    suspend fun save(id: UUID?, name: String, definition: TemplateDefinition, defaultName: String): TemplateEntity? =
        database.withTransaction {
            val existing = id?.let { templates.get(it) }
            val trimmed = name.trim()
            val finalName = if (trimmed.isEmpty()) {
                val others = if (existing != null) templates.namesExcept(existing.id) else templates.names()
                TemplateNaming.unique(defaultName, others)
            } else {
                trimmed.cappedName
            }
            if (existing != null) {
                var updated = existing.copy(name = finalName)
                if (existing.definition != definition) updated = updated.withDefinition(definition, now().storedInstant())
                if (updated != existing) templates.update(updated)
                updated
            } else {
                if (templates.count() >= maxTemplates) return@withTransaction null
                val sortIndex = (templates.maxSortIndex() ?: -1) + 1
                val created = TemplateEntity.create(finalName, definition, sortIndex, id = id ?: UUID.randomUUID(), now = now().storedInstant())
                templates.insert(created)
                created
            }
        }

    /** "Update template" from elsewhere: the new definition, `updatedAt` moved. */
    suspend fun setDefinition(id: UUID, definition: TemplateDefinition) {
        templates.setDefinitionData(id, definition.toJson(), now().storedInstant())
    }

    /** A copy right after the original, "Name (2)"; null at the template limit (SPEC D8; iOS `duplicate`). */
    suspend fun duplicate(id: UUID): TemplateEntity? = database.withTransaction {
        val all = templates.getAll()
        val template = all.firstOrNull { it.id == id } ?: return@withTransaction null
        if (all.size >= maxTemplates) return@withTransaction null
        val name = ExerciseName.copyName(of = template.name, otherNames = all.map { it.name })
        for (other in all) {
            if (other.sortIndex > template.sortIndex) templates.setSortIndex(other.id, other.sortIndex + 1)
        }
        val copy = TemplateEntity.create(name, template.definition, template.sortIndex + 1, now = now().storedInstant())
        templates.insert(copy)
        copy
    }

    /** The list in a new order (iOS `move`): each template's index becomes its position in [orderedIds]. */
    suspend fun reorder(orderedIds: List<UUID>) = database.withTransaction {
        val current = templates.getAll().associateBy { it.id }
        orderedIds.forEachIndexed { index, id ->
            val template = current[id] ?: return@forEachIndexed
            if (template.sortIndex != index) templates.setSortIndex(id, index)
        }
    }

    /** Moves the template at [from] to [to] in the current list order (a drag in the list). */
    suspend fun move(from: Int, to: Int) {
        val ids = templates.getAll().map { it.id }.toMutableList()
        if (from !in ids.indices || to !in ids.indices) return
        ids.add(to, ids.removeAt(from))
        reorder(ids)
    }

    /**
     * Deletes templates (iOS `delete(ids:)`): History stays (D16); sessions that plan one keep its name and its ID
     * (D26).
     */
    suspend fun delete(ids: Collection<UUID>) {
        if (ids.isEmpty()) return
        database.withTransaction {
            for (template in templates.getAll()) {
                if (template.id in ids) sessions.keepNames(template.id, template.name)
            }
            templates.deleteByIds(ids.toSet())
        }
    }
}
