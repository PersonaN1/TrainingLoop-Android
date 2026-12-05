package io.github.personan1.trainingloop.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.personan1.trainingloop.core.SoundSet
import io.github.personan1.trainingloop.core.WeightUnit
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class AppSettingsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dataStore by lazy {
        PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "settings.preferences_pb") }
    }
    private val settings by lazy { AppSettings(dataStore) }

    @AfterTest
    fun tearDown() = scope.cancel()

    @Test
    fun `defaults match iOS SPEC D20`() = runTest {
        val values = settings.values.first()

        assertEquals(WeightUnit.Kg, values.weightUnit)
        assertEquals(90, values.defaultRestSeconds)
        assertEquals(true, values.autoStartRest)
        assertEquals(SoundSet.Glass, values.soundSet)
        assertEquals(true, values.vibration)
        assertEquals(false, values.voicePrompts)
        assertEquals(true, values.ignoreSilentMode)
        assertEquals(true, values.showOnLockScreen)
        assertEquals(true, values.keepScreenOn)
        assertEquals(AppTheme.System, values.theme)
        assertEquals(true, values.showWeekOnWorkouts)
        assertEquals(AppSettingsValues(), values)
    }

    @Test
    fun `every setter is reflected in the flow`() = runTest {
        settings.setWeightUnit(WeightUnit.Lb)
        settings.setDefaultRestSeconds(150)
        settings.setAutoStartRest(false)
        settings.setSoundSet(SoundSet.Marimba)
        settings.setVibration(false)
        settings.setVoicePrompts(true)
        settings.setIgnoreSilentMode(false)
        settings.setShowOnLockScreen(false)
        settings.setKeepScreenOn(false)
        settings.setTheme(AppTheme.Dark)
        settings.setShowWeekOnWorkouts(false)

        assertEquals(
            AppSettingsValues(
                weightUnit = WeightUnit.Lb,
                defaultRestSeconds = 150,
                autoStartRest = false,
                soundSet = SoundSet.Marimba,
                vibration = false,
                voicePrompts = true,
                ignoreSilentMode = false,
                showOnLockScreen = false,
                keepScreenOn = false,
                theme = AppTheme.Dark,
                showWeekOnWorkouts = false,
            ),
            settings.values.first(),
        )
    }

    @Test
    fun `sound off is stored as off and read back as null`() = runTest {
        settings.setSoundSet(null)

        assertNull(settings.values.first().soundSet)
        assertEquals("off", dataStore.data.first()[stringPreferencesKey("soundSet")])
    }

    @Test
    fun `values use the iOS keys and raw values`() = runTest {
        dataStore.edit {
            it[stringPreferencesKey("weightUnit")] = "lb"
            it[intPreferencesKey("defaultRestSeconds")] = 45
            it[stringPreferencesKey("soundSet")] = "note"
            it[stringPreferencesKey("theme")] = "light"
        }

        val values = settings.values.first()
        assertEquals(WeightUnit.Lb, values.weightUnit)
        assertEquals(45, values.defaultRestSeconds)
        assertEquals(SoundSet.Note, values.soundSet)
        assertEquals(AppTheme.Light, values.theme)
    }

    @Test
    fun `unknown stored values fall back to the defaults`() = runTest {
        dataStore.edit {
            it[stringPreferencesKey("weightUnit")] = "stone"
            it[stringPreferencesKey("soundSet")] = "gong"
            it[stringPreferencesKey("theme")] = "sepia"
        }

        val values = settings.values.first()
        assertEquals(WeightUnit.Kg, values.weightUnit)
        // A set that no longer exists falls back to the default rather than to Off.
        assertEquals(SoundSet.Glass, values.soundSet)
        assertEquals(AppTheme.System, values.theme)
    }
}
