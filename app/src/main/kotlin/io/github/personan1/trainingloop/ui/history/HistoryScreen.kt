package io.github.personan1.trainingloop.ui.history

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.tips.Tip
import io.github.personan1.trainingloop.ui.common.ExerciseLookup
import io.github.personan1.trainingloop.ui.common.appViewModel
import io.github.personan1.trainingloop.ui.common.integerText
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.components.ConfirmDialog
import io.github.personan1.trainingloop.ui.components.GroupedRow
import io.github.personan1.trainingloop.ui.components.MinRowHeight
import io.github.personan1.trainingloop.ui.components.TitledScreenScaffold
import io.github.personan1.trainingloop.ui.navigation.AppNavigator
import io.github.personan1.trainingloop.ui.navigation.HideBottomBarWhile
import io.github.personan1.trainingloop.ui.templates.shareText
import io.github.personan1.trainingloop.ui.templates.tabular
import io.github.personan1.trainingloop.ui.tips.TipCard
import io.github.personan1.trainingloop.ui.tips.rememberTips
import java.util.UUID
import kotlinx.coroutines.launch

/**
 * The History tab (iOS `HistoryView`, SPEC D11, D12, D16, DESIGN V9): Records or Summary under the large title.
 * Records: workouts by day, newest first, a page at a time; ↑ exports a period, "+" adds a past workout, Select
 * picks workouts to share or delete. A row's swipe or long press deletes it after a confirmation. [onAddRecord] opens
 * the record editor for a new past workout.
 */
@Composable
fun HistoryScreen(navigator: AppNavigator, onAddRecord: () -> Unit) {
    val vm = appViewModel { c ->
        HistoryViewModel(HistoryStore(c.database), c.history, c.workouts, c.exercises, c.settings.values)
    }
    val mode by vm.mode.collectAsStateWithLifecycle()
    val list by vm.list.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val lookup by vm.lookup.collectAsStateWithLifecycle()
    val unit by vm.unit.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = uiResources()
    val scope = rememberCoroutineScope()
    var exporting by rememberSaveable { mutableStateOf(false) }
    var confirmingSelected by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }

    val records = mode == HistoryMode.Records
    val tips = rememberTips()
    // iOS ShareHistoryTip: both ways of sharing count as done.
    LaunchedEffect(exporting, selection.active) {
        if (exporting || selection.active) tips.dismiss(Tip.ShareHistory)
    }
    HideBottomBarWhile(selection.active)
    BackHandler(enabled = selection.active, onBack = vm::finishSelecting)

    TitledScreenScaffold(
        title = stringResource(R.string.tab_history),
        largeTitle = true,
        actions = {
            if (selection.active) {
                val allIds by vm.allIds.collectAsStateWithLifecycle()
                val all = selection.allSelected(allIds)
                TextButton(onClick = vm::toggleAll) {
                    Text(stringResource(if (all) R.string.action_deselect_all else R.string.action_select_all))
                }
                TextButton(onClick = vm::finishSelecting) { Text(stringResource(R.string.action_done)) }
            } else {
                if (records) {
                    // Workouts over a period as text (D12).
                    IconButton(onClick = { exporting = true }, enabled = list.rows.isNotEmpty()) {
                        Icon(Icons.Default.Share, contentDescription = stringResource(R.string.history_export))
                    }
                    // A workout done without the app (D16); never past the History limit.
                    IconButton(onClick = onAddRecord, enabled = list.canAdd) {
                        Icon(Icons.Default.Add, contentDescription = stringResource(R.string.history_add))
                    }
                }
                TextButton(onClick = vm::startSelecting, enabled = records && list.rows.isNotEmpty()) {
                    Text(stringResource(R.string.action_select))
                }
            }
        },
        bottomBar = {
            if (selection.active) {
                SelectionBar(
                    count = selection.selected.size,
                    onShare = {
                        val ids = selection.selected
                        scope.launch {
                            vm.shareText(ids, HistoryTextExport(resources))?.let { shareText(context, it) }
                        }
                    },
                    onDelete = { confirmingSelected = true },
                )
            }
        },
    ) { padding ->
        val modePicker: @Composable () -> Unit = {
            Segmented(
                options = listOf(
                    HistoryMode.Records to stringResource(R.string.history_records),
                    HistoryMode.Summary to stringResource(R.string.history_summary),
                ),
                selected = mode,
                onSelect = vm::setMode,
                label = stringResource(R.string.history_view),
                enabled = !selection.active,
            )
        }
        when (mode) {
            HistoryMode.Summary -> HistorySummaryContent(vm, unit, padding, header = modePicker)
            HistoryMode.Records -> RecordsList(
                list = list,
                lookup = lookup,
                unit = unit,
                selecting = selection.active,
                selected = selection.selected,
                padding = padding,
                header = modePicker,
                tip = if (selection.active) null else tips.visible(Tip.ShareHistory),
                onCloseTip = { tips.dismiss(Tip.ShareHistory) },
                onOpen = { id -> if (selection.active) vm.toggle(id) else navigator.openWorkoutRecord(id) },
                onDelete = { deleting = it.toString() },
                onLoadMore = vm::loadMore,
            )
        }
    }

    if (exporting) HistoryExportSheet(vm, lookup, unit, onDismiss = { exporting = false })
    if (confirmingSelected) {
        val count = selection.selected.size
        ConfirmDialog(
            title = resources.getQuantityString(R.plurals.history_delete_selected, count, count),
            confirmText = stringResource(R.string.action_delete),
            onConfirm = {
                confirmingSelected = false
                vm.deleteSelected()
            },
            onDismiss = { confirmingSelected = false },
        )
    }
    deleting?.let { id ->
        ConfirmDialog(
            title = stringResource(R.string.history_delete_title),
            text = stringResource(R.string.history_delete_message),
            confirmText = stringResource(R.string.action_delete),
            onConfirm = {
                deleting = null
                vm.delete(listOf(UUID.fromString(id)))
            },
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun RecordsList(
    list: HistoryListState,
    lookup: ExerciseLookup,
    unit: WeightUnit,
    selecting: Boolean,
    selected: Set<UUID>,
    padding: PaddingValues,
    header: @Composable () -> Unit,
    tip: Tip?,
    onCloseTip: () -> Unit,
    onOpen: (UUID) -> Unit,
    onDelete: (UUID) -> Unit,
    onLoadMore: () -> Unit,
) {
    val resources = uiResources()
    val days = remember(list) { list.days }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
        ) {
            item(key = "mode") { header() }
            if (tip != null && list.rows.isNotEmpty()) {
                item(key = "tip") { TipCard(tip, onClose = onCloseTip, modifier = Modifier.padding(top = 16.dp)) }
            }
            list.placesLeft?.let { left ->
                item(key = "limit") {
                    GroupedRow(first = true, last = true, modifier = Modifier.padding(top = 16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.WarningAmber, contentDescription = null)
                            Text(
                                resources.getQuantityString(R.plurals.history_places_left, left, left),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
            for (day in days) {
                item(key = "day-${day.date.toEpochMilli()}", contentType = "day") { SectionTitle(HistoryFormat.day(resources, day.date)) }
                itemsIndexed(day.rows, key = { _, row -> row.id }, contentType = { _, _ -> "row" }) { index, row ->
                    GroupedRow(first = index == 0, last = index == day.rows.lastIndex) {
                        SwipeToDeleteRow(enabled = !selecting, onDelete = { onDelete(row.id) }) {
                            HistoryRowView(
                                row = row,
                                lookup = lookup,
                                unit = unit,
                                selecting = selecting,
                                selected = row.id in selected,
                                onClick = { onOpen(row.id) },
                                onDelete = { onDelete(row.id) },
                            )
                        }
                    }
                }
            }
            if (list.hasMore) {
                item(key = "more") {
                    LaunchedEffect(list.rows.size) { onLoadMore() }
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }
        }
        if (list.loaded && list.rows.isEmpty()) {
            EmptyHistory(Modifier.align(Alignment.Center).padding(padding))
        }
        // The first page of a long History takes a moment on a cold start, as the summary does.
        if (!list.loaded) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).padding(padding))
        }
    }
}

@Composable
private fun EmptyHistory(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            Icons.Outlined.History,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(48.dp),
        )
        Text(
            stringResource(R.string.history_empty_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(R.string.history_empty_message),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** The iOS swipe: a swipe to the left asks "Delete this workout?" and springs back. */
@Composable
private fun SwipeToDeleteRow(enabled: Boolean, onDelete: () -> Unit, content: @Composable () -> Unit) {
    val state = rememberSwipeToDismissBoxState()
    LaunchedEffect(state.currentValue) {
        if (state.currentValue == SwipeToDismissBoxValue.EndToStart) {
            onDelete()
            state.reset()
        }
    }
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = false,
        gesturesEnabled = enabled,
        backgroundContent = {
            // Only while swiping: always drawn, the red shows through the antialiased round corners of the card.
            if (state.dismissDirection == SwipeToDismissBoxValue.Settled) return@SwipeToDismissBox
            Box(
                modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.error).padding(horizontal = 24.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.onError)
            }
        },
        content = { Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, content = content) },
    )
}

/** Name and 🏆, "18:05 · 52 min · 4,220 kg", "Squat, Bench Press, Ro… +2" (iOS `HistoryView.row`). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryRowView(
    row: HistoryRow,
    lookup: ExerciseLookup,
    unit: WeightUnit,
    selecting: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val resources = uiResources()
    var menuOpen by rememberSaveable(row.id) { mutableStateOf(false) }
    val delete = stringResource(R.string.action_delete)
    val names = row.exerciseIds.map { lookup.name(it, resources) }
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    role = if (selecting) Role.Checkbox else Role.Button,
                    onClick = onClick,
                    onLongClick = if (selecting) null else ({ menuOpen = true }),
                    onLongClickLabel = if (selecting) null else delete,
                )
                .semantics(mergeDescendants = true) {
                    if (selecting) this.selected = selected
                    if (!selecting) customActions = listOf(CustomAccessibilityAction(delete) { onDelete(); true })
                }
                .heightIn(min = MinRowHeight)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (selecting) Checkbox(checked = selected, onCheckedChange = null)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        row.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    // Records this workout set (DESIGN V9).
                    if (row.recordCount > 0) {
                        val label = resources.getQuantityString(R.plurals.history_records_count, row.recordCount, row.recordCount)
                        Text(
                            "🏆 ${resources.integerText(row.recordCount)}",
                            style = MaterialTheme.typography.bodyMedium.tabular(),
                            fontWeight = FontWeight.SemiBold,
                            color = recordTextColor(),
                            modifier = Modifier.semantics { contentDescription = label },
                        )
                    }
                }
                Text(
                    HistoryFormat.meta(resources, row, unit),
                    style = MaterialTheme.typography.bodyMedium.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // The names give way, the count stays.
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        names.take(3).joinToString(", "),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (names.size > 3) {
                        Text(
                            "+${names.size - 3}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text(delete, color = MaterialTheme.colorScheme.error) },
                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                onClick = {
                    menuOpen = false
                    onDelete()
                },
            )
        }
    }
}

/** Share (N) on the left, Delete (N) on the right, as in Photos and Files (iOS `SelectionToolbar`). */
@Composable
private fun SelectionBar(count: Int, onShare: () -> Unit, onDelete: () -> Unit) {
    BottomAppBar {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onShare, enabled = count > 0) {
                Text(stringResource(R.string.history_share_count, count))
            }
            TextButton(onClick = onDelete, enabled = count > 0) {
                Text(
                    stringResource(R.string.action_delete_count, count),
                    color = if (count > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                )
            }
        }
    }
}
