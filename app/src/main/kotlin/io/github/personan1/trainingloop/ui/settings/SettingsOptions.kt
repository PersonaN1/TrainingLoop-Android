package io.github.personan1.trainingloop.ui.settings

import androidx.annotation.StringRes
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.SoundSet
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.data.AppTheme

/** What the Sounds picker offers, in the iOS order. A null [set] is "Off". */
enum class SoundChoice(val set: SoundSet?, @StringRes val label: Int) {
    Off(null, R.string.settings_sound_off),
    Glass(SoundSet.Glass, R.string.settings_sound_glass),
    Marimba(SoundSet.Marimba, R.string.settings_sound_marimba),
    Note(SoundSet.Note, R.string.settings_sound_note),
    ;

    companion object {
        fun of(set: SoundSet?): SoundChoice = entries.first { it.set == set }
    }
}

/** iOS `WeightUnit.title`: "Kilograms" / "Pounds". */
@get:StringRes
val WeightUnit.label: Int
    get() = when (this) {
        WeightUnit.Kg -> R.string.settings_unit_kilograms
        WeightUnit.Lb -> R.string.settings_unit_pounds
    }

/** iOS `AppSettings.Theme.title`. */
@get:StringRes
val AppTheme.label: Int
    get() = when (this) {
        AppTheme.System -> R.string.settings_theme_system
        AppTheme.Light -> R.string.settings_theme_light
        AppTheme.Dark -> R.string.settings_theme_dark
    }

/** iOS `SettingsView.restChoices`: 0:30 to 5:00; a stored value outside the list stays selectable. */
fun restChoices(current: Int): List<Int> =
    if (current in REST_CHOICES) REST_CHOICES else (REST_CHOICES + current).sorted()

private val REST_CHOICES = listOf(30, 45, 60, 75, 90, 120, 150, 180, 240, 300)
