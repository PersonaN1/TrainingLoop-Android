package io.github.personan1.trainingloop.ui.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.personan1.trainingloop.core.BuiltinExercises
import io.github.personan1.trainingloop.core.SoundSet
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.data.AppSettings
import io.github.personan1.trainingloop.data.AppSettingsValues
import io.github.personan1.trainingloop.data.AppTheme
import io.github.personan1.trainingloop.data.ExerciseEntity
import io.github.personan1.trainingloop.data.RepositoryHarness
import io.github.personan1.trainingloop.data.TEST_SDK
import io.github.personan1.trainingloop.data.customExercise
import io.github.personan1.trainingloop.data.day
import io.github.personan1.trainingloop.tips.Tip
import io.github.personan1.trainingloop.tips.TipsStore
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Settings tab (iOS SettingsView; SPEC D20, D25, D26). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class SettingsViewModelTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var h: RepositoryHarness
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val settings by lazy {
        AppSettings(PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "settings.preferences_pb") })
    }
    private val tips by lazy {
        TipsStore(PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "tips.preferences_pb") })
    }

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        h = RepositoryHarness()
    }

    @AfterTest
    fun tearDown() {
        h.close()
        scope.cancel()
        Dispatchers.resetMain()
    }

    private fun withViewModel(block: suspend (SettingsViewModel) -> Unit) = runBlocking {
        val viewModel = SettingsViewModel(settings, h.exercises, tips)
        val collector = launch(Dispatchers.Default) { viewModel.state.collect {} }
        try {
            withTimeout(TIMEOUT_MS) { block(viewModel) }
        } finally {
            collector.cancel()
        }
    }

    private suspend fun SettingsViewModel.awaitState(predicate: (SettingsUiState) -> Boolean) =
        state.filterNotNull().first(predicate)

    @Test
    fun showsTheDefaultsOfSpecD20() = withViewModel { viewModel ->
        val state = viewModel.awaitState { true }
        assertEquals(AppSettingsValues(), state.settings)
        assertEquals(0, state.hiddenCount)
        assertEquals(0, state.archivedCount)
    }

    @Test
    fun everyChangeIsSavedAtOnce() = withViewModel { viewModel ->
        viewModel.awaitState { true }
        viewModel.setWeightUnit(WeightUnit.Lb).join()
        viewModel.setDefaultRestSeconds(150).join()
        viewModel.setAutoStartRest(false).join()
        viewModel.setSoundSet(null).join()
        viewModel.setVibration(false).join()
        viewModel.setVoicePrompts(true).join()
        viewModel.setIgnoreSilentMode(false).join()
        viewModel.setShowOnLockScreen(false).join()
        viewModel.setKeepScreenOn(false).join()
        viewModel.setTheme(AppTheme.Dark).join()
        viewModel.setShowWeekOnWorkouts(false).join()

        val expected = AppSettingsValues(
            weightUnit = WeightUnit.Lb,
            defaultRestSeconds = 150,
            autoStartRest = false,
            soundSet = null,
            vibration = false,
            voicePrompts = true,
            ignoreSilentMode = false,
            showOnLockScreen = false,
            keepScreenOn = false,
            theme = AppTheme.Dark,
            showWeekOnWorkouts = false,
        )
        assertEquals(expected, viewModel.awaitState { it.settings == expected }.settings)
        assertEquals(expected, settings.values.first(), "stored, not only shown")

        viewModel.setSoundSet(SoundSet.Marimba).join()
        assertEquals(SoundSet.Marimba, settings.values.first().soundSet)
    }

    @Test
    fun countsHiddenBuiltinsAndArchivedCustoms() = withViewModel { viewModel ->
        val builtin = ExerciseEntity.builtin(BuiltinExercises.all.first(), day(1))
        h.db.exerciseDao().insert(builtin.copy(isHidden = true))
        h.db.exerciseDao().insert(customExercise("Old Squat").copy(isArchived = true))
        h.db.exerciseDao().insert(customExercise("Hidden custom is not counted").copy(isHidden = true))
        h.db.exerciseDao().insert(customExercise("Visible"))

        val state = viewModel.awaitState { it.hiddenCount == 1 && it.archivedCount == 1 }
        assertEquals(1, state.hiddenCount)

        h.exercises.setHidden(builtin.id, hidden = false)
        viewModel.awaitState { it.hiddenCount == 0 }
    }

    @Test
    fun theWeekToggleInvalidatesItsTip() = withViewModel { viewModel ->
        tips.dismiss(Tip.TemplatesIntro)
        assertTrue(tips.state.first().isEligible(Tip.WeekToggle))

        viewModel.setShowWeekOnWorkouts(false).join()

        assertFalse(settings.values.first().showWeekOnWorkouts)
        assertFalse(tips.state.first().isEligible(Tip.WeekToggle), "WeekToggleTip: done once the setting is flipped")
        assertTrue(tips.state.first().isEligible(Tip.ExerciseStats), "other tips stay")
    }

    @Test
    fun showTipsAgainBringsEveryTipBack() = withViewModel { viewModel ->
        tips.dismiss(Tip.ExerciseStats)
        tips.dismiss(Tip.ShareHistory)
        assertTrue(tips.state.first().isEligible(Tip.MergeExercises))

        viewModel.showTipsAgain().join()

        val state = tips.state.first()
        assertTrue(state.isEligible(Tip.ExerciseStats))
        assertTrue(state.isEligible(Tip.ShareHistory))
        assertFalse(state.isEligible(Tip.MergeExercises), "the chain starts over (iOS statsTipDone = false)")
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
