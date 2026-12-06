package io.github.personan1.trainingloop.ui.workout

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.ActiveWorkout
import io.github.personan1.trainingloop.ui.common.ExerciseLookup
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.components.GroupedRow
import io.github.personan1.trainingloop.ui.components.MinRowHeight
import io.github.personan1.trainingloop.ui.components.reorderHandle
import io.github.personan1.trainingloop.ui.components.reorderableItem
import io.github.personan1.trainingloop.ui.components.rememberReorderState
import io.github.personan1.trainingloop.ui.exercises.BothSidesBadge
import io.github.personan1.trainingloop.ui.templates.supersetStripe
import io.github.personan1.trainingloop.ui.templates.tabular
import java.util.UUID

/**
 * "Change Order" (iOS `WorkoutView` reorder sheet, D6): every exercise in one list, supersets marked with the
 * stripe. Dropping an exercise between two of a superset adds it there; away from it takes it out.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutOrderScreen(viewModel: WorkoutViewModel, workout: ActiveWorkout, dragOrder: List<UUID>?, lookup: ExerciseLookup) {
    BackHandler(onBack = viewModel::stopReordering)
    val resources = uiResources()
    val rows = viewModel.orderRows(workout, dragOrder)
    val listState = rememberLazyListState()
    val reorder = rememberReorderState(
        listState = listState,
        onMove = { from, to -> viewModel.dragRow(from as UUID, to as UUID) },
        onDragFinished = viewModel::finishDrag,
        canDrop = { _, to -> to is UUID },
    )
    val moveUp = stringResource(R.string.templates_move_up)
    val moveDown = stringResource(R.string.templates_move_down)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.workout_change_order)) },
                    actions = {
                        TextButton(onClick = viewModel::stopReordering) {
                            Text(stringResource(R.string.action_done), fontWeight = FontWeight.SemiBold)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            },
        ) { padding ->
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = padding.calculateTopPadding() + 8.dp,
                    bottom = padding.calculateBottomPadding() + 24.dp,
                ),
            ) {
                itemsIndexed(rows, key = { _, row -> row.exercise.id }) { index, row ->
                    val id = row.exercise.id
                    val stored = lookup[row.exercise.exerciseID]
                    val name = lookup.name(row.exercise.exerciseID, resources)
                    GroupedRow(
                        first = index == 0,
                        last = index == rows.lastIndex,
                        modifier = reorderableItem(reorder, id),
                    ) {
                        val stripe = if (row.supersetId != null) {
                            Modifier.supersetStripe(MaterialTheme.colorScheme.primary, row.isFirst, row.isLast)
                        } else {
                            Modifier
                        }
                        Box(stripe) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = MinRowHeight)
                                    .semantics(mergeDescendants = true) {
                                        customActions = buildList {
                                            if (index > 0) add(CustomAccessibilityAction(moveUp) { viewModel.moveRowBy(id, -1); true })
                                            if (index < rows.lastIndex) {
                                                add(CustomAccessibilityAction(moveDown) { viewModel.moveRowBy(id, 1); true })
                                            }
                                        }
                                    }
                                    .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                // The name takes the room up to the handle; the L+R chip follows it.
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (stored?.bySide == true) BothSidesBadge()
                                }
                                // Done of all sets, as on iOS.
                                Text(
                                    WorkoutFormat.orderProgress(resources, row.exercise),
                                    style = MaterialTheme.typography.bodyMedium.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Box(
                                    modifier = Modifier.size(48.dp).reorderHandle(reorder, id),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Filled.DragHandle,
                                        contentDescription = resources.getString(R.string.templates_reorder_handle, name),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                item(key = "footer") {
                    Text(
                        stringResource(R.string.workout_order_footer),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}
