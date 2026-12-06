package io.github.personan1.trainingloop.ui.exercises

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.ExerciseName
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.MuscleGroup
import io.github.personan1.trainingloop.ui.common.ExerciseLimitDialog
import io.github.personan1.trainingloop.ui.common.appViewModel
import io.github.personan1.trainingloop.ui.common.title
import io.github.personan1.trainingloop.ui.components.ConfirmDialog
import io.github.personan1.trainingloop.ui.components.hideKeyboardOnScroll
import io.github.personan1.trainingloop.ui.components.singleLineKeyboardActions
import io.github.personan1.trainingloop.ui.navigation.ExerciseEditorTarget
import io.github.personan1.trainingloop.tips.Tip
import io.github.personan1.trainingloop.ui.tips.TipPopup
import io.github.personan1.trainingloop.ui.tips.rememberTips
import java.util.UUID

/**
 * iOS `ExerciseEditorView` for a custom exercise (DESIGN V10). Navigation-free: [onSaved] gets the saved
 * exercise's id after it is stored (the picker picks it), [onClose] is Cancel / Discard.
 */
@Composable
fun ExerciseEditorScreen(target: ExerciseEditorTarget, onSaved: (UUID) -> Unit, onClose: () -> Unit) {
    ExerciseEditorContent(target, viewModelKey = "exercise-editor:$target", onSaved = onSaved, onClose = onClose)
}

/**
 * The editor with its view model under [viewModelKey]: the picker hosts one per "Create Exercise", so an editor
 * that already saved isn't shown again.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExerciseEditorContent(
    target: ExerciseEditorTarget,
    viewModelKey: String,
    onSaved: (UUID) -> Unit,
    onClose: () -> Unit,
) {
    val viewModel = appViewModel(key = viewModelKey) { c ->
        val workout = c.workout
        ExerciseEditorViewModel(target, c.exercises, inWorkout = workout::uses, refit = workout::refit)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val currentOnSaved by rememberUpdatedState(onSaved)
    LaunchedEffect(viewModel) { viewModel.saved.collect { currentOnSaved(it) } }
    var confirmingDiscard by rememberSaveable { mutableStateOf(false) }
    val cancel = { if (state.hasChanges) confirmingDiscard = true else onClose() }
    BackHandler(onBack = cancel)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(if (state.isNew) R.string.exercises_editor_new_title else R.string.exercises_editor_edit_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = cancel) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_cancel))
                    }
                },
                actions = {
                    TextButton(onClick = viewModel::save, enabled = state.canSave) {
                        Text(stringResource(R.string.action_done), fontWeight = FontWeight.SemiBold)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (!state.loaded) {
            Box(Modifier.fillMaxSize().padding(padding))
        } else {
            EditorForm(state, viewModel, padding)
        }
    }

    if (confirmingDiscard) {
        ConfirmDialog(
            title = stringResource(R.string.common_discard_title),
            confirmText = stringResource(R.string.action_discard_changes),
            onConfirm = {
                confirmingDiscard = false
                onClose()
            },
            onDismiss = { confirmingDiscard = false },
        )
    }
    if (state.limitReached) ExerciseLimitDialog(onDismiss = viewModel::dismissLimit)
}

@Composable
private fun EditorForm(state: ExerciseEditorUiState, viewModel: ExerciseEditorViewModel, padding: PaddingValues) {
    val fields = state.fields
    FormColumn(padding) {
        FormSection(
            title = null,
            footer = if (state.nameProblem == ExerciseName.Problem.Duplicate) {
                { FooterText(stringResource(R.string.exercises_editor_name_taken), MaterialTheme.colorScheme.error) }
            } else {
                null
            },
        ) {
            FormTextField(
                value = fields.name,
                onValueChange = viewModel::setName,
                placeholder = stringResource(R.string.exercises_editor_name),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = singleLineKeyboardActions(),
            )
        }

        FormSection(
            title = stringResource(R.string.exercises_editor_record_header),
            footer = {
                FooterText(
                    stringResource(
                        when {
                            state.measureLock == MeasureLock.History -> R.string.exercises_editor_locked_history
                            state.measureLock == MeasureLock.Workout -> R.string.exercises_editor_locked_workout
                            fields.measure == Measure.RepsAndTime -> R.string.exercises_editor_reps_in_time_hint
                            else -> R.string.exercises_editor_weight_hint
                        },
                    ),
                )
            },
        ) {
            if (state.measureLock != null) {
                FormValueRow(stringResource(R.string.exercises_editor_type), fields.measure.title())
            } else {
                // iOS ExerciseTypesTip: a popover on the type picker, closed for good by tapping outside it.
                val tips = rememberTips()
                TipPopup(tip = tips.visible(Tip.ExerciseTypes), onDismiss = { tips.dismiss(Tip.ExerciseTypes) }) {
                    FormPickerRow(
                        title = stringResource(R.string.exercises_editor_type),
                        value = fields.measure,
                        options = Measure.entries,
                        label = { it.title() },
                        onSelect = viewModel::setMeasure,
                    )
                }
            }
            FormDivider()
            FormSwitchRow(stringResource(R.string.exercises_editor_with_weight), fields.weighted, viewModel::setWeighted)
        }

        BothSidesSection(fields.bySide, viewModel::setBySide)

        FormSection(title = stringResource(R.string.exercises_editor_description)) {
            FormPickerRow(
                title = stringResource(R.string.exercises_editor_primary_group),
                value = fields.primaryGroup,
                options = MuscleGroup.entries,
                label = { it.title() },
                onSelect = viewModel::setPrimaryGroup,
            )
            FormDivider()
            FormPickerRow(
                title = stringResource(R.string.exercises_editor_equipment),
                value = fields.equipment,
                options = Equipment.entries,
                label = { it.title() },
                onSelect = viewModel::setEquipment,
            )
            FormDivider()
            NoteField(fields.note, viewModel::setNote)
        }

        FormSection(title = stringResource(R.string.exercises_editor_muscles)) {
            MuscleChips(
                selection = fields.muscles,
                primary = fields.primaryGroup,
                onToggle = viewModel::toggleMuscle,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

/**
 * The scrolling form inside the Scaffold's [padding]: drag closes the keyboard, the keyboard doesn't cover the
 * focused field. The Scaffold's bottom inset is consumed, so the keyboard's padding doesn't add it a second time.
 */
@Composable
private fun FormColumn(padding: PaddingValues, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .padding(padding)
            .consumeWindowInsets(padding)
            .fillMaxSize()
            .imePadding()
            .hideKeyboardOnScroll()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) { content() }
}

@Composable
private fun NoteField(note: String, onNoteChange: (String) -> Unit) {
    FormTextField(
        value = note,
        onValueChange = onNoteChange,
        placeholder = stringResource(R.string.exercises_editor_note_placeholder),
        singleLine = false,
        minLines = 3,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    )
}

/** "Left and Right" (SPEC D23): each side does the set, volume counts both; a set can be split. */
@Composable
private fun BothSidesSection(isOn: Boolean, onChange: (Boolean) -> Unit) {
    FormSection(
        title = null,
        footer = { FooterText(stringResource(R.string.exercises_editor_both_sides_hint)) },
    ) {
        FormSwitchRow(stringResource(R.string.exercises_editor_both_sides), isOn, onChange)
    }
}

/** iOS `BuiltinExerciseEditorView`: the type (fixed, D8), target muscles, sides and note of a built-in exercise. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BuiltinExerciseEditorScreen(exerciseId: UUID, onClose: () -> Unit) {
    val viewModel = appViewModel(key = "builtin-editor:$exerciseId") { c ->
        val workout = c.workout
        BuiltinExerciseEditorViewModel(exerciseId, c.exercises, refit = workout::refit)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val currentOnClose by rememberUpdatedState(onClose)
    LaunchedEffect(viewModel) { viewModel.closed.collect { currentOnClose() } }
    var confirmingDiscard by rememberSaveable { mutableStateOf(false) }
    val cancel = { if (state.hasChanges) confirmingDiscard = true else onClose() }
    BackHandler(onBack = cancel)
    val exercise = state.exercise

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(exercise?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = cancel) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_cancel))
                    }
                },
                actions = {
                    TextButton(onClick = viewModel::save, enabled = exercise != null && !state.saving) {
                        Text(stringResource(R.string.action_done), fontWeight = FontWeight.SemiBold)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (exercise == null) {
            Box(Modifier.fillMaxSize().padding(padding))
        } else {
            FormColumn(padding) {
                FormSection(
                    title = null,
                    footer = { FooterText(stringResource(R.string.exercises_editor_builtin_type_hint)) },
                ) {
                    FormValueRow(stringResource(R.string.exercises_editor_type), exercise.measure.title())
                }
                FormSection(title = stringResource(R.string.exercises_editor_muscles)) {
                    MuscleChips(
                        selection = state.muscles,
                        primary = exercise.primaryGroup,
                        onToggle = viewModel::toggleMuscle,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                BothSidesSection(state.bySide, viewModel::setBySide)
                FormSection(title = stringResource(R.string.exercises_editor_note)) {
                    NoteField(state.note, viewModel::setNote)
                }
            }
        }
    }

    if (confirmingDiscard) {
        ConfirmDialog(
            title = stringResource(R.string.common_discard_title),
            confirmText = stringResource(R.string.action_discard_changes),
            onConfirm = {
                confirmingDiscard = false
                onClose()
            },
            onDismiss = { confirmingDiscard = false },
        )
    }
}
