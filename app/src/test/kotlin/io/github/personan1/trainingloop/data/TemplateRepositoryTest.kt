package io.github.personan1.trainingloop.data

import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.TemplateDefinition
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Templates: save, duplicate, reorder, delete, the limit (SPEC D8, D15, D26). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class TemplateRepositoryTest {
    private lateinit var h: RepositoryHarness
    private val templates get() = h.templates

    @BeforeTest
    fun setUp() {
        h = RepositoryHarness()
    }

    @AfterTest
    fun tearDown() = h.close()

    private suspend fun add(name: String, definition: TemplateDefinition = TemplateDefinition()): TemplateEntity =
        assertNotNull(templates.save(null, name, definition, "New Workout"))

    @Test
    fun newTemplatesGoAtTheEndAndBlankNamesAreUnique() = runTest {
        val legs = add("  Legs ")
        assertEquals("Legs", legs.name)
        assertEquals(0, legs.sortIndex)
        val blank = add(" ")
        assertEquals("New Workout", blank.name)
        assertEquals(1, blank.sortIndex)
        assertEquals("New Workout 2", add("").name)
        assertEquals(listOf("Legs", "New Workout", "New Workout 2"), templates.getAll().map { it.name })
    }

    @Test
    fun editingWritesDefinitionOnlyWhenChanged() = runTest {
        val squat = UUID.randomUUID()
        val legs = add("Legs", contents(squat, 50.0))
        val renamed = assertNotNull(templates.save(legs.id, "Legs day", legs.definition, "New Workout"))
        assertEquals("Legs day", renamed.name)
        assertEquals(legs.updatedAt, renamed.updatedAt)

        val changed = assertNotNull(templates.save(legs.id, "Legs day", contents(squat, 60.0), "New Workout"))
        assertTrue(changed.updatedAt >= legs.updatedAt)
        assertEquals(60.0, templates.get(legs.id)?.definition?.exercises?.single()?.sets?.single()?.weightKg)
        // A blank name while editing is unique among the others, not against itself.
        assertEquals("New Workout", templates.save(legs.id, "", changed.definition, "New Workout")?.name)
    }

    @Test
    fun duplicateGoesRightAfterTheOriginal() = runTest {
        val a = add("A")
        add("B")
        add("C")
        val copy = assertNotNull(templates.duplicate(a.id))
        assertEquals("A (2)", copy.name)
        assertEquals(listOf("A", "A (2)", "B", "C"), templates.getAll().map { it.name })
        assertEquals(listOf(0, 1, 2, 3), templates.getAll().map { it.sortIndex })
        assertEquals("A (3)", templates.duplicate(a.id)?.name)
    }

    @Test
    fun limitRefusesNewAndCopies() = runTest {
        val limited = TemplateRepository(h.db, maxTemplates = 2)
        val a = assertNotNull(limited.save(null, "A", TemplateDefinition(), "New Workout"))
        assertTrue(limited.canAdd())
        assertNotNull(limited.duplicate(a.id))
        assertFalse(limited.canAdd())
        assertNull(limited.duplicate(a.id))
        assertNull(limited.save(null, "C", TemplateDefinition(), "New Workout"))
        // Editing still works at the limit.
        assertEquals("A!", limited.save(a.id, "A!", TemplateDefinition(), "New Workout")?.name)
    }

    @Test
    fun reorderAndMove() = runTest {
        val a = add("A")
        val b = add("B")
        val c = add("C")
        templates.reorder(listOf(c.id, a.id, b.id))
        assertEquals(listOf("C", "A", "B"), templates.getAll().map { it.name })
        templates.move(from = 0, to = 2)
        assertEquals(listOf("A", "B", "C"), templates.getAll().map { it.name })
        assertEquals(listOf(0, 1, 2), templates.getAll().map { it.sortIndex })
    }

    @Test
    fun deleteKeepsSessionNamesAndHistory() = runTest {
        val squat = h.exercise()
        val legs = add("Legs", contents(squat.id, 50.0))
        val session = SessionEntity.create(CalendarDay(2026, 10, 5), name = "Old name", templateID = legs.id)
        h.db.sessionDao().insert(session)
        val workout = h.db.insertFinishedWorkout(day(1), contents(squat.id, 50.0), templateID = legs.id)
        assertEquals(1, templates.sessionCount(legs.id))

        templates.delete(listOf(legs.id))

        assertNull(templates.get(legs.id))
        val kept = assertNotNull(h.db.sessionDao().get(session.id))
        assertEquals("Legs", kept.name)
        assertEquals(legs.id, kept.templateID)
        assertNotNull(h.workouts.get(workout.id))
    }
}
