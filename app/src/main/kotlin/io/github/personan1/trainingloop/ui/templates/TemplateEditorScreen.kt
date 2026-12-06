package io.github.personan1.trainingloop.ui.templates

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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.MergeError
import io.github.personan1.trainingloop.core.SetsSummary
import io.github.personan1.trainingloop.core.TemplateExercise
import io.github.personan1.trainingloop.core.TemplateItem
import io.github.personan1.trainingloop.core.TemplateSuperset
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.ui.common.ExerciseLookup
import io.github.personan1.trainingloop.ui.common.TemplateFormat
import io.github.personan1.trainingloop.ui.common.appViewModel
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.components.ConfirmDialog
import io.github.personan1.trainingloop.ui.components.GroupedRow
import io.github.personan1.trainingloop.ui.components.MinRowHeight
import io.github.personan1.trainingloop.ui.components.ReorderState
import io.github.personan1.trainingloop.ui.components.SingleLineKeyboardOptions
import io.github.personan1.trainingloop.ui.components.groupedShape
import io.github.personan1.trainingloop.ui.components.hideKeyboardOnScroll
import io.github.personan1.trainingloop.ui.components.isKeyboardOpen
import io.github.personan1.trainingloop.ui.components.rememberReorderState
import io.github.personan1.trainingloop.ui.components.reorderHandle
import io.github.personan1.trainingloop.ui.components.reorderableItem
import io.github.personan1.trainingloop.ui.components.singleLineKeyboardActions
import io.github.personan1.trainingloop.ui.exercises.BothSidesBadge
import io.github.personan1.trainingloop.ui.navigation.AppNavigator
import io.github.personan1.trainingloop.ui.navigation.ExercisePickerMode
import io.github.personan1.trainingloop.ui.navigation.ExercisePickerResultEffect
import java.util.UUID

/**
 * The template editor (iOS `TemplateEditorView(template:)`, DESIGN V6): Cancel / "Workout" / Done, the name, a
 * section per exercise or superset, select mode to reorder and merge, "Add Exercises" pinned at the bottom.
 * A null [templateId] creates a template. The iOS sheet is a full-screen route here.
 */
@Composable
fun TemplateEditorScreen(templateId: UUID?, navigator: AppNavigator) {
    val appContext = LocalContext.current.applicationContext
    val viewModel = appViewModel(key = templateId?.toString() ?: NEW_TEMPLATE_KEY) { c ->
        TemplateEditorViewModel(
            templateId = templateId,
            templates = c.templates,
            exercises = c.exercises,
            history = c.history,
            settings = c.settings.values,
            defaultName = appContext.getString(R.string.templates_new_workout),
        )
    }
    ExercisePickerResultEffect { result -> viewModel.applyPick(result.requestKey, result.ids) }
    LaunchedEffect(viewModel) { viewModel.closeEvents.collect { navigator.back() } }
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (!state.loaded) {
        Box(Modifier.fillMaxSize())
        return
    }
    EditorContent(
        state = state,
        viewModel = viewModel,
        onPick = { target ->
            navigator.pickExercises(
                if (target.isReplace) ExercisePickerMode.Replace else ExercisePickerMode.Add,
                target.requestKey,
            )
        },
        onClose = navigator::back,
    )
}

private const val NEW_TEMPLATE_KEY = "new-template"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorContent(
    state: TemplateEditorUiState,
    viewModel: TemplateEditorViewModel,
    onPick: (PickerTarget) -> Unit,
    onClose: () -> Unit,
) {
    val lookup by viewModel.lookup.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val weightHistory by viewModel.weightHistory.collectAsStateWithLifecycle()
    val unit = settings.weightUnit
    var confirmingDiscard by rememberSaveable { mutableStateOf(false) }

    // Like Cancel: leaves select mode first, then asks before dropping changes (the iOS swipe-down lock).
    val cancel = {
        when {
            state.selecting -> viewModel.stopSelecting()
            state.hasChanges -> confirmingDiscard = true
            else -> onClose()
        }
    }
    BackHandler(onBack = cancel)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.templates_editor_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = { if (state.hasChanges) confirmingDiscard = true else onClose() }) {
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
            // Over the keyboard the panel would cover half the screen and the field typed in.
            if (!isKeyboardOpen) {
                BottomPanel(
                    state = state,
                    onAdd = { onPick(PickerTarget.Add) },
                    onSelect = viewModel::startSelecting,
                    onCancelSelect = viewModel::stopSelecting,
                    onMerge = viewModel::merge,
                )
            }
        },
    ) { padding ->
        EditorList(
            state = state,
            viewModel = viewModel,
            lookup = lookup,
            unit = unit,
            weightHistory = weightHistory,
            padding = padding,
            onPick = onPick,
        )
    }

    state.setEditing?.let { editing ->
        val item = state.draft.exercises.firstOrNull { it.id == editing.exerciseItemId }
        if (item == null || editing.index !in item.sets.indices) {
            LaunchedEffect(editing) { viewModel.closeSet() }
        } else {
            val exercise = lookup[item.exerciseID]
            SetSheet(
                number = editing.index + 1,
                set = item.sets[editing.index],
                measure = viewModel.measure(item),
                weighted = exercise?.weighted ?: true,
                lastWeightKnown = item.exerciseID in weightHistory,
                unit = unit,
                canDelete = item.sets.size > 1,
                onSave = viewModel::saveSet,
                onDismiss = viewModel::closeSet,
            )
        }
    }
    state.restEditing?.let { kind ->
        DurationSheet(
            title = stringResource(kind.titleRes),
            seconds = viewModel.restSeconds(kind),
            range = TemplateDraft.restRange,
            onSave = viewModel::saveRest,
            onDismiss = viewModel::closeRest,
        )
    }
    state.mergeError?.let { MergeErrorDialog(it, onDismiss = viewModel::dismissMergeError) }
    if (state.limitReached) TemplateLimitDialog(onDismiss = viewModel::dismissLimit)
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

private val RestKind.titleRes: Int
    get() = when (this) {
        is RestKind.Exercise -> R.string.templates_rest
        is RestKind.Within -> R.string.templates_rest_within
        is RestKind.After -> R.string.templates_rest_after
    }

@Composable
internal fun MergeErrorDialog(error: MergeError, onDismiss: () -> Unit) {
    val message = when (error) {
        MergeError.NotContiguous -> R.string.templates_merge_error_not_contiguous
        MergeError.AlreadySuperset -> R.string.templates_merge_error_already
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.templates_merge_error_title)) },
        text = { Text(stringResource(message)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) } },
    )
}

// ---- List ----

/** One row of a section in the editor. */
private sealed interface EditorRow {
    val key: Any
    val stripe: Boolean

    data class Header(val item: TemplateExercise, val inSuperset: Boolean) : EditorRow {
        override val key get() = "header-${item.id}"
        override val stripe get() = inSuperset
    }

    data class Set(val item: TemplateExercise, val index: Int, override val stripe: Boolean) : EditorRow {
        override val key get() = "set-${item.id}-$index"
    }

    data class AddSet(val item: TemplateExercise, override val stripe: Boolean) : EditorRow {
        override val key get() = "add-${item.id}"
    }

    data class Rest(val kind: RestKind, val seconds: Int, override val stripe: Boolean) : EditorRow {
        override val key get() = "rest-$kind"
    }
}

private fun exerciseRows(item: TemplateExercise, inSuperset: Boolean): List<EditorRow> = buildList {
    add(EditorRow.Header(item, inSuperset))
    item.sets.indices.forEach { add(EditorRow.Set(item, it, inSuperset)) }
    add(EditorRow.AddSet(item, inSuperset))
    if (!inSuperset) add(EditorRow.Rest(RestKind.Exercise(item.id), item.restSeconds, stripe = false))
}

private fun supersetRows(superset: TemplateSuperset): List<EditorRow> = buildList {
    superset.exercises.forEach { addAll(exerciseRows(it, inSuperset = true)) }
    add(EditorRow.Rest(RestKind.Within(superset.id), superset.restWithinSeconds, stripe = true))
    add(EditorRow.Rest(RestKind.After(superset.id), superset.restAfterSeconds, stripe = true))
}

@Composable
private fun EditorList(
    state: TemplateEditorUiState,
    viewModel: TemplateEditorViewModel,
    lookup: ExerciseLookup,
    unit: WeightUnit,
    weightHistory: Set<UUID>,
    padding: PaddingValues,
    onPick: (PickerTarget) -> Unit,
) {
    val listState = rememberLazyListState()
    val reorder = rememberReorderState(
        listState = listState,
        onMove = { from, to -> viewModel.dragRow(from as UUID, to as UUID) },
        onDragFinished = viewModel::finishDrag,
        canDrop = { _, to -> to is UUID },
    )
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
        item(key = "name") { NameField(state.name, viewModel::setName) }
        if (state.selecting) {
            reorderSection(state, lookup, viewModel, reorder)
        } else {
            for (item in state.draft.items) {
                when (item) {
                    is TemplateItem.Exercise -> {
                        item(key = "space-${item.exercise.id}") { Box(Modifier.padding(top = 20.dp)) }
                        editorRows(exerciseRows(item.exercise, inSuperset = false), viewModel, lookup, unit, weightHistory, onPick)
                    }
                    is TemplateItem.Superset -> {
                        item(key = "superset-${item.superset.id}") {
                            SupersetHeader(
                                onAdd = { onPick(PickerTarget.AddToSuperset(item.superset.id)) },
                                onSplit = { viewModel.splitSuperset(item.superset.id) },
                            )
                        }
                        editorRows(supersetRows(item.superset), viewModel, lookup, unit, weightHistory, onPick)
                    }
                }
            }
        }
        if (state.draft.items.isEmpty()) {
            item(key = "empty") {
                Text(
                    stringResource(R.string.templates_editor_empty),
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

private fun LazyListScope.editorRows(
    rows: List<EditorRow>,
    viewModel: TemplateEditorViewModel,
    lookup: ExerciseLookup,
    unit: WeightUnit,
    weightHistory: Set<UUID>,
    onPick: (PickerTarget) -> Unit,
) {
    itemsIndexed(rows, key = { _, row -> row.key }) { index, row ->
        GroupedRow(first = index == 0, last = index == rows.lastIndex, modifier = Modifier.animateItem()) {
            Box(Modifier.stripeIf(row.stripe)) {
                when (row) {
                    is EditorRow.Header -> ExerciseHeaderRow(
                        item = row.item,
                        lookup = lookup,
                        inSuperset = row.inSuperset,
                        onReplace = { onPick(PickerTarget.Replace(row.item.id)) },
                        onDuplicate = { viewModel.duplicateExercise(row.item.id) },
                        onTakeOut = { viewModel.takeOutOfSuperset(row.item.id) },
                        onDelete = { viewModel.removeExercise(row.item.id) },
                    )
                    is EditorRow.Set -> {
                        val set = row.item.sets.getOrNull(row.index)
                        if (set != null) {
                            SetRow(
                                canDelete = row.item.sets.size > 1,
                                onOpen = { viewModel.openSet(row.item.id, row.index) },
                                onDelete = { viewModel.deleteSet(row.item.id, row.index) },
                            ) {
                                SetLine(
                                    number = row.index + 1,
                                    set = set,
                                    weighted = lookup[row.item.exerciseID]?.weighted ?: (set.weightKg != null),
                                    lastWeightKnown = row.item.exerciseID in weightHistory,
                                    unit = unit,
                                )
                            }
                        }
                    }
                    is EditorRow.AddSet -> AddRow(stringResource(R.string.templates_add_set)) { viewModel.addSet(row.item.id) }
                    is EditorRow.Rest -> ValueRow(
                        title = stringResource(row.kind.titleRes),
                        value = TemplateFormat.duration(row.seconds),
                        stripe = false,
                        modifier = Modifier.clickable(role = Role.Button) { viewModel.openRest(row.kind) },
                    )
                }
            }
        }
    }
}

@Composable
private fun NameField(name: String, onNameChange: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(name) }
    val description = stringResource(R.string.templates_name)
    Surface(shape = groupedShape(first = true, last = true), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        TextField(
            value = text,
            onValueChange = {
                text = it
                onNameChange(it)
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(description) },
            // An empty name falls back to "New Workout" on save, as the placeholder shows.
            placeholder = { Text(stringResource(R.string.templates_new_workout)) },
            singleLine = true,
            keyboardOptions = SingleLineKeyboardOptions,
            keyboardActions = singleLineKeyboardActions(),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        )
    }
    // The view model caps the name (SPEC D15); keep the field in step.
    if (text != name && text.length > name.length && name.isNotEmpty() && text.startsWith(name)) text = name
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
            modifier = Modifier.weight(1f),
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
private fun ExerciseHeaderRow(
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
            modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {},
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

/** Select mode: one row per exercise, with a stripe on superset ones, to reorder and to merge (DESIGN V6). */
private fun LazyListScope.reorderSection(
    state: TemplateEditorUiState,
    lookup: ExerciseLookup,
    viewModel: TemplateEditorViewModel,
    reorder: ReorderState,
) = selectModeSection(state.flatRows, state.selection, lookup, reorder, viewModel::toggleSelected, viewModel::moveRowBy)

/**
 * Select mode's rows (DESIGN V6): one per exercise with a checkbox and a drag handle, then the footer. Shared by
 * the template editor and the record editor (iOS `TemplateEditorView` in both modes).
 */
internal fun LazyListScope.selectModeSection(
    rows: List<FlatExerciseRow>,
    selection: Set<UUID>,
    lookup: ExerciseLookup,
    reorder: ReorderState,
    onToggle: (UUID) -> Unit,
    onMoveBy: (UUID, Int) -> Unit,
) {
    item(key = "reorder-space") { Box(Modifier.padding(top = 20.dp)) }
    itemsIndexed(rows, key = { _, row -> row.exercise.id }) { index, row ->
        val exercise = row.exercise
        GroupedRow(first = index == 0, last = index == rows.lastIndex, modifier = reorderableItem(reorder, exercise.id)) {
            ReorderRow(
                row = row,
                name = lookup.name(exercise.exerciseID, uiResources()),
                selected = exercise.id in selection,
                onToggle = { onToggle(exercise.id) },
                reorder = reorder,
                onMoveUp = if (index > 0) ({ onMoveBy(exercise.id, -1) }) else null,
                onMoveDown = if (index < rows.lastIndex) ({ onMoveBy(exercise.id, 1) }) else null,
            )
        }
    }
    item(key = "reorder-footer") {
        Text(
            stringResource(R.string.templates_select_footer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
        )
    }
}

@Composable
private fun ReorderRow(
    row: FlatExerciseRow,
    name: String,
    selected: Boolean,
    onToggle: () -> Unit,
    reorder: ReorderState,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
) {
    val resources = uiResources()
    val moveUp = stringResource(R.string.templates_move_up)
    val moveDown = stringResource(R.string.templates_move_down)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .stripeIf(row.supersetId != null, row.isFirst, row.isLast)
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
            .semantics(mergeDescendants = true) {
                customActions = buildList {
                    onMoveUp?.let { add(CustomAccessibilityAction(moveUp) { it(); true }) }
                    onMoveDown?.let { add(CustomAccessibilityAction(moveDown) { it(); true }) }
                }
            }
            .heightIn(min = MinRowHeight)
            .padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Checkbox(checked = selected, onCheckedChange = null)
        Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(
            SetsSummary(row.exercise.sets).cardText(resources),
            style = MaterialTheme.typography.bodyLarge.tabular(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Icon(
            Icons.Default.DragHandle,
            contentDescription = stringResource(R.string.templates_reorder_handle, name),
            modifier = Modifier.size(48.dp).reorderHandle(reorder, row.exercise.id).padding(12.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Pinned at the bottom: "Add Exercises" and "Select", or Cancel and "Merge into Superset"; the summary under them. */
@Composable
private fun BottomPanel(
    state: TemplateEditorUiState,
    onAdd: () -> Unit,
    onSelect: () -> Unit,
    onCancelSelect: () -> Unit,
    onMerge: () -> Unit,
) {
    val resources = uiResources()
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
                        enabled = state.draft.items.isNotEmpty(),
                        modifier = Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text(stringResource(R.string.action_select))
                    }
                }
            }
            if (state.draft.items.isNotEmpty()) {
                Text(
                    TemplateFormat.summary(resources, state.draft),
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Select mode's bottom row: Cancel and "Merge into Superset" (template and record editors). */
@Composable
internal fun SelectModeButtons(canMerge: Boolean, onCancel: () -> Unit, onMerge: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = MinRowHeight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
        TextButton(onClick = onMerge, enabled = canMerge) {
            Text(stringResource(R.string.templates_merge), fontWeight = FontWeight.SemiBold)
        }
    }
}
