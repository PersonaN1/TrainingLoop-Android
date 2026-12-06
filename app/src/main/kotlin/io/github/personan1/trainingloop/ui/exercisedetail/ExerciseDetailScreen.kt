package io.github.personan1.trainingloop.ui.exercisedetail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.ExerciseStats
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.data.ExerciseEntity
import io.github.personan1.trainingloop.data.ExerciseWorkout
import io.github.personan1.trainingloop.ui.common.ExerciseLimitDialog
import io.github.personan1.trainingloop.ui.common.StatsFormat
import io.github.personan1.trainingloop.ui.common.TemplateFormat
import io.github.personan1.trainingloop.ui.common.appViewModel
import io.github.personan1.trainingloop.ui.common.integerText
import io.github.personan1.trainingloop.ui.common.title
import io.github.personan1.trainingloop.ui.common.titles
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.common.weightText
import io.github.personan1.trainingloop.ui.components.ConfirmDialog
import io.github.personan1.trainingloop.ui.components.GroupedRow
import io.github.personan1.trainingloop.ui.components.MinRowHeight
import io.github.personan1.trainingloop.ui.components.TitledScreenScaffold
import io.github.personan1.trainingloop.ui.components.TrainingLoopCard
import io.github.personan1.trainingloop.ui.exercises.CustomBadge
import io.github.personan1.trainingloop.ui.navigation.AppNavigator
import io.github.personan1.trainingloop.ui.navigation.ExerciseEditorTarget
import io.github.personan1.trainingloop.ui.theme.TrainingLoopCoral
import io.github.personan1.trainingloop.ui.theme.TrainingLoopRecordText
import io.github.personan1.trainingloop.tips.Tip
import io.github.personan1.trainingloop.ui.tips.rememberTips
import java.util.UUID
import kotlinx.coroutines.launch

/** iOS `ExerciseDetailView`: chart, records and workouts (SPEC D10, DESIGN V7), the description and the catalog actions (D8). */
@Composable
fun ExerciseDetailScreen(exerciseId: UUID, navigator: AppNavigator) {
    val vm = appViewModel(key = exerciseId.toString()) { c ->
        ExerciseDetailViewModel(exerciseId, c.exercises, c.history, c.settings.values, inWorkout = { c.workout.uses(it) })
    }
    val state by vm.state.collectAsStateWithLifecycle()
    // The statistics are seen: the Exercises tab's tip about them is done (iOS ExerciseStatsTip).
    val tips = rememberTips()
    LaunchedEffect(tips.visible(Tip.ExerciseStats)) { tips.dismiss(Tip.ExerciseStats) }
    // Again each time the screen shows: a workout may have been edited meanwhile.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.load() }

    when (val load = state.exercise) {
        ExerciseLoad.Loading -> TitledScreenScaffold(title = "", largeTitle = true, onBack = navigator::back) {}
        // Deleted elsewhere (e.g. merged away): nothing to show.
        ExerciseLoad.Missing -> {
            TitledScreenScaffold(title = "", largeTitle = true, onBack = navigator::back) {}
            LaunchedEffect(Unit) { if (!vm.leaving) navigator.back() }
        }
        is ExerciseLoad.Loaded -> ExerciseDetail(load.exercise, state, vm, navigator)
    }
}

@Composable
private fun ExerciseDetail(
    exercise: ExerciseEntity,
    state: ExerciseDetailUiState,
    vm: ExerciseDetailViewModel,
    navigator: AppNavigator,
) {
    val resources = uiResources()
    val scope = rememberCoroutineScope()
    var showingAllTimes by rememberSaveable { mutableStateOf(false) }
    var showingEstimateInfo by rememberSaveable { mutableStateOf(false) }
    var limitReached by rememberSaveable { mutableStateOf(false) }
    // Null: no dialog; else whether "Delete" archives.
    var confirmingDelete by rememberSaveable { mutableStateOf<Boolean?>(null) }

    val stats = state.history.stats
    val unit = state.unit
    val workouts = state.history.workouts
    val tileExercise = TileExercise(exercise.measure, exercise.weighted, exercise.equipment)
    val tiles = remember(stats, tileExercise, unit, resources) { recordTiles(resources, tileExercise, stats, unit) }
    val times = remember(stats) { stats.times() }

    fun leave(removal: Removal) {
        vm.remove(removal)
        navigator.back()
    }

    TitledScreenScaffold(
        title = exercise.name,
        largeTitle = true,
        onBack = navigator::back,
        actions = {
            IconButton(onClick = {
                if (exercise.isCustom) {
                    navigator.openExerciseEditor(ExerciseEditorTarget.Edit(exercise.id))
                } else {
                    navigator.editBuiltinExercise(exercise.id)
                }
            }) {
                Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.action_edit))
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
            when {
                workouts == null -> item(key = "loading") {
                    TrainingLoopCard(Modifier.fillMaxWidth()) {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                }
                stats.workoutCount == 0 -> item(key = "empty") {
                    TrainingLoopCard(Modifier.fillMaxWidth()) {
                        Text(
                            stringResource(R.string.detail_not_done_yet),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.heightIn(min = MinRowHeight).padding(16.dp),
                        )
                    }
                }
                else -> {
                    item(key = "chart") {
                        TrainingLoopCard(Modifier.fillMaxWidth()) {
                            ExerciseChart(
                                stats = stats,
                                metrics = state.metrics,
                                equipment = exercise.equipment,
                                unit = unit,
                                choice = state.choice,
                                timed = exercise.measure == Measure.RepsAndTime,
                                onMetric = vm::selectMetric,
                                onPeriod = vm::selectPeriod,
                                onSeconds = vm::selectSeconds,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                    recordsSection(
                        tiles = tiles,
                        allTimesCount = if (exercise.measure == Measure.RepsAndTime && times.size > TIME_TILES) times.size else null,
                        onInfo = { showingEstimateInfo = true },
                        onAllTimes = { showingAllTimes = true },
                    )
                    val forReps = if (exercise.measure == Measure.RepsAndTime) emptyList() else stats.bestWeightForReps
                    if (forReps.isNotEmpty()) bestWeightForRepsSection(forReps, unit)
                    workoutsSection(workouts, stats, exercise, unit, onOpen = navigator::openWorkoutRecord)
                }
            }
            aboutSection(exercise)
            if (exercise.note.isNotEmpty()) {
                item(key = "note-header") { SectionHeader(stringResource(R.string.detail_note)) }
                item(key = "note") {
                    GroupedRow(first = true, last = true) {
                        Text(exercise.note, modifier = Modifier.fillMaxWidth().padding(16.dp))
                    }
                }
            }
            actionsSection(
                exercise = exercise,
                onDuplicate = {
                    scope.launch {
                        when (val result = vm.duplicate()) {
                            DuplicateResult.LimitReached -> limitReached = true
                            is DuplicateResult.Copy ->
                                navigator.openExerciseEditor(ExerciseEditorTarget.Copy(result.sourceId, result.name))
                            null -> Unit
                        }
                    }
                },
                onDelete = { scope.launch { confirmingDelete = vm.keepsRecords() } },
                onHide = { leave(Removal.Hide) },
            )
        }
    }

    if (showingEstimateInfo) EstimatedMaxInfoSheet(onDismiss = { showingEstimateInfo = false })
    if (showingAllTimes) {
        TimeRecordsSheet(times, exercise.equipment, unit, onDismiss = { showingAllTimes = false })
    }
    if (limitReached) ExerciseLimitDialog(onDismiss = { limitReached = false })
    confirmingDelete?.let { keepsRecords ->
        ConfirmDialog(
            title = stringResource(R.string.detail_delete_title),
            confirmText = stringResource(R.string.action_delete),
            text = if (keepsRecords) stringResource(R.string.detail_delete_archive_message) else null,
            onConfirm = {
                confirmingDelete = null
                leave(if (keepsRecords) Removal.Archive else Removal.Delete)
            },
            onDismiss = { confirmingDelete = null },
        )
    }
}

// ---- Sections ----

private fun LazyListScope.recordsSection(
    tiles: List<RecordTileModel>,
    allTimesCount: Int?,
    onInfo: () -> Unit,
    onAllTimes: () -> Unit,
) {
    item(key = "records-header") { SectionHeader(stringResource(R.string.detail_personal_records)) }
    tiles.chunked(2).forEachIndexed { row, pair ->
        item(key = "tiles-$row") {
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                for (tile in pair) {
                    RecordTile(tile, Modifier.weight(1f).fillMaxHeight(), onInfo = if (tile.info) onInfo else null)
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
    if (allTimesCount != null) {
        item(key = "all-times") {
            GroupedRow(first = true, last = true) {
                Text(
                    stringResource(R.string.detail_all_records, allTimesCount),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button, onClick = onAllTimes)
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }
    }
}

private fun LazyListScope.bestWeightForRepsSection(items: List<ExerciseStats.WeightForReps>, unit: WeightUnit) {
    item(key = "for-reps-header") { SectionHeader(stringResource(R.string.detail_best_weight_for_reps)) }
    items.forEachIndexed { index, item ->
        item(key = "for-reps-${item.reps}") {
            val resources = uiResources()
            GroupedRow(first = index == 0, last = index == items.lastIndex) {
                LabeledRow(label = TemplateFormat.reps(resources, item.reps..item.reps)) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(resources.weightText(item.best.value, unit), style = numberStyle())
                        Text(
                            StatsFormat.date(resources, item.best.date),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

private fun LazyListScope.workoutsSection(
    workouts: List<ExerciseWorkout>,
    stats: ExerciseStats,
    exercise: ExerciseEntity,
    unit: WeightUnit,
    onOpen: (UUID) -> Unit,
) {
    item(key = "workouts-header") { SectionHeader(stringResource(R.string.detail_workouts)) }
    val indices = workouts.indices.reversed().toList()
    indices.forEachIndexed { position, index ->
        val workout = workouts[index]
        item(key = "workout-${workout.workoutId}-$index") {
            GroupedRow(first = position == 0, last = position == indices.lastIndex) {
                WorkoutRow(
                    workout = workout,
                    records = stats.records.getOrNull(index)?.lines?.size ?: 0,
                    exercise = exercise,
                    unit = unit,
                    onClick = { onOpen(workout.workoutId) },
                )
            }
        }
    }
}

@Composable
private fun WorkoutRow(workout: ExerciseWorkout, records: Int, exercise: ExerciseEntity, unit: WeightUnit, onClick: () -> Unit) {
    val resources = uiResources()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = MinRowHeight)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                StatsFormat.date(resources, workout.startedAt),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            )
            Text(
                workout.name,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (records > 0) {
                val label = resources.getQuantityString(R.plurals.detail_records, records, records)
                Text(
                    "🏆 ${resources.integerText(records)}",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = recordTextColor(),
                    modifier = Modifier.semantics { contentDescription = label },
                )
            }
        }
        Text(
            StatsFormat.sets(resources, workout.sets, exercise.equipment, unit),
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
        )
    }
}

private fun LazyListScope.aboutSection(exercise: ExerciseEntity) {
    item(key = "about-header") {
        if (exercise.isCustom) {
            Box(Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp)) { CustomBadge() }
        } else {
            Spacer(Modifier.height(24.dp))
        }
    }
    item(key = "about") {
        val resources = uiResources()
        val yes = stringResource(R.string.detail_yes)
        val rows = buildList {
            add(stringResource(R.string.detail_muscle_group) to exercise.primaryGroup.title())
            if (exercise.muscles.isNotEmpty()) add(stringResource(R.string.detail_target_muscles) to exercise.muscles.titles(resources))
            add(stringResource(R.string.detail_equipment) to exercise.equipment.title())
            add(stringResource(R.string.detail_exercise_type) to exercise.measure.title())
            add(stringResource(R.string.detail_with_weight) to if (exercise.weighted) yes else stringResource(R.string.detail_no))
            if (exercise.bySide) add(stringResource(R.string.detail_left_and_right) to yes)
        }
        Column {
            rows.forEachIndexed { index, (label, value) ->
                GroupedRow(first = index == 0, last = index == rows.lastIndex) {
                    LabeledRow(label) {
                        Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

private fun LazyListScope.actionsSection(
    exercise: ExerciseEntity,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onHide: () -> Unit,
) {
    item(key = "actions") {
        Column(Modifier.padding(top = 24.dp)) {
            ActionRow(
                text = stringResource(if (exercise.isCustom) R.string.action_duplicate else R.string.detail_duplicate_as_custom),
                icon = Icons.Outlined.ContentCopy,
                first = true,
                last = false,
                onClick = onDuplicate,
            )
            if (exercise.isCustom) {
                ActionRow(
                    text = stringResource(R.string.detail_delete_exercise),
                    icon = Icons.Outlined.Delete,
                    first = false,
                    last = true,
                    color = MaterialTheme.colorScheme.error,
                    onClick = onDelete,
                )
            } else {
                ActionRow(
                    text = stringResource(R.string.detail_hide_from_catalog),
                    icon = Icons.Outlined.VisibilityOff,
                    first = false,
                    last = true,
                    onClick = onHide,
                )
                Text(
                    stringResource(R.string.detail_hidden_footer),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}

// ---- Parts ----

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp).semantics { heading() },
    )
}

@Composable
private fun LabeledRow(label: String, value: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = MinRowHeight).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, modifier = Modifier.weight(1f))
        value()
    }
}

@Composable
private fun ActionRow(
    text: String,
    icon: ImageVector,
    first: Boolean,
    last: Boolean,
    color: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit,
) {
    GroupedRow(first = first, last = last) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
            Text(text, color = color)
        }
    }
}

@Composable
private fun numberStyle() = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum")

/** Dark coral keeps ~4.5:1 on white; on a dark background the bright one reads better (iOS `recordText`). */
@Composable
private fun recordTextColor(): Color =
    if (MaterialTheme.colorScheme.background.luminance() < 0.5f) TrainingLoopCoral else TrainingLoopRecordText
