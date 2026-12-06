package io.github.personan1.trainingloop.ui.settings

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.data.ExerciseRepository
import io.github.personan1.trainingloop.ui.exercises.nameComparator
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The two lists under Settings → Exercises (SPEC D8, D20). */
enum class RestoreKind(
    @StringRes val title: Int,
    @StringRes val emptyText: Int,
    @StringRes val action: Int,
) {
    /** iOS `HiddenExercisesView`: built-in exercises hidden from the catalog; Show returns them. */
    Hidden(R.string.settings_hidden_exercises, R.string.settings_hidden_empty, R.string.settings_action_show),

    /** iOS `ArchivedExercisesView`: custom exercises deleted after they reached History; Restore returns them. */
    Archived(R.string.settings_archive, R.string.settings_archive_empty, R.string.settings_action_restore),
}

data class RestoreRow(val id: UUID, val name: String)

/** iOS `ExerciseRestoreList`: the exercises sorted by name (`localizedStandardCompare`), each with its action. */
class RestoreExercisesViewModel(
    private val kind: RestoreKind,
    private val exercises: ExerciseRepository,
    private val locale: () -> Locale = Locale::getDefault,
) : ViewModel() {
    /** Null until the list is read. */
    val rows: StateFlow<List<RestoreRow>?> = when (kind) {
        RestoreKind.Hidden -> exercises.observeHiddenBuiltins()
        RestoreKind.Archived -> exercises.observeArchivedCustom()
    }
        .map { list ->
            val names = nameComparator(locale())
            list.map { RestoreRow(it.id, it.name) }.sortedWith(compareBy(names) { it.name })
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    fun restore(id: UUID): Job = viewModelScope.launch {
        when (kind) {
            RestoreKind.Hidden -> exercises.setHidden(id, hidden = false)
            RestoreKind.Archived -> exercises.setArchived(id, archived = false)
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
