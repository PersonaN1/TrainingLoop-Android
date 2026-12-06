package io.github.personan1.trainingloop.ui.exercises

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.ExerciseFilter
import io.github.personan1.trainingloop.data.ExerciseEntity
import io.github.personan1.trainingloop.data.MergeProblem
import io.github.personan1.trainingloop.ui.common.ExerciseLimitDialog
import io.github.personan1.trainingloop.ui.common.appViewModel
import io.github.personan1.trainingloop.ui.common.summaryLine
import io.github.personan1.trainingloop.ui.common.title
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.components.GroupedRow
import io.github.personan1.trainingloop.ui.components.MinRowHeight
import io.github.personan1.trainingloop.ui.components.TitledScreenScaffold
import io.github.personan1.trainingloop.ui.components.hideKeyboardOnScroll
import io.github.personan1.trainingloop.ui.navigation.AppNavigator
import io.github.personan1.trainingloop.ui.navigation.HideBottomBarWhile
import io.github.personan1.trainingloop.tips.Tip
import io.github.personan1.trainingloop.ui.tips.TipCard
import io.github.personan1.trainingloop.ui.tips.TipPopup
import io.github.personan1.trainingloop.ui.tips.rememberTips
import java.util.UUID
import kotlinx.coroutines.launch

/** The Exercises tab (iOS `ExercisesView`; SPEC D8, D13, D24; DESIGN V10, V14). */
@Composable
fun ExercisesScreen(navigator: AppNavigator) {
    val viewModel = appViewModel { c ->
        val workout = c.workout
        ExercisesViewModel(c.exercises, c.history, c.settings.values, inWorkout = workout::uses)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val resources = uiResources()
    val selection = state.selection
    val tips = rememberTips()
    HideBottomBarWhile(selection.active)
    BackHandler(selection.active, viewModel::finishSelecting)
    // Workouts happen in other tabs; coming back here picks up their sets.
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshSummaries()
        onPauseOrDispose {}
    }

    TitledScreenScaffold(
        title = stringResource(R.string.tab_exercises),
        largeTitle = true,
        actions = {
            if (selection.active) {
                TextButton(onClick = viewModel::finishSelecting) { Text(stringResource(R.string.action_done)) }
            } else {
                ExerciseFilterButton(state.filter, viewModel::setFilter, offersDone = true)
                TipPopup(
                    tip = tips.visible(Tip.MergeExercises),
                    onDismiss = { tips.dismiss(Tip.MergeExercises) },
                ) {
                    TextButton(
                        onClick = {
                            tips.dismiss(Tip.MergeExercises)
                            viewModel.startSelecting()
                        },
                        enabled = state.exerciseCount >= 2,
                    ) {
                        Text(stringResource(R.string.action_select))
                    }
                }
                IconButton(onClick = {
                    scope.launch { viewModel.newExerciseTarget()?.let(navigator::openExerciseEditor) }
                }) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.exercises_new))
                }
            }
        },
        bottomBar = {
            if (selection.active) MergeBar(enabled = selection.selected.size == 2, onMerge = viewModel::startMerge)
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            CatalogSearchField(
                query = state.search,
                onQueryChange = viewModel::setSearch,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            val sections = state.sections
            Box(modifier = Modifier.fillMaxSize()) {
                if (sections != null) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().hideKeyboardOnScroll(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                    ) {
                        if (state.filter.isActive) {
                            item(key = "chips") { ExerciseFilterChips(state.filter, viewModel::setFilter) }
                        }
                        // iOS ExerciseStatsTip: closed for good once an exercise's statistics are opened.
                        if (!selection.active) {
                            tips.visible(Tip.ExerciseStats)?.let { tip ->
                                item(key = "tip") {
                                    TipCard(tip, onClose = { tips.dismiss(tip) }, modifier = Modifier.padding(bottom = 8.dp))
                                }
                            }
                        }
                        catalogRows(sections) { exercise, first, last ->
                            CatalogRow(
                                exercise = exercise,
                                line = resources.summaryLine(state.summary(exercise), exercise.equipment, state.weightUnit),
                                first = first,
                                last = last,
                                selecting = selection.active,
                                selected = exercise.id in selection.selected,
                                onOpen = { navigator.openExercise(exercise.id) },
                                onToggle = { viewModel.toggleSelected(exercise.id) },
                            )
                        }
                    }
                    if (sections.isEmpty()) {
                        CatalogEmptyState(
                            search = state.search,
                            filter = state.filter,
                            onResetFilter = { viewModel.setFilter(ExerciseFilter()) },
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                }
            }
        }
    }

    state.merging?.let { pair ->
        MergeDialog(pair, onMerge = viewModel::merge, onDismiss = viewModel::cancelMerge)
    }
    state.refusal?.let { refusal ->
        AlertDialog(
            onDismissRequest = viewModel::dismissRefusal,
            title = { Text(stringResource(R.string.exercises_merge_problem_title)) },
            text = {
                Text(
                    when (refusal.problem) {
                        MergeProblem.Measure -> stringResource(
                            R.string.exercises_merge_problem_measure,
                            refusal.first.name,
                            refusal.second.name,
                        )
                        MergeProblem.InWorkout -> stringResource(R.string.exercises_merge_problem_workout)
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = viewModel::dismissRefusal) { Text(stringResource(R.string.action_ok)) }
            },
        )
    }
    if (state.limitReached) ExerciseLimitDialog(onDismiss = viewModel::dismissLimit)
}

/** The catalog's groups as headed cards of rows, one lazy item per row. */
internal fun LazyListScope.catalogRows(
    sections: List<CatalogSection>,
    row: @Composable (exercise: ExerciseEntity, first: Boolean, last: Boolean) -> Unit,
) {
    sections.forEach { section ->
        item(key = "header-${section.group.rawValue}", contentType = "header") {
            CatalogSectionHeader(section.group.title())
        }
        itemsIndexed(section.exercises, key = { _, exercise -> exercise.id }, contentType = { _, _ -> "row" }) { index, exercise ->
            row(exercise, index == 0, index == section.exercises.lastIndex)
        }
    }
}

@Composable
private fun CatalogRow(
    exercise: ExerciseEntity,
    line: String,
    first: Boolean,
    last: Boolean,
    selecting: Boolean,
    selected: Boolean,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
) {
    val action = if (selecting) {
        Modifier.toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
    } else {
        Modifier.clickable(role = Role.Button, onClick = onOpen)
    }
    GroupedRow(first = first, last = last) {
        Row(
            modifier = action
                .fillMaxWidth()
                .heightIn(min = MinRowHeight)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (selecting) Checkbox(checked = selected, onCheckedChange = null)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                ExerciseNameLine(exercise)
                Text(line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Selection mode's bar (DESIGN V14): the hint on the left, "Merge" with exactly two ticked. */
@Composable
private fun MergeBar(enabled: Boolean, onMerge: () -> Unit) {
    BottomAppBar {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.exercises_select_two),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Button(onClick = onMerge, enabled = enabled) { Text(stringResource(R.string.exercises_merge)) }
        }
    }
}

/** "Merge exercises?" with a button per exercise to keep (iOS confirmation dialog). */
@Composable
private fun MergeDialog(pair: MergePair, onMerge: (other: UUID, kept: UUID) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.exercises_merge_title)) },
        text = {
            Text(
                stringResource(
                    R.string.exercises_merge_counts,
                    pair.first.name,
                    pair.firstCount,
                    pair.second.name,
                    pair.secondCount,
                ) + "\n\n" + stringResource(R.string.exercises_merge_warning),
            )
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = { onMerge(pair.second.id, pair.first.id) }) {
                    Text(stringResource(R.string.exercises_merge_keep, pair.first.name))
                }
                TextButton(onClick = { onMerge(pair.first.id, pair.second.id) }) {
                    Text(stringResource(R.string.exercises_merge_keep, pair.second.name))
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}
