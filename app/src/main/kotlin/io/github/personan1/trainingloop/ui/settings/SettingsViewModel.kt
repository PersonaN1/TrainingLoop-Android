package io.github.personan1.trainingloop.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.personan1.trainingloop.core.SoundSet
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.data.AppSettings
import io.github.personan1.trainingloop.data.AppSettingsValues
import io.github.personan1.trainingloop.data.AppTheme
import io.github.personan1.trainingloop.data.ExerciseRepository
import io.github.personan1.trainingloop.tips.Tip
import io.github.personan1.trainingloop.tips.TipsStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the Settings tab shows: every setting, and the counts on the Exercises rows. */
data class SettingsUiState(
    val settings: AppSettingsValues,
    val hiddenCount: Int,
    val archivedCount: Int,
)

/**
 * iOS `SettingsView` (SPEC D20, DESIGN V12). Every change is saved at once, as the iOS bindings do. Flipping
 * "Calendar on Workouts" invalidates the Workouts-tab tip that points at it (iOS `WeekToggleTip`, D25, D26).
 */
class SettingsViewModel(
    private val settings: AppSettings,
    exercises: ExerciseRepository,
    private val tips: TipsStore,
) : ViewModel() {
    /** Null until the stored settings are read, so no default flashes. */
    val state: StateFlow<SettingsUiState?> = combine(
        settings.values,
        exercises.observeHiddenBuiltins().map { it.size }.distinctUntilChanged(),
        exercises.observeArchivedCustom().map { it.size }.distinctUntilChanged(),
    ) { values, hidden, archived -> SettingsUiState(values, hidden, archived) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    fun setWeightUnit(value: WeightUnit) = save { settings.setWeightUnit(value) }

    fun setDefaultRestSeconds(value: Int) = save { settings.setDefaultRestSeconds(value) }

    fun setAutoStartRest(value: Boolean) = save { settings.setAutoStartRest(value) }

    fun setSoundSet(value: SoundSet?) = save { settings.setSoundSet(value) }

    fun setVibration(value: Boolean) = save { settings.setVibration(value) }

    fun setVoicePrompts(value: Boolean) = save { settings.setVoicePrompts(value) }

    fun setIgnoreSilentMode(value: Boolean) = save { settings.setIgnoreSilentMode(value) }

    fun setShowOnLockScreen(value: Boolean) = save { settings.setShowOnLockScreen(value) }

    fun setKeepScreenOn(value: Boolean) = save { settings.setKeepScreenOn(value) }

    fun setTheme(value: AppTheme) = save { settings.setTheme(value) }

    fun setShowWeekOnWorkouts(value: Boolean) = save {
        settings.setShowWeekOnWorkouts(value)
        tips.dismiss(Tip.WeekToggle)
    }

    /** About → Show Tips Again (iOS `TipsSetup.showAgain`). The screen then opens the Workouts tab (D25). */
    fun showTipsAgain() = save { tips.showAgain() }

    private fun save(block: suspend () -> Unit): Job = viewModelScope.launch { block() }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L
    }
}
