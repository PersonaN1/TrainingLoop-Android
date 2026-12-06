package io.github.personan1.trainingloop.ui.common

/**
 * Selection mode of a list (iOS `SelectionToolbar`, DESIGN V6): Select / Done, Select All / Deselect All,
 * Delete (N) with confirmation. Immutable; keep it in a view model's state or in `rememberSaveable` with a
 * custom saver. The screen hides the root bar with `HideBottomBarWhile(selection.active)`, shows
 * `SelectionBottomBar` while [active], and closes the mode on Back (`BackHandler(selection.active)`).
 */
data class ListSelection<K>(val active: Boolean = false, val selected: Set<K> = emptySet()) {
    fun start(): ListSelection<K> = ListSelection(active = true)

    fun finish(): ListSelection<K> = ListSelection()

    fun toggle(id: K): ListSelection<K> = copy(selected = if (id in selected) selected - id else selected + id)

    fun allSelected(allIds: Collection<K>): Boolean = allIds.isNotEmpty() && selected.containsAll(allIds)

    fun toggleAll(allIds: Collection<K>): ListSelection<K> =
        copy(selected = if (allSelected(allIds)) emptySet() else allIds.toSet())

    /** Drops items that no longer exist (iOS `onChange(of: allIDs) { selection.formIntersection }`). */
    fun retain(allIds: Collection<K>): ListSelection<K> = copy(selected = selected.intersect(allIds.toSet()))

    /** After deleting [deleted]: selection mode ends when every item was deleted (iOS `confirmDelete`). */
    fun afterDelete(deleted: Set<K>, allIdsBefore: Collection<K>): ListSelection<K> =
        if (allIdsBefore.size == deleted.size) finish() else copy(selected = selected - deleted)
}
