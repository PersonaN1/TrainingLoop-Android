package io.github.personan1.trainingloop.ui.workout

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.ActiveWorkout
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.tips.Tip
import io.github.personan1.trainingloop.ui.LocalAppContainer
import io.github.personan1.trainingloop.ui.common.ExerciseLookup
import io.github.personan1.trainingloop.ui.common.TemplateFormat
import io.github.personan1.trainingloop.ui.common.appViewModel
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.components.ConfirmDialog
import io.github.personan1.trainingloop.ui.components.MinRowHeight
import io.github.personan1.trainingloop.ui.components.groupedShape
import io.github.personan1.trainingloop.ui.components.hideKeyboardOnScroll
import io.github.personan1.trainingloop.ui.exercises.BothSidesBadge
import io.github.personan1.trainingloop.ui.exercises.ExercisePickerScreen
import io.github.personan1.trainingloop.ui.navigation.ExercisePickerMode
import io.github.personan1.trainingloop.ui.templates.supersetStripe
import io.github.personan1.trainingloop.ui.templates.tabular
import io.github.personan1.trainingloop.ui.tips.TipCard
import io.github.personan1.trainingloop.ui.tips.rememberTips
import io.github.personan1.trainingloop.workout.WorkoutController
import io.github.personan1.trainingloop.workout.WorkoutUiState
import java.util.UUID

/**
 * The workout in progress (iOS `WorkoutView`, SPEC D4–D7, D10, D23, D27; DESIGN V3): a card for each exercise,
 * supersets with a stripe, the rest or the set timer pinned at the bottom. Back collapses it to the bar above the
 * tabs; the picker, Change Order, the full-screen rest and the summary open over it.
 */
@Composable
fun WorkoutScreen() {
    val viewModel = appViewModel(key = "workout-screen") { c -> WorkoutViewModel(c.workout, c.exercises, c.workoutSettings) }
    val state by viewModel.workout.collectAsStateWithLifecycle()
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val lookup by viewModel.lookup.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val workout = state.workout
    val controller = LocalAppContainer.current.workout

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (workout != null) {
            WorkoutContent(workout, state, ui, lookup, settings.weightUnit, viewModel, controller)
        }
    }
    if (workout == null) return

    BackHandler(onBack = viewModel::collapseWorkout)

    val rest = state.rest
    if (ui.restExpanded && rest != null) {
        RestScreen(rest, WorkoutFormat.nextText(uiResources(), workout, lookup), controller, viewModel::collapseRest)
    }
    if (ui.reordering) WorkoutOrderScreen(viewModel, workout, ui.dragOrder, lookup)
    ui.picker?.let { target ->
        val mode = if (target is WorkoutPickerTarget.Replace) ExercisePickerMode.Replace else ExercisePickerMode.Add
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            ExercisePickerScreen(
                mode = mode,
                onPick = viewModel::pick,
                onCancel = viewModel::closePicker,
                viewModelKey = "workout-picker:$mode",
            )
        }
    }
    if (state.finishingAt != null) WorkoutSummaryScreen()

    if (ui.confirmingFinish) {
        ConfirmDialog(
            title = stringResource(R.string.workout_no_sets_title),
            text = stringResource(R.string.workout_nothing_to_save),
            confirmText = stringResource(R.string.workout_discard),
            onConfirm = viewModel::discard,
            onDismiss = viewModel::dismissFinishConfirmation,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkoutContent(
    workout: ActiveWorkout,
    state: WorkoutUiState,
    ui: WorkoutScreenUi,
    lookup: ExerciseLookup,
    unit: WeightUnit,
    viewModel: WorkoutViewModel,
    controller: WorkoutController,
) {
    val resources = uiResources()
    val listState = rememberLazyListState()
    val next = workout.nextPosition
    val exerciseIds = workout.items.flatMap { item -> item.exercises.map { it.exerciseID } }

    // Last time's sets and the records come from History, loaded for exercises added later too.
    LaunchedEffect(exerciseIds) { viewModel.loadHistory() }
    val tips = rememberTips()
    // The split tip goes under the first unfinished both-sides exercise (D23).
    val splitTipExercise = tips.visible(Tip.SplitSet)?.let { WorkoutFormat.splitTipExercise(workout, lookup) }
    val nextScroll = remember { NextSetScroll() }
    // The next set is centred whenever it changes and is not fully in view (iOS `scrollTo(next, anchor: .center)`).
    val nextSetId = next?.let { workout[it].id }
    LaunchedEffect(nextSetId) {
        val item = next?.item ?: return@LaunchedEffect
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == item }) listState.scrollToItem(item)
        withFrameNanos { }
        nextScroll.centreIfHidden(nextSetId, listState)
    }

    val focusManager = LocalFocusManager.current
    // Hidden only while a Comment is being typed (iOS `commentFocused`); a value field keeps the panel.
    val panelShown = ui.commentFocused == null && (state.setTimer != null || state.rest != null)
    Scaffold(
        // The keyboard shortens the whole screen, so the list ends at its top and the panel sits on it. A focused
        // field is then brought into view above the keyboard: an inset on the list alone (as content padding)
        // still counts as "in view" for the list.
        modifier = Modifier.imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            val now by rememberNow()
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = viewModel::collapseWorkout) {
                        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(R.string.workout_collapse))
                    }
                },
                title = {
                    Column {
                        Text(
                            workout.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            WorkoutFormat.elapsed(workout.startedAt, now),
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    // A weight or reps field keeps the keyboard up otherwise, over the summary's Save.
                    TextButton(onClick = { focusManager.clearFocus(); viewModel.finish() }) {
                        Text(stringResource(R.string.workout_finish), fontWeight = FontWeight.SemiBold)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            if (panelShown) {
                val timer = state.setTimer
                val rest = state.rest
                when {
                    timer != null -> {
                        val last = workout.position(timer.setID)?.let { workout[it].previous }
                        SetTimerPanel(timer, WorkoutFormat.setTitle(resources, workout, timer.setID, lookup), last, controller)
                    }
                    rest != null -> RestPanel(rest, WorkoutFormat.nextText(resources, workout, lookup), controller, viewModel::expandRest)
                }
            }
        },
    ) { padding ->
        if (workout.items.isEmpty()) {
            EmptyWorkout(Modifier.padding(padding), onAdd = { viewModel.openPicker(WorkoutPickerTarget.Add) })
            return@Scaffold
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .consumeWindowInsets(padding)
                // The panel's height ends the list instead of padding its content, so a focused field (and the
                // next set) is brought into view above the panel, not behind it. Without the panel the bottom is
                // the navigation bar, which the content scrolls under.
                .padding(bottom = if (panelShown) padding.calculateBottomPadding() else 0.dp)
                .onGloballyPositioned { nextScroll.list = it }
                .hideKeyboardOnScroll(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 4.dp,
                bottom = (if (panelShown) 0.dp else padding.calculateBottomPadding()) + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            itemsIndexed(workout.items, key = { _, item -> item.id }) { index, item ->
                WorkoutItemCard(
                    workout, index, item, state, ui, lookup, unit, viewModel, controller,
                    splitTipExercise = splitTipExercise,
                    onSplit = { tips.dismiss(Tip.SplitSet) },
                    nextScroll = nextScroll,
                )
            }
            item(key = "actions") {
                WorkoutActions(
                    canReorder = workout.items.sumOf { it.exercises.size } > 1,
                    onAdd = { viewModel.openPicker(WorkoutPickerTarget.Add) },
                    onReorder = viewModel::startReordering,
                )
            }
        }
    }
}

@Composable
private fun EmptyWorkout(modifier: Modifier, onAdd: () -> Unit) {
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(R.string.workout_empty_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            stringResource(R.string.workout_empty_text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp, bottom = 20.dp),
        )
        Button(onClick = onAdd) { Text(stringResource(R.string.workout_add_exercises)) }
    }
}

/** An exercise, or a superset: its exercises in one card with the stripe and "Superset · round 2 of 3". */
@Composable
private fun WorkoutItemCard(
    workout: ActiveWorkout,
    index: Int,
    item: ActiveWorkout.Item,
    state: WorkoutUiState,
    ui: WorkoutScreenUi,
    lookup: ExerciseLookup,
    unit: WeightUnit,
    viewModel: WorkoutViewModel,
    controller: WorkoutController,
    splitTipExercise: UUID?,
    onSplit: () -> Unit,
    nextScroll: NextSetScroll,
) {
    val exercises = item.exercises
    Column(Modifier.fillMaxWidth()) {
        if (item.isSuperset) {
            val (round, rounds) = WorkoutFormat.supersetRound(workout, index)
            Text(
                stringResource(R.string.workout_superset_round, round, rounds),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, bottom = 6.dp).semantics { heading() },
            )
        }
        Column(
            Modifier
                .clip(groupedShape(first = true, last = true))
                .background(MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            exercises.forEachIndexed { inner, exercise ->
                val stripe = if (item.isSuperset) {
                    Modifier.supersetStripe(MaterialTheme.colorScheme.primary, isFirst = inner == 0, isLast = inner == exercises.lastIndex)
                } else {
                    Modifier
                }
                Box(stripe) {
                    ExerciseBlock(
                        workout, index, inner, exercise, state, ui, lookup, unit, viewModel, controller,
                        showSplitTip = exercise.id == splitTipExercise,
                        onSplit = onSplit,
                        nextScroll = nextScroll,
                    )
                }
                if (inner != exercises.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

@Composable
private fun ExerciseBlock(
    workout: ActiveWorkout,
    itemIndex: Int,
    exerciseIndex: Int,
    exercise: ActiveWorkout.Exercise,
    state: WorkoutUiState,
    ui: WorkoutScreenUi,
    lookup: ExerciseLookup,
    unit: WeightUnit,
    viewModel: WorkoutViewModel,
    controller: WorkoutController,
    showSplitTip: Boolean,
    onSplit: () -> Unit,
    nextScroll: NextSetScroll,
) {
    val resources = uiResources()
    val stored = state.exercises[exercise.exerciseID] ?: lookup[exercise.exerciseID]
    val measure = state.measure(exercise.exerciseID)
    val weighted = stored?.weighted ?: true
    val bySide = stored?.bySide ?: false
    val name = lookup.name(exercise.exerciseID, resources)
    val finished = exercise.sets.isNotEmpty() && exercise.sets.all { it.isDone }
    val hasRecord = exercise.sets.any { it.id in state.records.setIDs }
    val collapsed = finished && exercise.id in ui.collapsed
    val next = workout.nextPosition
    // The stopped timer asking "How many reps?" still holds its set: ■ stays, no long-press tick (iOS `running`).
    val timerSet = state.setTimer?.setID

    Column(Modifier.fillMaxWidth()) {
        ExerciseHeader(
            name = name,
            bySide = bySide,
            collapsed = collapsed,
            finished = finished,
            hasRecord = hasRecord,
            setCount = exercise.sets.size,
            onExpand = { viewModel.expand(exercise.id) },
            onAddSet = { controller.addSet(exercise.id) },
            onReplace = { viewModel.openPicker(WorkoutPickerTarget.Replace(exercise.id)) },
            onReorder = viewModel::startReordering,
            canReorder = workout.items.sumOf { it.exercises.size } > 1,
            onCollapse = if (finished) ({ viewModel.collapse(exercise.id) }) else null,
            onRemove = { controller.removeExercise(exercise.id) },
        )
        if (collapsed) return@Column
        if (showSplitTip) {
            TipCard(Tip.SplitSet, onClose = onSplit, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        }
        SetColumnsHeader(measure, weighted, bySide, unit)
        exercise.sets.forEachIndexed { setIndex, row ->
            val isNext = next != null && next.item == itemIndex && next.exercise == exerciseIndex && next.set == setIndex
            SetRow(
                number = setIndex + 1,
                row = row,
                measure = measure,
                weighted = weighted,
                unit = unit,
                isNext = isNext,
                isRecord = row.id in state.records.setIDs,
                timerRunning = timerSet == row.id,
                controller = controller,
                modifier = if (isNext) Modifier.onGloballyPositioned { nextScroll.track(row.id, it) } else Modifier,
                onSplit = onSplit,
            )
        }
        TextButton(
            onClick = { controller.addSet(exercise.id) },
            modifier = Modifier.padding(start = 4.dp),
        ) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(stringResource(R.string.workout_add_set), modifier = Modifier.padding(start = 6.dp))
        }
        CommentField(exercise, controller, onFocus = { viewModel.setCommentFocused(exercise.id, it) })
    }
}

@Composable
private fun ExerciseHeader(
    name: String,
    bySide: Boolean,
    collapsed: Boolean,
    finished: Boolean,
    hasRecord: Boolean,
    setCount: Int,
    onExpand: () -> Unit,
    onAddSet: () -> Unit,
    onReplace: () -> Unit,
    onReorder: () -> Unit,
    canReorder: Boolean,
    onCollapse: (() -> Unit)?,
    onRemove: () -> Unit,
) {
    val resources = uiResources()
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MinRowHeight)
            .then(if (collapsed) Modifier.clickable(onClick = onExpand) else Modifier)
            .padding(start = 16.dp, top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.weight(1f).semantics(mergeDescendants = true) { heading() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (bySide) BothSidesBadge()
            if (collapsed) {
                if (finished) {
                    Icon(
                        Icons.Filled.CheckCircle,
                        contentDescription = stringResource(R.string.workout_done),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                if (hasRecord) {
                    Icon(
                        Icons.Filled.EmojiEvents,
                        contentDescription = stringResource(R.string.workout_record),
                        tint = WorkoutColors.Record,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    TemplateFormat.sets(resources, setCount),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Filled.MoreHoriz, contentDescription = stringResource(R.string.workout_more))
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.workout_add_set)) }, onClick = { menuOpen = false; onAddSet() })
                DropdownMenuItem(text = { Text(stringResource(R.string.workout_replace)) }, onClick = { menuOpen = false; onReplace() })
                if (canReorder) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.workout_change_order)) }, onClick = { menuOpen = false; onReorder() })
                }
                if (onCollapse != null && !collapsed) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.workout_collapse)) }, onClick = { menuOpen = false; onCollapse() })
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.workout_remove_exercise), color = MaterialTheme.colorScheme.error) },
                    onClick = { menuOpen = false; onRemove() },
                )
            }
        }
    }
}

/** "Comment" under the sets (D7): stored on every keystroke, up to six lines shown. */
@Composable
private fun CommentField(exercise: ActiveWorkout.Exercise, controller: WorkoutController, onFocus: (Boolean) -> Unit) {
    // Only this field changes the comment, so it keeps its own text (the state arrives a frame later).
    var text by rememberSaveable(exercise.id) { mutableStateOf(exercise.note) }
    TextField(
        value = text,
        onValueChange = {
            text = it
            controller.setNote(it, exercise.id)
        },
        placeholder = { Text(stringResource(R.string.workout_comment)) },
        maxLines = 6,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        textStyle = MaterialTheme.typography.bodyMedium,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp)
            .onFocusChanged { onFocus(it.isFocused) },
    )
}

/**
 * Where the highlighted next set is, to centre it when it is not fully in view between the top bar and the
 * bottom panel. Plain holder, not state: it changes on every layout and nothing redraws from it.
 */
internal class NextSetScroll {
    var list: LayoutCoordinates? = null
    private var rowId: UUID? = null
    private var row: LayoutCoordinates? = null

    fun track(id: UUID, coordinates: LayoutCoordinates) {
        rowId = id
        row = coordinates
    }

    suspend fun centreIfHidden(id: UUID?, listState: LazyListState) {
        val list = list?.takeIf { it.isAttached } ?: return
        val row = row?.takeIf { it.isAttached && rowId == id && id != null } ?: return
        val info = listState.layoutInfo
        val top = info.beforeContentPadding.toFloat()
        val bottom = (info.viewportSize.height - info.afterContentPadding).toFloat()
        val rowTop = list.localPositionOf(row, Offset.Zero).y
        val rowBottom = rowTop + row.size.height
        val delta = WorkoutFormat.centringScroll(rowTop, rowBottom, top, bottom) ?: return
        listState.animateScrollBy(delta)
    }
}

/** "Add Exercises" and "Change Order" under the exercises. */
@Composable
private fun WorkoutActions(canReorder: Boolean, onAdd: () -> Unit, onReorder: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(groupedShape(first = true, last = true))
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        ActionRow(stringResource(R.string.workout_add_exercises), onAdd)
        if (canReorder) {
            HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            ActionRow(stringResource(R.string.workout_change_order), onReorder)
        }
    }
}

@Composable
private fun ActionRow(text: String, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = MinRowHeight)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    )
}
