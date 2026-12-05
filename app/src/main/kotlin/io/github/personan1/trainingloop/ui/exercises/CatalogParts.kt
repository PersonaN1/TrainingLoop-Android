package io.github.personan1.trainingloop.ui.exercises

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.FilterAltOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.ExerciseFilter
import io.github.personan1.trainingloop.core.Muscle
import io.github.personan1.trainingloop.core.MuscleGroup
import io.github.personan1.trainingloop.data.ExerciseEntity
import io.github.personan1.trainingloop.ui.common.title
import io.github.personan1.trainingloop.ui.components.MinRowHeight

// iOS Components/CatalogParts.swift: pieces shared by the Exercises tab and the exercise picker (DESIGN V6, V10).

/** The search field under the title (iOS `.searchable(displayMode: .always)`). */
@Composable
fun CatalogSearchField(query: String, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    TextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth(),
        placeholder = { Text(stringResource(R.string.exercises_search)) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Default.Cancel, contentDescription = stringResource(R.string.exercises_clear_search))
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
            keyboard?.hide()
            focusManager.clearFocus()
        }),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

/**
 * "Filter ▾" (iOS `ExerciseFilterMenu`): opens a sheet with the muscle group and its target muscle, equipment,
 * only custom, only done. [offersDone]: the picker doesn't know the history and has no "Only Done". [iconOnly]: an
 * icon where the bar is short of room, filled while the filter is on.
 */
@Composable
fun ExerciseFilterButton(
    filter: ExerciseFilter,
    onFilterChange: (ExerciseFilter) -> Unit,
    offersDone: Boolean = false,
    iconOnly: Boolean = false,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val label = if (filter.isActive) {
        stringResource(R.string.exercises_filter_count, filter.activeCount)
    } else {
        stringResource(R.string.exercises_filter)
    }
    val tint = if (filter.isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    if (iconOnly) {
        IconButton(onClick = { open = true }) {
            Icon(
                if (filter.isActive) Icons.Default.FilterAlt else Icons.Default.FilterList,
                contentDescription = label,
                tint = tint,
            )
        }
    } else {
        TextButton(onClick = { open = true }) {
            Text(label, color = tint, fontWeight = if (filter.isActive) FontWeight.SemiBold else FontWeight.Normal)
            Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = tint)
        }
    }
    if (open) {
        ExerciseFilterSheet(filter, onFilterChange, offersDone, onDismiss = { open = false })
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ExerciseFilterSheet(
    filter: ExerciseFilter,
    onFilterChange: (ExerciseFilter) -> Unit,
    offersDone: Boolean,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.exercises_filter),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                if (filter.isActive) {
                    TextButton(onClick = { onFilterChange(ExerciseFilter()) }) {
                        Text(stringResource(R.string.exercises_reset_filter))
                    }
                }
            }
            ChoiceChips(
                title = stringResource(R.string.exercises_filter_group),
                options = MuscleGroup.entries,
                selected = filter.group,
                label = { it.title() },
                onSelect = { onFilterChange(filter.withGroup(it)) },
            )
            val group = filter.group
            if (group != null && group.muscles.isNotEmpty()) {
                ChoiceChips(
                    title = stringResource(R.string.exercises_filter_muscle),
                    options = group.muscles,
                    selected = filter.muscle,
                    label = { it.title() },
                    onSelect = { onFilterChange(filter.withMuscle(it)) },
                )
            }
            ChoiceChips(
                title = stringResource(R.string.exercises_filter_equipment),
                options = Equipment.entries,
                selected = filter.equipment,
                label = { it.title() },
                onSelect = { onFilterChange(filter.copy(equipment = it)) },
            )
            HorizontalDivider()
            FilterSwitchRow(stringResource(R.string.exercises_filter_only_custom), filter.onlyCustom) {
                onFilterChange(filter.copy(onlyCustom = it))
            }
            if (offersDone) {
                FilterSwitchRow(stringResource(R.string.exercises_filter_only_done), filter.onlyDone) {
                    onFilterChange(filter.copy(onlyDone = it))
                }
            }
        }
    }
}

/** One picker of the filter: "Any" and the options as chips, one chosen (iOS menu `Picker`). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceChips(
    title: String,
    options: List<T>,
    selected: T?,
    label: @Composable (T) -> String,
    onSelect: (T?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { heading() },
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceChip(stringResource(R.string.exercises_filter_any), selected == null) { onSelect(null) }
            options.forEach { option -> ChoiceChip(label(option), selected == option) { onSelect(option) } }
        }
    }
}

@Composable
private fun ChoiceChip(text: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(text) },
        leadingIcon = if (selected) ({ Icon(Icons.Default.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }) else null,
        // No heightIn: the chip already reserves a 48dp touch target around its 32dp body.
    )
}

@Composable
private fun FilterSwitchRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MinRowHeight)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** One chip per active condition; ✕ removes it. Goes first in the list, only while the filter is on. */
@Composable
fun ExerciseFilterChips(filter: ExerciseFilter, onFilterChange: (ExerciseFilter) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        filter.group?.let { RemovableChip(it.title()) { onFilterChange(filter.withGroup(null)) } }
        filter.muscle?.let { RemovableChip(it.title()) { onFilterChange(filter.withMuscle(null)) } }
        filter.equipment?.let { RemovableChip(it.title()) { onFilterChange(filter.copy(equipment = null)) } }
        if (filter.onlyCustom) {
            RemovableChip(stringResource(R.string.exercises_filter_only_custom)) { onFilterChange(filter.copy(onlyCustom = false)) }
        }
        if (filter.onlyDone) {
            RemovableChip(stringResource(R.string.exercises_filter_only_done)) { onFilterChange(filter.copy(onlyDone = false)) }
        }
    }
}

@Composable
private fun RemovableChip(title: String, onRemove: () -> Unit) {
    val description = stringResource(R.string.exercises_filter_remove, title)
    InputChip(
        selected = true,
        onClick = onRemove,
        label = { Text(title) },
        trailingIcon = { Icon(Icons.Default.Close, contentDescription = null, Modifier.size(InputChipDefaults.IconSize)) },
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clearAndSetSemantics { contentDescription = description },
    )
}

/**
 * Shown over an empty catalog: no search results, or nothing passes the filter (iOS `CatalogEmptyState`).
 * Shows nothing when neither applies.
 */
@Composable
fun CatalogEmptyState(search: String, filter: ExerciseFilter, onResetFilter: () -> Unit, modifier: Modifier = Modifier) {
    when {
        search.isNotBlank() -> EmptyMessage(
            icon = { Icon(Icons.Default.Search, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
            title = stringResource(R.string.exercises_no_results),
            text = stringResource(R.string.exercises_no_results_hint),
            modifier = modifier,
        )
        filter.isActive -> EmptyMessage(
            icon = {
                Icon(Icons.Outlined.FilterAltOff, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            },
            title = stringResource(R.string.exercises_no_matching),
            text = null,
            modifier = modifier,
            action = { Button(onClick = onResetFilter) { Text(stringResource(R.string.exercises_reset_filter)) } },
        )
    }
}

@Composable
private fun EmptyMessage(
    icon: @Composable () -> Unit,
    title: String,
    text: String?,
    modifier: Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        icon()
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        if (text != null) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        action?.invoke()
    }
}

/** A group's header in the catalog list (iOS `Section(group.title)`). */
@Composable
fun CatalogSectionHeader(title: String, modifier: Modifier = Modifier) {
    Text(
        title,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 16.dp, bottom = 8.dp)
            .semantics { heading() },
    )
}

/** The name with its badges: "L+R" for an exercise by sides (SPEC D23), «custom» for one of the user's. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExerciseNameLine(exercise: ExerciseEntity, modifier: Modifier = Modifier) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.Center,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(exercise.name, style = MaterialTheme.typography.bodyLarge)
        if (exercise.bySide) BothSidesBadge()
        if (exercise.isCustom) CustomBadge()
    }
}

/** "L+R": a set counts for each side, volume ×2 (SPEC D23). */
@Composable
fun BothSidesBadge(modifier: Modifier = Modifier) {
    val spoken = stringResource(R.string.exercises_badge_both_sides_spoken)
    Badge(stringResource(R.string.exercises_badge_both_sides), modifier.clearAndSetSemantics { contentDescription = spoken })
}

/** «custom» next to a custom exercise's name (DESIGN V10). */
@Composable
fun CustomBadge(modifier: Modifier = Modifier) {
    Badge(stringResource(R.string.exercises_badge_custom), modifier)
}

@Composable
private fun Badge(text: String, modifier: Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f), CircleShape)
            .padding(PaddingValues(horizontal = 6.dp, vertical = 2.dp)),
    )
}

/**
 * Target muscles as chips right in the form, the primary group's first: a tap ticks or unticks one. Statistics
 * count sets by them (SPEC D9).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MuscleChips(selection: Set<Muscle>, primary: MuscleGroup, onToggle: (Muscle) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Muscle.ordered(Muscle.entries, primary).forEach { muscle ->
            val selected = muscle in selection
            FilterChip(
                selected = selected,
                onClick = { onToggle(muscle) },
                label = { Text(muscle.title()) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                ),
            )
        }
    }
}
