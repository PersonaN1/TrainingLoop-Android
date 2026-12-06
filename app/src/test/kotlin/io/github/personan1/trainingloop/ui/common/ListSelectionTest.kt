package io.github.personan1.trainingloop.ui.common

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ListSelectionTest {
    private val all = listOf(1, 2, 3)

    @Test
    fun selectAllTogglesBack() {
        var selection = ListSelection<Int>().start()
        assertTrue(selection.active)
        selection = selection.toggleAll(all)
        assertTrue(selection.allSelected(all))
        selection = selection.toggleAll(all)
        assertEquals(emptySet(), selection.selected)
        assertFalse(selection.allSelected(emptyList()))
    }

    @Test
    fun retainDropsGoneItems() {
        val selection = ListSelection(active = true, selected = setOf(1, 2)).retain(listOf(2, 3))
        assertEquals(setOf(2), selection.selected)
    }

    @Test
    fun deletingEverythingEndsSelection() {
        val some = ListSelection(active = true, selected = setOf(1, 2)).afterDelete(setOf(1, 2), all)
        assertTrue(some.active)
        assertEquals(emptySet(), some.selected)
        val everything = ListSelection(active = true, selected = all.toSet()).afterDelete(all.toSet(), all)
        assertFalse(everything.active)
    }
}
