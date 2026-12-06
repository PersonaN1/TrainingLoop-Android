package io.github.personan1.trainingloop.ui.exercises

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.ExerciseFilter
import io.github.personan1.trainingloop.core.MuscleGroup
import io.github.personan1.trainingloop.data.ExerciseRepository
import io.github.personan1.trainingloop.ui.navigation.ExerciseEditorTarget
import io.github.personan1.trainingloop.ui.navigation.ExercisePickerMode
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/** "Create Exercise" open inside the picker; [number] keeps each editor's view model apart. */
@Immutable
data class PickerEditor(val target: ExerciseEditorTarget.New, val number: Int) {
    val viewModelKey: String get() = "picker-editor-$number"
}

@Immutable
data class ExercisePickerUiState(
    val sections: List<CatalogSection>? = null,
    val search: String = "",
    val filter: ExerciseFilter = ExerciseFilter(),
    /** Picked exercises, in the order they were ticked (Add mode). */
    val picked: List<UUID> = emptyList(),
    val editor: PickerEditor? = null,
    val limitReached: Boolean = false,
)

/**
 * The catalog as a picker (iOS `ExercisePickerView`, DESIGN V6): search, filter and several exercises at once,
 * "Add (N)"; or exactly one for "Replace". "Create Exercise" opens the editor right here; the new exercise comes
 * back picked.
 */
class ExercisePickerViewModel(
    val mode: ExercisePickerMode,
    private val exercises: ExerciseRepository,
    private val locale: () -> Locale = Locale::getDefault,
) : ViewModel() {
    private val search = MutableStateFlow("")
    private val filter = MutableStateFlow(ExerciseFilter())
    private val picked = MutableStateFlow<List<UUID>>(emptyList())
    private val extras = MutableStateFlow(Extras())
    private var editorNumber = 0

    private data class Extras(val editor: PickerEditor? = null, val limitReached: Boolean = false)

    val state: StateFlow<ExercisePickerUiState> = combine(
        exercises.observeVisible(),
        search,
        filter,
        picked,
        extras,
    ) { list, search, filter, picked, extras ->
        ExercisePickerUiState(
            sections = catalogSections(list, filter, search, locale = locale()),
            search = search,
            filter = filter,
            picked = picked,
            editor = extras.editor,
            limitReached = extras.limitReached,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ExercisePickerUiState())

    fun setSearch(text: String) {
        search.value = text
    }

    fun setFilter(value: ExerciseFilter) {
        filter.value = value
    }

    /** A tap in Add mode ticks or unticks; Replace picks at once (the screen calls `onPick`). */
    fun toggle(id: UUID) = picked.update { if (id in it) it - id else it + id }

    /**
     * "Create Exercise": starts with the search text as the name and the filter's group and equipment; at the
     * limit the alert shows instead (SPEC D8).
     */
    suspend fun createExercise() {
        if (!exercises.canAddCustom()) {
            extras.update { it.copy(limitReached = true) }
            return
        }
        val current = filter.value
        val target = ExerciseEditorTarget.New(
            primaryGroup = current.group ?: MuscleGroup.FullBody,
            equipment = current.equipment ?: Equipment.Bodyweight,
            name = search.value.trim(),
        )
        editorNumber += 1
        extras.update { it.copy(editor = PickerEditor(target, editorNumber)) }
    }

    /**
     * The editor saved [id]. Add mode: it is ticked and the search cleared, so the list shows it; returns null.
     * Replace mode: returns the pick to hand over.
     */
    fun created(id: UUID): List<UUID>? {
        extras.update { it.copy(editor = null) }
        return when (mode) {
            ExercisePickerMode.Replace -> listOf(id)
            ExercisePickerMode.Add -> {
                picked.update { if (id in it) it else it + id }
                search.value = ""
                null
            }
        }
    }

    fun closeEditor() = extras.update { it.copy(editor = null) }

    fun dismissLimit() = extras.update { it.copy(limitReached = false) }

    /**
     * Back to a fresh picker after a pick or Cancel: a host that keeps the view model (the workout overlay, not a
     * route) opens it clean next time.
     */
    fun reset() {
        search.value = ""
        filter.value = ExerciseFilter()
        picked.value = emptyList()
        extras.value = Extras()
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
