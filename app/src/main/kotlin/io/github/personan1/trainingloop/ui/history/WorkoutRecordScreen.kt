package io.github.personan1.trainingloop.ui.history

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Comment
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.data.EntryWithSets
import io.github.personan1.trainingloop.data.WorkoutWithEntries
import io.github.personan1.trainingloop.data.entryGroups
import io.github.personan1.trainingloop.data.recordCount
import io.github.personan1.trainingloop.ui.calendar.PlanColors
import io.github.personan1.trainingloop.ui.common.ExerciseLookup
import io.github.personan1.trainingloop.ui.common.appViewModel
import io.github.personan1.trainingloop.ui.common.integerText
import io.github.personan1.trainingloop.ui.common.rememberWorkoutStarter
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.components.ConfirmDialog
import io.github.personan1.trainingloop.ui.components.GroupedRow
import io.github.personan1.trainingloop.ui.components.MinRowHeight
import io.github.personan1.trainingloop.ui.components.TitledScreenScaffold
import io.github.personan1.trainingloop.ui.exercises.BothSidesBadge
import io.github.personan1.trainingloop.ui.navigation.AppNavigator
import io.github.personan1.trainingloop.ui.templates.SetLine
import io.github.personan1.trainingloop.ui.templates.shareText
import io.github.personan1.trainingloop.ui.templates.stripeIf
import io.github.personan1.trainingloop.workout.StartRequest
import java.util.UUID
import kotlinx.coroutines.flow.map

/**
 * A finished workout (iOS `WorkoutRecordView`, SPEC D16, D26, DESIGN V9): totals, the calendar session it counts
 * for, the note, exercises with their sets and comments, "Repeat Workout". Edit opens the record editor
 * ([onEdit]); the ⋯ menu repeats, shares and deletes. [onShowDay] shows a session's day in the Calendar; null
 * leaves the session row inert (iOS without a router).
 */
@Composable
fun WorkoutRecordScreen(
    workoutId: UUID,
    navigator: AppNavigator,
    onEdit: (UUID) -> Unit,
    onShowDay: ((CalendarDay) -> Unit)? = null,
) {
    val vm = appViewModel(key = "record-$workoutId") { c ->
        WorkoutRecordViewModel(
            workoutId = workoutId,
            workouts = c.workouts,
            sessions = c.sessions,
            exercises = c.exercises,
            settings = c.settings.values,
            workoutRunning = c.workout.state.map { it.isRunning },
        )
    }
    val load by vm.record.collectAsStateWithLifecycle()
    // Deleted here or elsewhere: leave (iOS removes it from the path).
    LaunchedEffect(load) {
        if (load is RecordLoad.Missing && !vm.deleted) navigator.back()
    }
    val record = (load as? RecordLoad.Loaded)?.record
    if (record == null || vm.deleted) {
        Box(Modifier.fillMaxSize())
        return
    }
    RecordContent(record, vm, navigator, onEdit, onShowDay)
}

@Composable
private fun RecordContent(
    record: WorkoutWithEntries,
    vm: WorkoutRecordViewModel,
    navigator: AppNavigator,
    onEdit: (UUID) -> Unit,
    onShowDay: ((CalendarDay) -> Unit)?,
) {
    val resources = uiResources()
    val context = LocalContext.current
    val lookup by vm.lookup.collectAsStateWithLifecycle()
    val unit by vm.unit.collectAsStateWithLifecycle()
    val canRepeat by vm.canRepeat.collectAsStateWithLifecycle()
    val link by vm.sessionLink.collectAsStateWithLifecycle()
    val candidates by vm.candidates.collectAsStateWithLifecycle()
    val starter = rememberWorkoutStarter()
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }
    val workout = record.workout
    val repeat = { starter.start(StartRequest.Repeat(workout.id)) }

    TitledScreenScaffold(
        title = workout.name.ifEmpty { stringResource(R.string.workout_free_name) },
        onBack = navigator::back,
        actions = {
            IconButton(onClick = { onEdit(workout.id) }) {
                Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.action_edit))
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Default.MoreHoriz, contentDescription = stringResource(R.string.history_more))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.history_repeat)) },
                        leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                        enabled = canRepeat,
                        onClick = { menuOpen = false; repeat() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.history_share)) },
                        leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            shareText(context, HistoryTextExport(resources).workout(record, lookup, unit))
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                        onClick = { menuOpen = false; confirmingDelete = true },
                    )
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
        ) {
            item(key = "totals") { Totals(record, unit) }
            sessionItems(link, onShowDay, onUnlink = { vm.link(null) }, onChoose = vm::openCandidates)
            if (workout.note.isNotEmpty()) {
                item(key = "note-title") { SectionTitle(stringResource(R.string.history_note)) }
                item(key = "note") {
                    GroupedRow(first = true, last = true) {
                        Text(workout.note, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(16.dp))
                    }
                }
            }
            record.entryGroups.forEachIndexed { index, group -> entryGroup(index, group, lookup, unit) }
            item(key = "repeat") {
                Column(Modifier.padding(top = 24.dp)) {
                    Button(
                        onClick = repeat,
                        enabled = canRepeat,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(20.dp))
                        Text(
                            stringResource(R.string.history_repeat),
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    if (!canRepeat) {
                        Text(
                            stringResource(R.string.history_repeat_footer),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
                        )
                    }
                }
            }
        }
    }

    candidates?.let { list -> SessionPicker(list, onPick = { vm.link(it) }, onDismiss = vm::closeCandidates) }
    if (confirmingDelete) {
        ConfirmDialog(
            title = stringResource(R.string.history_delete_title),
            text = stringResource(R.string.history_delete_message),
            confirmText = stringResource(R.string.action_delete),
            onConfirm = {
                confirmingDelete = false
                vm.delete()
                navigator.back()
            },
            onDismiss = { confirmingDelete = false },
        )
    }
}

/** Started, Duration, Volume, Sets, New Records 🏆 N. */
@Composable
private fun Totals(record: WorkoutWithEntries, unit: WeightUnit) {
    val resources = uiResources()
    val workout = record.workout
    val rows = buildList {
        add(stringResource(R.string.history_started) to HistoryFormat.started(resources, workout.startedAt))
        add(stringResource(R.string.history_duration) to HistoryFormat.duration(resources, workout.durationSeconds))
        add(stringResource(R.string.history_volume) to HistoryFormat.volume(resources, workout.totalVolumeKg, unit))
        add(stringResource(R.string.history_sets) to resources.integerText(workout.totalSets))
        val records = record.recordCount
        if (records > 0) add(stringResource(R.string.history_new_records) to "🏆 ${resources.integerText(records)}")
    }
    Column {
        rows.forEachIndexed { index, (label, value) ->
            GroupedRow(first = index == 0, last = index == rows.lastIndex) {
                LabeledValue(label, value, valueColor = if (index == 4) recordTextColor() else androidx.compose.ui.graphics.Color.Unspecified)
            }
        }
    }
}

/** "Session: Push · from Coach · moved from Fri, 4 Dec", Don't Count; or "Count for a Session" (D26). */
private fun LazyListScope.sessionItems(
    link: SessionLinkState,
    onShowDay: ((CalendarDay) -> Unit)?,
    onUnlink: () -> Unit,
    onChoose: () -> Unit,
) {
    val linked = link.linked
    if (linked == null && !link.canLink) return
    item(key = "session") {
        val resources = uiResources()
        Column(Modifier.padding(top = 20.dp)) {
            if (linked != null) {
                val session = linked.session
                val calendarDay = HistoryFormat.calendarDay(resources, session.day)
                val detail = buildList {
                    session.coachName?.takeIf { it.isNotEmpty() }?.let { add(stringResource(R.string.history_session_from, it)) }
                    add(if (linked.moved) stringResource(R.string.history_session_moved, calendarDay) else calendarDay)
                }.joinToString(" · ")
                GroupedRow(first = true, last = false) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (onShowDay != null) Modifier.clickable(role = Role.Button) { onShowDay(session.day) } else Modifier,
                            )
                            .heightIn(min = MinRowHeight)
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .semantics(mergeDescendants = true) {},
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            stringResource(R.string.history_session, linked.title),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        // Weighted too, so a long "moved from …" never squeezes the title to a letter column.
                        Text(
                            detail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (linked.moved) PlanColors.partial else MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                }
                GroupedRow(first = false, last = true) {
                    ActionRow(stringResource(R.string.history_dont_count), Icons.Outlined.RemoveCircleOutline, onUnlink)
                }
            } else {
                GroupedRow(first = true, last = true) {
                    ActionRow(stringResource(R.string.history_count_for_session), Icons.Outlined.EventAvailable, onChoose)
                }
            }
        }
    }
}

@Composable
private fun ActionRow(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MinRowHeight)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
    }
}

/** One exercise, or a superset's exercises under "Superset" with a stripe. */
private fun LazyListScope.entryGroup(index: Int, group: List<EntryWithSets>, lookup: ExerciseLookup, unit: WeightUnit) {
    val superset = group.size > 1
    if (superset) {
        item(key = "superset-$index") { SectionTitle(stringResource(R.string.history_superset)) }
    } else {
        item(key = "space-$index") { Box(Modifier.padding(top = 20.dp)) }
    }
    val rows = group.flatMap { entry ->
        val sets = entry.orderedSets
        buildList<EntryRow> {
            add(EntryRow.Header(entry))
            if (sets.isEmpty()) add(EntryRow.NoSets(entry))
            sets.forEachIndexed { number, _ -> add(EntryRow.Set(entry, number)) }
            if (entry.entry.note.isNotEmpty()) add(EntryRow.Comment(entry))
        }
    }
    itemsIndexed(rows, key = { _, row -> "$index-${row.key}" }) { position, row ->
        GroupedRow(first = position == 0, last = position == rows.lastIndex) {
            Box(Modifier.stripeIf(superset)) { EntryRowView(row, lookup, unit) }
        }
    }
}

private sealed interface EntryRow {
    val entry: EntryWithSets
    val key: String

    data class Header(override val entry: EntryWithSets) : EntryRow {
        override val key get() = "h-${entry.entry.id}"
    }

    data class NoSets(override val entry: EntryWithSets) : EntryRow {
        override val key get() = "n-${entry.entry.id}"
    }

    data class Set(override val entry: EntryWithSets, val index: Int) : EntryRow {
        override val key get() = "s-${entry.entry.id}-$index"
    }

    data class Comment(override val entry: EntryWithSets) : EntryRow {
        override val key get() = "c-${entry.entry.id}"
    }
}

@Composable
private fun EntryRowView(row: EntryRow, lookup: ExerciseLookup, unit: WeightUnit) {
    val resources = uiResources()
    val padding = Modifier.fillMaxWidth().heightIn(min = MinRowHeight).padding(horizontal = 16.dp, vertical = 10.dp)
    when (row) {
        is EntryRow.Header -> Row(
            modifier = padding.semantics(mergeDescendants = true) { heading() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val id = row.entry.entry.exerciseID
            Text(
                lookup.name(id, resources),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (lookup[id]?.bySide == true) BothSidesBadge()
        }
        is EntryRow.NoSets -> Box(padding, contentAlignment = Alignment.CenterStart) {
            Text(stringResource(R.string.history_no_sets), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        is EntryRow.Set -> {
            val set = row.entry.orderedSets.getOrNull(row.index) ?: return
            Box(padding.semantics(mergeDescendants = true) {}, contentAlignment = Alignment.CenterStart) {
                SetLine(
                    number = row.index + 1,
                    set = set.planned,
                    weighted = set.weightKg != null,
                    lastWeightKnown = false,
                    unit = unit,
                )
            }
        }
        is EntryRow.Comment -> Row(
            modifier = padding.semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                Icons.AutoMirrored.Outlined.Comment,
                contentDescription = stringResource(R.string.history_comment),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp).padding(top = 2.dp),
            )
            Text(row.entry.entry.note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** "Count for a Session": open sessions within a week of the workout (iOS `SessionLinkPicker`). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionPicker(candidates: List<SessionCandidate>, onPick: (UUID) -> Unit, onDismiss: () -> Unit) {
    val resources = uiResources()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.history_count_for_session),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
            Column(Modifier.verticalScroll(rememberScrollState())) {
                candidates.forEachIndexed { index, candidate ->
                    GroupedRow(first = index == 0, last = index == candidates.lastIndex) {
                        LabeledValue(
                            candidate.title,
                            HistoryFormat.calendarDay(resources, candidate.session.day),
                            modifier = Modifier.clickable(role = Role.Button) { onPick(candidate.session.id) },
                        )
                    }
                }
            }
        }
    }
}
