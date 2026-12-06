package io.github.personan1.trainingloop.ui.templates

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.Limits
import io.github.personan1.trainingloop.core.SetsSummary
import io.github.personan1.trainingloop.tips.Tip
import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.ui.LocalAppSettings
import io.github.personan1.trainingloop.ui.calendar.WeekPlanSection
import io.github.personan1.trainingloop.ui.common.ExerciseLookup
import io.github.personan1.trainingloop.ui.common.appViewModel
import io.github.personan1.trainingloop.ui.common.rememberWorkoutStarter
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.components.ConfirmDialog
import io.github.personan1.trainingloop.ui.components.MinRowHeight
import io.github.personan1.trainingloop.ui.components.SelectionBottomBar
import io.github.personan1.trainingloop.ui.components.TitledScreenScaffold
import io.github.personan1.trainingloop.ui.components.isLargeFontScale
import io.github.personan1.trainingloop.ui.components.pressTapGestures
import io.github.personan1.trainingloop.ui.components.rememberReorderState
import io.github.personan1.trainingloop.ui.components.reorderHandle
import io.github.personan1.trainingloop.ui.components.reorderableItem
import io.github.personan1.trainingloop.ui.navigation.AppNavigator
import io.github.personan1.trainingloop.ui.navigation.HideBottomBarWhile
import io.github.personan1.trainingloop.ui.tips.TipCards
import io.github.personan1.trainingloop.ui.tips.Tips
import io.github.personan1.trainingloop.ui.tips.rememberTips
import java.util.UUID

internal val CardShape = RoundedCornerShape(20.dp)

/**
 * The Workouts tab (iOS `TemplateListView`, SPEC D13, DESIGN V5): "Start Free Workout", template cards with ▶,
 * a long-press menu (Edit / Duplicate / Delete) instead of the iOS swipe, select mode with reorder and bulk delete.
 * With Settings → "Calendar on Workouts" on, the week strip (SPEC D26) sits on top; a day in it calls [onShowDay].
 */
@Composable
fun TemplateListScreen(navigator: AppNavigator, onShowDay: (CalendarDay) -> Unit) {
    val viewModel = appViewModel { c ->
        TemplateListViewModel(c.templates, c.exercises, awaitReady = { c.initialization.await() })
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val starter = rememberWorkoutStarter()
    val selection = state.selection
    var confirmingSelection by rememberSaveable { mutableStateOf(false) }
    val templates = state.templates
    val newTemplate = { if (viewModel.canAddTemplate()) navigator.newTemplate() }
    val tips = rememberTips()
    val showsWeek = LocalAppSettings.current.showWeekOnWorkouts
    HideBottomBarWhile(selection.active)
    BackHandler(enabled = selection.active, onBack = viewModel::finishSelecting)

    TitledScreenScaffold(
        title = stringResource(R.string.tab_workouts),
        largeTitle = true,
        actions = {
            if (selection.active) {
                TextButton(onClick = viewModel::finishSelecting) { Text(stringResource(R.string.action_done)) }
            } else {
                TextButton(onClick = viewModel::startSelecting, enabled = !templates.isNullOrEmpty()) {
                    Text(stringResource(R.string.action_select))
                }
                IconButton(onClick = newTemplate) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.templates_new))
                }
            }
        },
        bottomBar = {
            if (selection.active) {
                val ids = templates.orEmpty().map { it.id }
                SelectionBottomBar(
                    selectedCount = selection.selected.size,
                    allSelected = selection.allSelected(ids),
                    onToggleAll = viewModel::toggleAll,
                    onDelete = { confirmingSelection = true },
                )
            }
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (templates != null) {
                TemplateCards(
                    templates = templates,
                    state = state,
                    viewModel = viewModel,
                    onStartFree = starter::startFree,
                    onNew = newTemplate,
                    onOpen = navigator::openTemplate,
                    onEdit = navigator::editTemplate,
                    onStart = starter::startTemplate,
                    tips = tips,
                    week = if (showsWeek) ({ WeekPlanSection(onShowDay) }) else null,
                )
            }
        }
    }

    state.pendingDelete?.let { pending ->
        ConfirmDialog(
            title = stringResource(R.string.templates_delete_title),
            text = TemplateTexts.deleteMessage(uiResources(), pending.sessionCount),
            confirmText = stringResource(R.string.action_delete),
            onConfirm = viewModel::confirmDelete,
            onDismiss = viewModel::cancelDelete,
        )
    }
    if (confirmingSelection) {
        val count = selection.selected.size
        ConfirmDialog(
            title = pluralStringResource(R.plurals.templates_delete_selected_title, count, count),
            confirmText = stringResource(R.string.action_delete),
            onConfirm = {
                viewModel.deleteSelected()
                confirmingSelection = false
            },
            onDismiss = { confirmingSelection = false },
        )
    }
    if (state.limitReached) TemplateLimitDialog(onDismiss = viewModel::dismissLimit)
}

/** Shown when adding a template is refused at the limit (SPEC D8; iOS `templateLimitAlert`). */
@Composable
fun TemplateLimitDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.templates_limit_title)) },
        text = { Text(stringResource(R.string.templates_limit_message, Limits.maxTemplates)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) } },
    )
}

@Composable
private fun TemplateCards(
    templates: List<TemplateCardItem>,
    state: TemplateListUiState,
    viewModel: TemplateListViewModel,
    onStartFree: () -> Unit,
    onNew: () -> Unit,
    onOpen: (UUID) -> Unit,
    onEdit: (UUID) -> Unit,
    onStart: (UUID) -> Unit,
    tips: Tips,
    week: (@Composable () -> Unit)?,
) {
    val selecting = state.selection.active
    val listState = rememberLazyListState()
    val reorder = rememberReorderState(
        listState = listState,
        onMove = { from, to -> viewModel.move(from as UUID, to as UUID) },
        onDragFinished = viewModel::saveOrder,
        canDrop = { _, to -> to is UUID },
    )
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!selecting) {
            // The week strip (SPEC D26, iOS `WeekPlanSection`), behind Settings → "Calendar on Workouts".
            if (week != null) item(key = "week") { week() }
            item(key = "free") { StartFreeRow(onStartFree, Modifier.padding(bottom = 12.dp)) }
            // iOS: the intro, template actions and week tips in their own section under Free Workout (DESIGN V15).
            if (templates.isNotEmpty()) {
                val shown = tips.visibleAll(Tip.TemplatesIntro, Tip.TemplateActions, Tip.WeekToggle)
                if (shown.isNotEmpty()) item(key = "tips") { TipCards(shown, onClose = tips::dismiss) }
            }
        }
        itemsIndexed(templates, key = { _, item -> item.id }) { index, item ->
            TemplateCard(
                item = item,
                lookup = state.lookup,
                selecting = selecting,
                selected = item.id in state.selection.selected,
                modifier = reorderableItem(reorder, item.id),
                handleModifier = Modifier.reorderHandle(reorder, item.id),
                onOpen = { onOpen(item.id) },
                onToggle = { viewModel.toggleSelected(item.id) },
                onStart = { onStart(item.id) },
                // The long-press menu is what the template actions tip talks about.
                onEdit = {
                    tips.dismiss(Tip.TemplateActions)
                    onEdit(item.id)
                },
                onDuplicate = {
                    tips.dismiss(Tip.TemplateActions)
                    viewModel.duplicate(item.id)
                },
                onDelete = {
                    tips.dismiss(Tip.TemplateActions)
                    viewModel.requestDelete(item.id)
                },
                onMoveUp = if (index > 0) ({ viewModel.moveBy(item.id, -1) }) else null,
                onMoveDown = if (index < templates.lastIndex) ({ viewModel.moveBy(item.id, 1) }) else null,
            )
        }
        // In the list, not over it: Free Workout sits above.
        if (templates.isEmpty()) {
            item(key = "empty") { EmptyState(onNew) }
        }
    }
}

@Composable
private fun StartFreeRow(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = MinRowHeight + 12.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(
            stringResource(R.string.templates_start_free),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun EmptyState(onNew: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.AutoMirrored.Filled.ListAlt,
            contentDescription = null,
            modifier = Modifier.size(56.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.templates_empty_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(R.string.templates_empty_message),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onNew) { Text(stringResource(R.string.templates_new)) }
    }
}

/** Name and ▶; up to six exercises with "sets×reps", then "…N more"; duration estimate and last time (DESIGN V5). */
@Composable
private fun TemplateCard(
    item: TemplateCardItem,
    lookup: ExerciseLookup,
    selecting: Boolean,
    selected: Boolean,
    modifier: Modifier,
    handleModifier: Modifier,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onStart: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
) {
    var menuOpen by rememberSaveable(item.id) { mutableStateOf(false) }
    val edit = stringResource(R.string.action_edit)
    val duplicate = stringResource(R.string.action_duplicate)
    val delete = stringResource(R.string.action_delete)
    val moveUp = stringResource(R.string.templates_move_up)
    val moveDown = stringResource(R.string.templates_move_down)
    val interactionSource = remember { MutableInteractionSource() }
    val tapModifier = if (selecting) {
        Modifier.toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
    } else {
        // Not `clickable`: it would merge the ▶ button into the card for screen readers.
        Modifier.pressTapGestures(interactionSource, onTap = onOpen, onLongPress = { menuOpen = true })
    }
    Box(modifier = modifier.fillMaxWidth().clip(CardShape).background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(
            modifier = tapModifier
                .indication(interactionSource, ripple())
                .padding(start = 16.dp, end = if (selecting) 4.dp else 8.dp, top = 6.dp, bottom = 14.dp)
                .semantics(mergeDescendants = !selecting) {
                    if (!selecting) {
                        onClick { onOpen(); true }
                        onLongClick(label = edit) { menuOpen = true; true }
                    }
                    customActions = buildList {
                        if (selecting) {
                            onMoveUp?.let { add(CustomAccessibilityAction(moveUp) { it(); true }) }
                            onMoveDown?.let { add(CustomAccessibilityAction(moveDown) { it(); true }) }
                        } else {
                            add(CustomAccessibilityAction(edit) { onEdit(); true })
                            add(CustomAccessibilityAction(duplicate) { onDuplicate(); true })
                            add(CustomAccessibilityAction(delete) { onDelete(); true })
                        }
                    }
                },
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                if (selecting) Checkbox(checked = selected, onCheckedChange = null)
                Text(
                    item.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (selecting) {
                    Icon(
                        Icons.Default.DragHandle,
                        contentDescription = stringResource(R.string.templates_reorder_handle, item.name),
                        modifier = Modifier.size(48.dp).then(handleModifier).padding(12.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    // ▶ starts at once; a tap elsewhere opens the preview. Hidden while selecting.
                    TemplatePlayButton(item.name, onStart)
                }
            }
            CardExercises(item, lookup, Modifier.padding(end = 8.dp))
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(text = { Text(edit) }, onClick = { menuOpen = false; onEdit() })
            DropdownMenuItem(text = { Text(duplicate) }, onClick = { menuOpen = false; onDuplicate() })
            DropdownMenuItem(
                text = { Text(delete, color = MaterialTheme.colorScheme.error) },
                onClick = { menuOpen = false; onDelete() },
            )
        }
    }
}

@Composable
private fun CardExercises(item: TemplateCardItem, lookup: ExerciseLookup, modifier: Modifier = Modifier) {
    val resources = uiResources()
    val definition = item.definition
    val cardGroups = remember(definition) { CardGroups.of(definition) }
    val body = MaterialTheme.typography.bodyMedium.tabular()
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val stripe = MaterialTheme.colorScheme.primary
    val large = isLargeFontScale
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (group in cardGroups.groups) {
                Row(modifier = Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (group.isSuperset) {
                        Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(50)).background(stripe))
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (exercise in group.exercises) {
                            val sets = SetsSummary(exercise.sets).cardText(resources)
                            val name = lookup.name(exercise.exerciseID, resources)
                            if (large) {
                                Column {
                                    Text(name, style = body)
                                    Text(sets, style = body, color = secondary)
                                }
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        name,
                                        style = body,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(sets, style = body, color = secondary)
                                }
                            }
                        }
                    }
                }
            }
            if (cardGroups.hiddenCount > 0) {
                Text(stringResource(R.string.templates_more_count, cardGroups.hiddenCount), style = body, color = secondary)
            }
        }
        Text(
            TemplateTexts.footer(resources, definition, item.lastPerformedAt),
            style = MaterialTheme.typography.bodySmall.tabular(),
            color = secondary,
        )
    }
}
