package io.github.personan1.trainingloop.ui.history

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.OutlinedButton
import io.github.personan1.trainingloop.ui.components.rememberReorderState
import io.github.personan1.trainingloop.ui.templates.MergeErrorDialog
import io.github.personan1.trainingloop.ui.templates.SelectModeButtons
import io.github.personan1.trainingloop.ui.templates.selectModeSection
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.core.TemplateExercise
import io.github.personan1.trainingloop.core.TemplateItem
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.ui.common.ExerciseLookup
import io.github.personan1.trainingloop.ui.common.appViewModel
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.components.ConfirmDialog
import io.github.personan1.trainingloop.ui.components.GroupedRow
import io.github.personan1.trainingloop.ui.components.MinRowHeight
import io.github.personan1.trainingloop.ui.components.groupedShape
import io.github.personan1.trainingloop.ui.components.hideKeyboardOnScroll
import io.github.personan1.trainingloop.ui.components.isKeyboardOpen
import io.github.personan1.trainingloop.ui.exercises.BothSidesBadge
import io.github.personan1.trainingloop.ui.navigation.AppNavigator
import io.github.personan1.trainingloop.ui.navigation.ExercisePickerMode
import io.github.personan1.trainingloop.ui.navigation.ExercisePickerResultEffect
import io.github.personan1.trainingloop.ui.templates.DurationSheet
import io.github.personan1.trainingloop.ui.templates.DurationStyle
import io.github.personan1.trainingloop.ui.templates.PickerTarget
import io.github.personan1.trainingloop.ui.templates.SetLine
import io.github.personan1.trainingloop.ui.templates.SetSheet
import io.github.personan1.trainingloop.ui.templates.stripeIf
import io.github.personan1.trainingloop.ui.templates.tabular
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

/**
 * The workout editor for a record (iOS `TemplateEditorView(record:)`, SPEC D16, DESIGN V6): Cancel / "Workout" /
 * Done, the name, Started / Duration / Note, a section per exercise or superset with done sets and a comment,
 * "Add Exercises" pinned at the bottom with the totals under it. A null [workoutId] adds a past workout.
 */
@Composable
fun RecordEditorScreen(workoutId: UUID?, navigator: AppNavigator) {
    val appContext = LocalContext.current.applicationContext
    val viewModel = appViewModel(key = "record-editor-${workoutId ?: "new"}") { c ->
        RecordEditorViewModel(
            recordId = workoutId,
            workouts = c.workouts,
            exercises = c.exercises,
            settings = c.settings.values,
            freeName = appContext.getString(R.string.workout_free_name),
        )
    }
    ExercisePickerResultEffect { result -> viewModel.applyPick(result.requestKey, result.ids) }
    LaunchedEffect(viewModel) { viewModel.closeEvents.collect { navigator.back() } }
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (!state.loaded) {
        Box(Modifier.fillMaxSize())
        return
    }
    RecordEditorContent(
        state = state,
        viewModel = viewModel,
        onPick = { target ->
            navigator.pickExercises(if (target.isReplace) ExercisePickerMode.Replace else ExercisePickerMode.Add, target.requestKey)
        },
        onClose = navigator::back,
    )
}

/** Which part of "Started" the picker edits: the day first, then the time. */
private enum class StartPicking { Date, Time }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecordEditorContent(
    state: RecordEditorUiState,
    viewModel: RecordEditorViewModel,
    onPick: (PickerTarget) -> Unit,
    onClose: () -> Unit,
) {
    val lookup by viewModel.lookup.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val unit = settings.weightUnit
    var confirmingDiscard by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf<StartPicking?>(null) }
    var pickedDate by rememberSaveable { mutableStateOf<LocalDate?>(null) }

    val cancel = { if (state.hasChanges) confirmingDiscard = true else onClose() }
    // Back leaves select mode first, as in the template editor.
    BackHandler(onBack = { if (state.selecting) viewModel.stopSelecting() else cancel() })
    val listState = rememberLazyListState()
    val reorder = rememberReorderState(
        listState = listState,
        onMove = { from, to -> viewModel.dragRow(from as UUID, to as UUID) },
        onDragFinished = viewModel::finishDrag,
        canDrop = { _, to -> to is UUID },
    )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.templates_editor_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        bottomBar = {
            if (!isKeyboardOpen) {
                RecordBottomPanel(
                    state = state,
                    unit = unit,
                    onAdd = { onPick(PickerTarget.Add) },
                    onSelect = viewModel::startSelecting,
                    onCancelSelect = viewModel::stopSelecting,
                    onMerge = viewModel::merge,
                )
            }
        },
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                // The window resizes for the keyboard (adjustResize): the list ends above it, the Scaffold's bottom
                // inset counted once.
                .consumeWindowInsets(padding)
                .imePadding()
                .hideKeyboardOnScroll(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
        ) {
            item(key = "name") {
                PlainField(
                    value = state.name,
                    onChange = viewModel::setName,
                    label = stringResource(R.string.templates_name),
                    placeholder = state.originalName.ifEmpty { stringResource(R.string.workout_free_name) },
                    singleLine = true,
                    first = true,
                    last = true,
                )
            }
            item(key = "record") {
                RecordSection(
                    state = state,
                    onStarted = { picking = StartPicking.Date },
                    onDuration = viewModel::openDuration,
                    onNote = viewModel::setNote,
                )
            }
            if (state.selecting) {
                selectModeSection(state.flatRows, state.selection, lookup, reorder, viewModel::toggleSelected, viewModel::moveRowBy)
            } else for (item in state.draft.items) {
                when (item) {
                    is TemplateItem.Exercise -> {
                        item(key = "space-${item.exercise.id}") { Box(Modifier.padding(top = 20.dp)) }
                        exerciseSection(listOf(item.exercise), inSuperset = false, state, viewModel, lookup, unit, onPick)
                    }
                    is TemplateItem.Superset -> {
                        item(key = "superset-${item.superset.id}") {
                            SupersetHeader(
                                onAdd = { onPick(PickerTarget.AddToSuperset(item.superset.id)) },
                                onSplit = { viewModel.splitSuperset(item.superset.id) },
                            )
                        }
                        exerciseSection(item.superset.exercises, inSuperset = true, state, viewModel, lookup, unit, onPick)
                    }
                }
            }
            if (state.draft.items.isEmpty()) {
                item(key = "empty") {
                    Text(
                        stringResource(R.string.history_editor_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(top = 20.dp)
                            .fillMaxWidth()
                            .clip(groupedShape(first = true, last = true))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(16.dp),
                    )
                }
            }
        }
    }

    state.setEditing?.let { editing ->
        val item = state.draft.exercises.firstOrNull { it.id == editing.exerciseItemId }
        if (item == null || editing.index !in item.sets.indices) {
            LaunchedEffect(editing) { viewModel.closeSet() }
        } else {
            val exercise = lookup[item.exerciseID]
            val set = item.sets[editing.index]
            SetSheet(
                number = editing.index + 1,
                set = set,
                measure = viewModel.measure(item),
                weighted = exercise?.weighted ?: true,
                // A record's empty weight is no weight (D4).
                lastWeightKnown = false,
                unit = unit,
                canDelete = item.sets.size > 1,
                onSave = viewModel::saveSet,
                onDismiss = viewModel::closeSet,
                isDone = true,
                // A record can keep what each side did (D23).
                bothSides = set.bothSides || exercise?.bySide == true,
            )
        }
    }
    if (state.editingDuration) {
        DurationSheet(
            title = stringResource(R.string.history_duration),
            seconds = state.durationSeconds,
            range = RecordEditorViewModel.DURATION_RANGE,
            onSave = viewModel::saveDuration,
            onDismiss = viewModel::closeDuration,
            style = DurationStyle.HoursMinutes,
        )
    }
    val zone = ZoneId.systemDefault()
    when (picking) {
        StartPicking.Date -> StartDatePicker(
            initial = state.startedAt.atZone(zone).toLocalDate(),
            today = LocalDate.now(zone),
            onPick = { date ->
                pickedDate = date
                picking = StartPicking.Time
            },
            onDismiss = { picking = null },
        )
        StartPicking.Time -> StartTimePicker(
            initial = state.startedAt.atZone(zone).toLocalTime(),
            onPick = { time ->
                val date = pickedDate ?: state.startedAt.atZone(zone).toLocalDate()
                viewModel.setStartedAt(date.atTime(time).atZone(zone).toInstant())
                picking = null
            },
            onDismiss = { picking = null },
        )
        null -> Unit
    }
    state.mergeError?.let { MergeErrorDialog(it, onDismiss = viewModel::dismissMergeError) }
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

/** Started, Duration and Note (iOS `recordSection`, D16, D19). */
@Composable
private fun RecordSection(state: RecordEditorUiState, onStarted: () -> Unit, onDuration: () -> Unit, onNote: (String) -> Unit) {
    val resources = uiResources()
    Column(Modifier.padding(top = 20.dp)) {
        GroupedRow(first = true, last = false) {
            LabeledValue(
                stringResource(R.string.history_started),
                HistoryFormat.started(resources, state.startedAt),
                modifier = Modifier.clickable(role = Role.Button, onClick = onStarted),
                valueColor = MaterialTheme.colorScheme.primary,
            )
        }
        GroupedRow(first = false, last = false) {
            LabeledValue(
                stringResource(R.string.history_duration),
                HistoryFormat.duration(resources, state.durationSeconds),
                modifier = Modifier.clickable(role = Role.Button, onClick = onDuration),
            )
        }
        PlainField(
            value = state.note,
            onChange = onNote,
            label = stringResource(R.string.history_note),
            placeholder = null,
            singleLine = false,
            first = false,
            last = true,
        )
    }
}

/** A text field on a grouped row: the name, the note, an exercise's comment. */
@Composable
private fun PlainField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    placeholder: String?,
    singleLine: Boolean,
    first: Boolean,
    last: Boolean,
    small: Boolean = false,
) {
    Surface(shape = groupedShape(first = first, last = last), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        TextField(
            value = value,
            onValueChange = onChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(label) },
            placeholder = placeholder?.let { { Text(it) } },
            singleLine = singleLine,
            maxLines = if (singleLine) 1 else 6,
            textStyle = if (small) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        )
    }
}

/** One row of an exercise or superset section. */
private sealed interface RecordRow {
    val key: Any

    data class Header(val item: TemplateExercise) : RecordRow {
        override val key get() = "header-${item.id}"
    }

    data class Set(val item: TemplateExercise, val index: Int) : RecordRow {
        override val key get() = "set-${item.id}-$index"
    }

    data class AddSet(val item: TemplateExercise) : RecordRow {
        override val key get() = "add-${item.id}"
    }

    data class Comment(val item: TemplateExercise) : RecordRow {
        override val key get() = "comment-${item.id}"
    }
}

private fun LazyListScope.exerciseSection(
    exercises: List<TemplateExercise>,
    inSuperset: Boolean,
    state: RecordEditorUiState,
    viewModel: RecordEditorViewModel,
    lookup: ExerciseLookup,
    unit: WeightUnit,
    onPick: (PickerTarget) -> Unit,
) {
    val rows = exercises.flatMap { item ->
        listOf<RecordRow>(RecordRow.Header(item)) + item.sets.indices.map { RecordRow.Set(item, it) } +
            RecordRow.AddSet(item) + RecordRow.Comment(item)
    }
    itemsIndexed(rows, key = { _, row -> row.key }) { index, row ->
        GroupedRow(first = index == 0, last = index == rows.lastIndex, modifier = Modifier.animateItem()) {
            Box(Modifier.stripeIf(inSuperset)) {
                when (row) {
                    is RecordRow.Header -> ExerciseHeader(
                        item = row.item,
                        lookup = lookup,
                        inSuperset = inSuperset,
                        onReplace = { onPick(PickerTarget.Replace(row.item.id)) },
                        onDuplicate = { viewModel.duplicateExercise(row.item.id) },
                        onTakeOut = { viewModel.takeOutOfSuperset(row.item.id) },
                        onDelete = { viewModel.removeExercise(row.item.id) },
                    )
                    is RecordRow.Set -> row.item.sets.getOrNull(row.index)?.let { set ->
                        SetRow(
                            canDelete = row.item.sets.size > 1,
                            onOpen = { viewModel.openSet(row.item.id, row.index) },
                            onDelete = { viewModel.deleteSet(row.item.id, row.index) },
                        ) {
                            SetLine(
                                number = row.index + 1,
                                set = set,
                                weighted = lookup[row.item.exerciseID]?.weighted ?: (set.weightKg != null),
                                lastWeightKnown = false,
                                unit = unit,
                            )
                        }
                    }
                    is RecordRow.AddSet -> AddRow(stringResource(R.string.templates_add_set)) { viewModel.addSet(row.item.id) }
                    is RecordRow.Comment -> PlainField(
                        value = state.notes[row.item.id] ?: "",
                        onChange = { viewModel.setComment(row.item.id, it) },
                        label = stringResource(R.string.history_comment),
                        placeholder = null,
                        singleLine = false,
                        first = false,
                        last = false,
                        small = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun SupersetHeader(onAdd: () -> Unit, onSplit: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.templates_superset),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        Box {
            IconButton(onClick = { open = true }) {
                Icon(Icons.Default.MoreHoriz, contentDescription = stringResource(R.string.templates_superset_options))
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.templates_add_exercises)) },
                    leadingIcon = { Icon(Icons.Default.Add, contentDescription = null) },
                    onClick = { open = false; onAdd() },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.templates_split_superset)) },
                    onClick = { open = false; onSplit() },
                )
            }
        }
    }
}

@Composable
private fun ExerciseHeader(
    item: TemplateExercise,
    lookup: ExerciseLookup,
    inSuperset: Boolean,
    onReplace: () -> Unit,
    onDuplicate: () -> Unit,
    onTakeOut: () -> Unit,
    onDelete: () -> Unit,
) {
    var open by rememberSaveable(item.id) { mutableStateOf(false) }
    val resources = uiResources()
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = MinRowHeight).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.weight(1f).semantics(mergeDescendants = true) { heading() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                lookup.name(item.exerciseID, resources),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (lookup[item.exerciseID]?.bySide == true) BothSidesBadge()
        }
        Box {
            IconButton(onClick = { open = true }) {
                Icon(Icons.Default.MoreHoriz, contentDescription = stringResource(R.string.templates_exercise_options))
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.templates_replace)) }, onClick = { open = false; onReplace() })
                DropdownMenuItem(text = { Text(stringResource(R.string.action_duplicate)) }, onClick = { open = false; onDuplicate() })
                if (inSuperset) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.templates_remove_from_superset)) },
                        onClick = { open = false; onTakeOut() },
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) },
                    onClick = { open = false; onDelete() },
                )
            }
        }
    }
}

/** A set: tap opens the set sheet; long press (the iOS swipe) offers Delete while more than one set is left. */
@Composable
private fun SetRow(canDelete: Boolean, onOpen: () -> Unit, onDelete: () -> Unit, content: @Composable () -> Unit) {
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    val delete = stringResource(R.string.action_delete)
    Box {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    role = Role.Button,
                    onClick = onOpen,
                    onLongClick = if (canDelete) ({ menuOpen = true }) else null,
                    onLongClickLabel = if (canDelete) delete else null,
                )
                .semantics(mergeDescendants = true) {
                    if (canDelete) customActions = listOf(CustomAccessibilityAction(delete) { onDelete(); true })
                }
                .heightIn(min = MinRowHeight)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) { content() }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text(delete, color = MaterialTheme.colorScheme.error) },
                onClick = { menuOpen = false; onDelete() },
            )
        }
    }
}

@Composable
private fun AddRow(text: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MinRowHeight + 4.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Default.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
    }
}

/**
 * "Add Exercises" and "Select" pinned at the bottom, or Cancel and "Merge into Superset" in select mode;
 * "3 exercises · 12 sets · 4,200 kg" under them (iOS `recordSummary`).
 */
@Composable
private fun RecordBottomPanel(
    state: RecordEditorUiState,
    unit: WeightUnit,
    onAdd: () -> Unit,
    onSelect: () -> Unit,
    onCancelSelect: () -> Unit,
    onMerge: () -> Unit,
) {
    val resources = uiResources()
    val draft = state.draft
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 3.dp) {
        Column(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (state.selecting) {
                SelectModeButtons(canMerge = state.selection.isNotEmpty(), onCancel = onCancelSelect, onMerge = onMerge)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = onAdd,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                        Text(
                            stringResource(R.string.templates_add_exercises),
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    OutlinedButton(
                        onClick = onSelect,
                        enabled = draft.items.isNotEmpty(),
                        modifier = Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text(stringResource(R.string.action_select))
                    }
                }
            }
            if (draft.items.isNotEmpty()) {
                Text(
                    HistoryFormat.recordSummary(resources, draft, unit),
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StartDatePicker(initial: LocalDate, today: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = object : SelectableDates {
            // Not in the future (the iOS picker's `...Date.now`).
            override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate() <= today

            override fun isSelectableYear(year: Int): Boolean = year <= today.year
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) } ?: onDismiss()
            }) { Text(stringResource(R.string.action_done)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    ) { DatePicker(state = state) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StartTimePicker(initial: LocalTime, onPick: (LocalTime) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val state = rememberTimePickerState(
        initialHour = initial.hour,
        initialMinute = initial.minute,
        is24Hour = android.text.format.DateFormat.is24HourFormat(context),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.history_started)) },
        text = { TimePicker(state = state) },
        confirmButton = {
            TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)) }) { Text(stringResource(R.string.action_done)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
