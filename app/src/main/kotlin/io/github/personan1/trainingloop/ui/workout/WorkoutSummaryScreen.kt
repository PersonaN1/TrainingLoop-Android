package io.github.personan1.trainingloop.ui.workout

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.text.KeyboardOptions
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.ui.LocalAppContainer
import io.github.personan1.trainingloop.ui.common.appViewModel
import io.github.personan1.trainingloop.ui.common.integerText
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.components.ConfirmDialog
import io.github.personan1.trainingloop.ui.components.MinRowHeight
import io.github.personan1.trainingloop.ui.components.SingleLineKeyboardOptions
import io.github.personan1.trainingloop.ui.components.groupedShape
import io.github.personan1.trainingloop.ui.components.singleLineKeyboardActions
import io.github.personan1.trainingloop.ui.templates.tabular
import io.github.personan1.trainingloop.ui.theme.TimerTextStyles
import io.github.personan1.trainingloop.tips.Tip
import io.github.personan1.trainingloop.ui.tips.TipCard
import io.github.personan1.trainingloop.ui.tips.rememberTips
import java.time.Duration

/**
 * After "Finish" (iOS `WorkoutSummaryView`, SPEC D6, D11, D16; DESIGN V8): totals, records, name and note,
 * "Update Template" or "Save as Template", then Save or Don't Save. Back returns to the workout.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutSummaryScreen() {
    val controller = LocalAppContainer.current.workout
    val state by controller.state.collectAsStateWithLifecycle()
    val workout = state.workout ?: return
    val endedAt = state.finishingAt ?: return
    val tips = rememberTips()
    val viewModel = appViewModel(key = "workout-summary:${workout.id}:$endedAt") { c ->
        WorkoutSummaryViewModel(c.workout, c.templates, c.workouts, c.exercises, onSaved = { tips.dismiss(Tip.History) })
    }
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val lookup by viewModel.lookup.collectAsStateWithLifecycle()
    val settings by LocalAppContainer.current.workoutSettings.collectAsStateWithLifecycle()
    val unit = settings.weightUnit
    val resources = uiResources()

    BackHandler(onBack = viewModel::backToWorkout)

    val done = workout.doneItems
    val doneExercises = done.flatMap { it.exercises }
    val setCount = doneExercises.sumOf { it.sets.size }
    val volume = WorkoutFormat.volume(done)
    val template = ui.template

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        TextButton(onClick = viewModel::backToWorkout) { Text(stringResource(R.string.workout_back_to_workout)) }
                    },
                    title = { Text(stringResource(R.string.workout_results)) },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            },
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    // The Scaffold's bottom inset is in [padding]: the keyboard's padding must not add it again.
                    .consumeWindowInsets(padding)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                // Header: ✓, name, duration, start.
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = WorkoutColors.Rest, modifier = Modifier.size(52.dp))
                    Text(
                        workout.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        WorkoutFormat.duration(resources, Duration.between(workout.startedAt, endedAt).seconds),
                        style = TimerTextStyles.metric.copy(fontWeight = FontWeight.SemiBold),
                    )
                    Text(
                        WorkoutFormat.startedAt(resources, workout.startedAt),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SummaryTile(stringResource(R.string.workout_volume), WorkoutFormat.totalVolume(resources, volume, unit), Modifier.weight(1f))
                    SummaryTile(stringResource(R.string.workout_sets), resources.integerText(setCount), Modifier.weight(1f))
                    SummaryTile(stringResource(R.string.workout_exercises), resources.integerText(doneExercises.size), Modifier.weight(1f))
                }

                val records = state.records.records
                if (records.isNotEmpty()) {
                    Section(stringResource(R.string.workout_new_records)) {
                        records.forEachIndexed { index, record ->
                            if (index > 0) SectionDivider()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics(mergeDescendants = true) {}
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    WorkoutFormat.recordTitle(resources, record, lookup),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    WorkoutFormat.recordValue(resources, record, unit),
                                    style = MaterialTheme.typography.bodyMedium.tabular(),
                                    fontWeight = FontWeight.SemiBold,
                                    color = recordTextColor(),
                                )
                            }
                        }
                    }
                }

                WorkoutFormat.groupsLine(resources, done, lookup)?.let { groups ->
                    Section(stringResource(R.string.workout_sets_by_group)) {
                        Text(groups, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))
                    }
                }

                Section(null) {
                    TextField(
                        value = ui.name,
                        onValueChange = viewModel::setName,
                        placeholder = { Text(stringResource(R.string.workout_name)) },
                        singleLine = true,
                        keyboardOptions = SingleLineKeyboardOptions.copy(capitalization = KeyboardCapitalization.Sentences),
                        keyboardActions = singleLineKeyboardActions(),
                        colors = plainFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SectionDivider()
                    TextField(
                        value = ui.note,
                        onValueChange = viewModel::setNote,
                        placeholder = { Text(stringResource(R.string.workout_note)) },
                        maxLines = 5,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        colors = plainFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // Save puts it in History, with 🏆 on the records (iOS `HistoryTip`).
                tips.visible(Tip.History)?.let { tip -> TipCard(tip, onClose = { tips.dismiss(tip) }) }

                if (template != null) {
                    if (viewModel.templateDiffers()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Section(null) {
                                ToggleRow(stringResource(R.string.workout_update_template), ui.updateTemplate, true, viewModel::setUpdateTemplate)
                            }
                            Footer(stringResource(R.string.workout_template_differs, template.name))
                        }
                    }
                } else if (viewModel.offersSaveAsTemplate()) {
                    Section(null) {
                        ToggleRow(stringResource(R.string.workout_save_as_template), ui.saveAsTemplate, ui.canSaveAsTemplate, viewModel::setSaveAsTemplate)
                    }
                }

                if (ui.showsHistoryWarning) {
                    val oldest = ui.oldestIfFull
                    val text = if (oldest != null) {
                        stringResource(R.string.workout_history_full, WorkoutFormat.longDate(resources, oldest.startedAt))
                    } else {
                        pluralStringResource(R.plurals.workout_places_left, ui.placesLeft, ui.placesLeft)
                    }
                    Section(null) {
                        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                            Text(text, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(
                        onClick = viewModel::save,
                        enabled = !ui.saving,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    ) {
                        Text(stringResource(R.string.workout_save), fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = viewModel::askDiscard, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.workout_dont_save), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    if (ui.confirmingDiscard) {
        ConfirmDialog(
            title = stringResource(R.string.workout_dont_save_title),
            text = stringResource(R.string.workout_dont_save_message),
            confirmText = stringResource(R.string.workout_dont_save),
            onConfirm = viewModel::discard,
            onDismiss = viewModel::cancelDiscard,
        )
    }
    if (ui.saveFailed) {
        AlertDialog(
            onDismissRequest = viewModel::dismissSaveFailed,
            title = { Text(stringResource(R.string.workout_save_failed_title)) },
            text = { Text(stringResource(R.string.workout_save_failed_message)) },
            confirmButton = {
                TextButton(onClick = viewModel::dismissSaveFailed) { Text(stringResource(R.string.action_ok)) }
            },
        )
    }
}

/** A total in a tile (iOS `StatTile`). */
@Composable
private fun SummaryTile(title: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(groupedShape(first = true, last = true))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Text(value, style = MaterialTheme.typography.titleMedium.tabular(), fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun Section(title: String?, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (title != null) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 16.dp).semantics { heading() },
            )
        }
        Column(
            Modifier
                .fillMaxWidth()
                .clip(groupedShape(first = true, last = true))
                .background(MaterialTheme.colorScheme.surfaceContainerLow),
            content = content,
        )
    }
}

@Composable
private fun SectionDivider() = HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)

@Composable
private fun Footer(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(horizontal = 16.dp),
)

@Composable
private fun ToggleRow(title: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = MinRowHeight)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun plainFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
    disabledContainerColor = Color.Transparent,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
)
