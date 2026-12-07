package io.github.personan1.trainingloop.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.SoundSet
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.data.AppSettingsValues
import io.github.personan1.trainingloop.data.AppTheme
import io.github.personan1.trainingloop.tips.TipsStore
import io.github.personan1.trainingloop.ui.common.appViewModel
import io.github.personan1.trainingloop.ui.common.integerText
import io.github.personan1.trainingloop.ui.common.minuteSecondText
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.components.TitledScreenScaffold
import io.github.personan1.trainingloop.ui.navigation.AppNavigator
import io.github.personan1.trainingloop.ui.navigation.TopLevelTab
import io.github.personan1.trainingloop.workout.SoundPreviewPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The Settings tab (iOS `SettingsView`, SPEC D20, DESIGN V12): Workout / Sound and Haptics / Display / Exercises /
 * About. Every change is saved at once. The two Exercises lists are screens of their own ([RestoreExercisesScreen]).
 */
@Composable
fun SettingsScreen(
    navigator: AppNavigator,
    onOpenHiddenExercises: () -> Unit,
    onOpenArchive: () -> Unit,
) {
    val context = LocalContext.current
    val viewModel = appViewModel { SettingsViewModel(it.settings, it.exercises, TipsStore.of(context)) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val preview = remember { SoundPreviewPlayer(scope) }
    DisposableEffect(preview) { onDispose(preview::release) }

    TitledScreenScaffold(title = stringResource(R.string.tab_settings), largeTitle = true) { padding ->
        val current = state ?: return@TitledScreenScaffold
        Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                WorkoutGroup(current.settings, viewModel)
                SoundGroup(current.settings, viewModel, onPreview = { set -> preview.play(set, current.settings.ignoreSilentMode) })
                DisplayGroup(current.settings, viewModel)
                ExercisesGroup(current, onOpenHiddenExercises, onOpenArchive)
                AboutGroup(onShowTipsAgain = {
                    viewModel.showTipsAgain()
                    // SPEC D25: the tips show again from the Workouts tab.
                    navigator.openTab(TopLevelTab.Workouts)
                })
            }
        }
    }
}

@Composable
private fun WorkoutGroup(settings: AppSettingsValues, viewModel: SettingsViewModel) {
    var picking by rememberSaveable { mutableStateOf<Picker?>(null) }
    SettingsGroup(title = stringResource(R.string.settings_group_workout)) {
        ValueRow(
            title = stringResource(R.string.settings_units),
            value = stringResource(settings.weightUnit.label),
            onClick = { picking = Picker.Units },
        )
        RowDivider()
        ValueRow(
            title = stringResource(R.string.settings_default_rest),
            value = minuteSecondText(settings.defaultRestSeconds),
            onClick = { picking = Picker.Rest },
        )
        RowDivider()
        SwitchRow(stringResource(R.string.settings_auto_start_rest), settings.autoStartRest, viewModel::setAutoStartRest)
    }
    when (picking) {
        Picker.Units -> ChoiceDialog(
            title = stringResource(R.string.settings_units),
            options = WeightUnit.entries,
            selected = settings.weightUnit,
            label = { stringResource(it.label) },
            onSelect = { unit ->
                viewModel.setWeightUnit(unit)
                picking = null
            },
            onDismiss = { picking = null },
        )
        Picker.Rest -> ChoiceDialog(
            title = stringResource(R.string.settings_default_rest),
            options = restChoices(settings.defaultRestSeconds),
            selected = settings.defaultRestSeconds,
            label = { minuteSecondText(it) },
            onSelect = { seconds ->
                viewModel.setDefaultRestSeconds(seconds)
                picking = null
            },
            onDismiss = { picking = null },
        )
        else -> Unit
    }
}

private enum class Picker { Units, Rest }

@Composable
private fun SoundGroup(settings: AppSettingsValues, viewModel: SettingsViewModel, onPreview: (SoundSet) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    SettingsGroup(
        title = stringResource(R.string.settings_group_sound),
        // SPEC D20: rest is real time and signals are silent during a call; D5: otherwise a notification ends it.
        footer = stringResource(R.string.settings_sound_footer),
    ) {
        ValueRow(
            title = stringResource(R.string.settings_sounds),
            value = stringResource(SoundChoice.of(settings.soundSet).label),
            onClick = { picking = true },
        )
        RowDivider()
        SwitchRow(stringResource(R.string.settings_vibration), settings.vibration, viewModel::setVibration)
        RowDivider()
        SwitchRow(stringResource(R.string.settings_voice_prompts), settings.voicePrompts, viewModel::setVoicePrompts)
        RowDivider()
        SwitchRow(stringResource(R.string.settings_ignore_silent_mode), settings.ignoreSilentMode, viewModel::setIgnoreSilentMode)
    }
    if (picking) {
        // Stays open after a pick so the sets can be compared: each pick plays a sample (TECH T7).
        ChoiceDialog(
            title = stringResource(R.string.settings_sounds),
            options = SoundChoice.entries,
            selected = SoundChoice.of(settings.soundSet),
            label = { stringResource(it.label) },
            onSelect = { choice ->
                viewModel.setSoundSet(choice.set)
                choice.set?.let(onPreview)
            },
            onDismiss = { picking = false },
        )
    }
}

@Composable
private fun DisplayGroup(settings: AppSettingsValues, viewModel: SettingsViewModel) {
    var picking by rememberSaveable { mutableStateOf(false) }
    SettingsGroup(
        title = stringResource(R.string.settings_group_display),
        footer = stringResource(R.string.settings_display_footer),
    ) {
        SwitchRow(stringResource(R.string.settings_show_on_lock_screen), settings.showOnLockScreen, viewModel::setShowOnLockScreen)
        RowDivider()
        SwitchRow(stringResource(R.string.settings_keep_screen_on), settings.keepScreenOn, viewModel::setKeepScreenOn)
        RowDivider()
        ValueRow(
            title = stringResource(R.string.settings_theme),
            value = stringResource(settings.theme.label),
            onClick = { picking = true },
        )
        if (hasLanguageRow) {
            RowDivider()
            LanguageRow()
        }
        RowDivider()
        SwitchRow(stringResource(R.string.settings_week_on_workouts), settings.showWeekOnWorkouts, viewModel::setShowWeekOnWorkouts)
    }
    if (picking) {
        ChoiceDialog(
            title = stringResource(R.string.settings_theme),
            options = AppTheme.entries,
            selected = settings.theme,
            label = { stringResource(it.label) },
            onSelect = { theme ->
                viewModel.setTheme(theme)
                picking = false
            },
            onDismiss = { picking = false },
        )
    }
}

@Composable
private fun ExercisesGroup(state: SettingsUiState, onOpenHidden: () -> Unit, onOpenArchive: () -> Unit) {
    val resources = uiResources()
    SettingsGroup(title = stringResource(R.string.settings_group_exercises)) {
        ValueRow(
            title = stringResource(R.string.settings_hidden_exercises),
            value = resources.integerText(state.hiddenCount),
            onClick = onOpenHidden,
        )
        RowDivider()
        ValueRow(
            title = stringResource(R.string.settings_archive),
            value = resources.integerText(state.archivedCount),
            onClick = onOpenArchive,
        )
    }
}

@Composable
private fun AboutGroup(onShowTipsAgain: () -> Unit) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val version = remember(context) { AppVersion.of(context) }
    var showingLicenses by rememberSaveable { mutableStateOf(false) }
    SettingsGroup(title = stringResource(R.string.settings_group_about)) {
        LinkRow(stringResource(R.string.settings_privacy)) { uriHandler.openUri(SupportLinks.PRIVACY) }
        RowDivider()
        LinkRow(stringResource(R.string.settings_support)) { uriHandler.openUri(SupportLinks.SUPPORT) }
        RowDivider()
        LinkRow(stringResource(R.string.settings_telegram)) { uriHandler.openUri(SupportLinks.TELEGRAM) }
        RowDivider()
        ValueRow(stringResource(R.string.settings_show_tips_again), value = null, onClick = onShowTipsAgain)
        RowDivider()
        ValueRow(stringResource(R.string.settings_licenses), value = null, onClick = { showingLicenses = true })
        RowDivider()
        InfoRow(
            title = stringResource(R.string.settings_version),
            value = stringResource(R.string.settings_version_value, version.name, version.code),
        )
    }
    if (showingLicenses) LicensesDialog(onDismiss = { showingLicenses = false })
}

/** The bundled Nunito font's SIL Open Font License, as in SetLoop-Android. */
@Composable
private fun LicensesDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val license by produceState("") {
        value = withContext(Dispatchers.IO) {
            context.assets.open(NUNITO_LICENSE_ASSET).bufferedReader().use { it.readText() }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_licenses_title)) },
        text = {
            Text(
                license,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp),
                modifier = Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()),
                overflow = TextOverflow.Clip,
            )
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_done)) } },
    )
}
