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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.ExerciseFilter
import io.github.personan1.trainingloop.data.ExerciseEntity
import io.github.personan1.trainingloop.ui.common.ExerciseLimitDialog
import io.github.personan1.trainingloop.ui.common.appViewModel
import io.github.personan1.trainingloop.ui.common.title
import io.github.personan1.trainingloop.ui.components.GroupedRow
import io.github.personan1.trainingloop.ui.components.MinRowHeight
import io.github.personan1.trainingloop.ui.components.TrainingLoopCard
import io.github.personan1.trainingloop.ui.components.hideKeyboardOnScroll
import io.github.personan1.trainingloop.ui.navigation.ExercisePickerMode
import java.util.UUID
import kotlinx.coroutines.launch

/**
 * iOS `ExercisePickerView` (DESIGN V6). Navigation-free on purpose: the running workout (an overlay, not a
 * route) will host it too. [onPick] gets the picked exercises in the order they were ticked (one in Replace mode);
 * "Create Exercise" shows the exercise editor inside the picker and the new exercise comes back picked.
 * A host that stays composed between openings may pass its own [viewModelKey]; the picker starts clean after
 * every pick or Cancel either way.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExercisePickerScreen(
    mode: ExercisePickerMode,
    onPick: (List<UUID>) -> Unit,
    onCancel: () -> Unit,
    viewModelKey: String = "exercise-picker:$mode",
) {
    val viewModel = appViewModel(key = viewModelKey) { c -> ExercisePickerViewModel(mode, c.exercises) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val pick = { ids: List<UUID> ->
        viewModel.reset()
        onPick(ids)
    }
    val cancel = {
        viewModel.reset()
        onCancel()
    }

    val editor = state.editor
    if (editor != null) {
        ExerciseEditorContent(
            target = editor.target,
            viewModelKey = editor.viewModelKey,
            onSaved = { id -> viewModel.created(id)?.let(pick) },
            onClose = viewModel::closeEditor,
        )
        return
    }
    BackHandler(onBack = cancel)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            if (mode == ExercisePickerMode.Add) R.string.exercises_picker_add_title else R.string.exercises_picker_replace_title,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = cancel) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_cancel))
                    }
                },
                actions = { ExerciseFilterButton(state.filter, viewModel::setFilter, iconOnly = true) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            if (mode == ExercisePickerMode.Add) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Button(
                        onClick = { pick(state.picked) },
                        enabled = state.picked.isNotEmpty(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(16.dp)
                            .heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.exercises_picker_add_count, state.picked.size), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            CatalogSearchField(
                query = state.search,
                onQueryChange = viewModel::setSearch,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            val sections = state.sections ?: return@Column
            LazyColumn(
                modifier = Modifier.fillMaxSize().hideKeyboardOnScroll(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.Top,
            ) {
                item(key = "create") {
                    CreateRow(onClick = { scope.launch { viewModel.createExercise() } })
                }
                if (state.filter.isActive) {
                    item(key = "chips") {
                        ExerciseFilterChips(state.filter, viewModel::setFilter, Modifier.padding(top = 12.dp))
                    }
                }
                // In the list, under "Create Exercise": as an overlay it would cover that row.
                if (sections.isEmpty()) {
                    item(key = "empty") {
                        CatalogEmptyState(
                            search = state.search,
                            filter = state.filter,
                            onResetFilter = { viewModel.setFilter(ExerciseFilter()) },
                            modifier = Modifier.padding(top = 32.dp),
                        )
                    }
                }
                catalogRows(sections) { exercise, first, last ->
                    PickerRow(
                        exercise = exercise,
                        mode = mode,
                        picked = exercise.id in state.picked,
                        first = first,
                        last = last,
                        onClick = {
                            when (mode) {
                                ExercisePickerMode.Replace -> pick(listOf(exercise.id))
                                ExercisePickerMode.Add -> viewModel.toggle(exercise.id)
                            }
                        },
                    )
                }
            }
        }
    }

    if (state.limitReached) ExerciseLimitDialog(onDismiss = viewModel::dismissLimit)
}

/** "+ Create Exercise" heads the list (DESIGN V6). */
@Composable
private fun CreateRow(onClick: () -> Unit) {
    TrainingLoopCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = MinRowHeight)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Default.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(
                stringResource(R.string.exercises_picker_create),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun PickerRow(
    exercise: ExerciseEntity,
    mode: ExercisePickerMode,
    picked: Boolean,
    first: Boolean,
    last: Boolean,
    onClick: () -> Unit,
) {
    val action = when (mode) {
        ExercisePickerMode.Add -> Modifier.toggleable(value = picked, role = Role.Checkbox, onValueChange = { onClick() })
        ExercisePickerMode.Replace -> Modifier.clickable(role = Role.Button, onClick = onClick)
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
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                ExerciseNameLine(exercise)
                Text(
                    exercise.equipment.title(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (mode == ExercisePickerMode.Add) {
                Box {
                    Icon(
                        if (picked) Icons.Default.CheckCircle else Icons.Outlined.Circle,
                        contentDescription = null,
                        tint = if (picked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
