package io.github.personan1.trainingloop.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.personan1.trainingloop.core.SoundSet
import io.github.personan1.trainingloop.core.WeightUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** iOS `AppSettings.Theme`; [rawValue] is the stored value, the same as on iOS. */
enum class AppTheme(val rawValue: String) {
    System("system"),
    Light("light"),
    Dark("dark"),
    ;

    companion object {
        fun fromRawValue(rawValue: String): AppTheme? = entries.firstOrNull { it.rawValue == rawValue }
    }
}

/** Immutable snapshot of the Settings tab (SPEC D20, DESIGN V12). Defaults are from SPEC D20, as on iOS. */
data class AppSettingsValues(
    // Workout
    val weightUnit: WeightUnit = WeightUnit.Kg,
    val defaultRestSeconds: Int = 90,
    val autoStartRest: Boolean = true,
    // Sound and haptics
    /** Null is "Off". */
    val soundSet: SoundSet? = SoundSet.Glass,
    val vibration: Boolean = true,
    val voicePrompts: Boolean = false,
    val ignoreSilentMode: Boolean = true,
    // Display
    val showOnLockScreen: Boolean = true,
    val keepScreenOn: Boolean = true,
    val theme: AppTheme = AppTheme.System,
    /** The week strip at the top of the Workouts tab (SPEC D26); the Calendar tab stays either way. */
    val showWeekOnWorkouts: Boolean = true,
)

/**
 * User preferences on Preferences DataStore, mirroring iOS `AppSettings` key for key. No iCloud key-value
 * mirroring on Android (PARITY "Different"): the values stay on the device.
 */
class AppSettings(private val dataStore: DataStore<Preferences>) {
    val values: Flow<AppSettingsValues> = dataStore.data.map { it.toValues() }.distinctUntilChanged()

    suspend fun setWeightUnit(value: WeightUnit) = set(Keys.weightUnit, value.rawValue)

    suspend fun setDefaultRestSeconds(value: Int) = set(Keys.defaultRestSeconds, value)

    suspend fun setAutoStartRest(value: Boolean) = set(Keys.autoStartRest, value)

    suspend fun setSoundSet(value: SoundSet?) = set(Keys.soundSet, value?.rawValue ?: OFF)

    suspend fun setVibration(value: Boolean) = set(Keys.vibration, value)

    suspend fun setVoicePrompts(value: Boolean) = set(Keys.voicePrompts, value)

    suspend fun setIgnoreSilentMode(value: Boolean) = set(Keys.ignoreSilentMode, value)

    suspend fun setShowOnLockScreen(value: Boolean) = set(Keys.showOnLockScreen, value)

    suspend fun setKeepScreenOn(value: Boolean) = set(Keys.keepScreenOn, value)

    suspend fun setTheme(value: AppTheme) = set(Keys.theme, value.rawValue)

    suspend fun setShowWeekOnWorkouts(value: Boolean) = set(Keys.showWeekOnWorkouts, value)

    private suspend fun <T> set(key: Preferences.Key<T>, value: T) {
        dataStore.edit { it[key] = value }
    }

    private fun Preferences.toValues(): AppSettingsValues {
        val defaults = AppSettingsValues()
        val storedSet = this[Keys.soundSet]
        return AppSettingsValues(
            weightUnit = this[Keys.weightUnit]?.let(WeightUnit::fromRawValue) ?: defaults.weightUnit,
            defaultRestSeconds = this[Keys.defaultRestSeconds] ?: defaults.defaultRestSeconds,
            autoStartRest = this[Keys.autoStartRest] ?: defaults.autoStartRest,
            // A set that no longer exists falls back to the default rather than to Off.
            soundSet = if (storedSet == OFF) null else storedSet?.let(SoundSet::fromRawValue) ?: defaults.soundSet,
            vibration = this[Keys.vibration] ?: defaults.vibration,
            voicePrompts = this[Keys.voicePrompts] ?: defaults.voicePrompts,
            ignoreSilentMode = this[Keys.ignoreSilentMode] ?: defaults.ignoreSilentMode,
            showOnLockScreen = this[Keys.showOnLockScreen] ?: defaults.showOnLockScreen,
            keepScreenOn = this[Keys.keepScreenOn] ?: defaults.keepScreenOn,
            theme = this[Keys.theme]?.let(AppTheme::fromRawValue) ?: defaults.theme,
            showWeekOnWorkouts = this[Keys.showWeekOnWorkouts] ?: defaults.showWeekOnWorkouts,
        )
    }

    /** The iOS UserDefaults keys. */
    private object Keys {
        val weightUnit = stringPreferencesKey("weightUnit")
        val defaultRestSeconds = intPreferencesKey("defaultRestSeconds")
        val autoStartRest = booleanPreferencesKey("autoStartRest")
        val soundSet = stringPreferencesKey("soundSet")
        val vibration = booleanPreferencesKey("vibration")
        val voicePrompts = booleanPreferencesKey("voicePrompts")
        val ignoreSilentMode = booleanPreferencesKey("ignoreSilentMode")
        val showOnLockScreen = booleanPreferencesKey("showOnLockScreen")
        val keepScreenOn = booleanPreferencesKey("keepScreenOn")
        val theme = stringPreferencesKey("theme")
        val showWeekOnWorkouts = booleanPreferencesKey("showWeekOnWorkouts")
    }

    private companion object {
        const val OFF = "off"
    }
}
