package io.github.personan1.trainingloop.ui.templates

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.SetRanges
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.ui.common.integerText
import io.github.personan1.trainingloop.ui.common.locale
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.components.MinRowHeight
import io.github.personan1.trainingloop.ui.components.WheelPicker
import io.github.personan1.trainingloop.ui.components.singleLineKeyboardActions

/**
 * One planned set (iOS `SetSheet`, SPEC D4, D15): reps or time, and weight when the exercise is weighted. An empty
 * weight means "use the previous time's weight" (D4). A set done with both arms or legs can be split into L and R
 * (D23) when [bothSides]. [isDone] is a set of a finished workout (History's record editor). [onSave] gets null
 * for "Delete Set".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetSheet(
    number: Int,
    set: PlannedSet,
    measure: Measure,
    weighted: Boolean,
    lastWeightKnown: Boolean,
    unit: WeightUnit,
    canDelete: Boolean,
    onSave: (PlannedSet?) -> Unit,
    onDismiss: () -> Unit,
    isDone: Boolean = false,
    bothSides: Boolean = false,
) {
    val resources = uiResources()
    var draft by rememberSaveable(number, set, stateSaver = SetSheetDraftSaver) {
        mutableStateOf(SetSheetDraft.of(set, measure, weighted, isDone, bothSides, unit, resources.locale))
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            modifier = Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SheetHeader(
                title = stringResource(R.string.templates_set_number, number),
                doneEnabled = draft.isValid,
                onCancel = onDismiss,
                onDone = { onSave(draft.result(unit)) },
            )
            if (bothSides) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MinRowHeight + 4.dp)
                        .toggleable(value = draft.isSplit, role = Role.Switch, onValueChange = { draft = draft.copy(isSplit = it) }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.templates_split_sides), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(checked = draft.isSplit, onCheckedChange = null)
                }
            }
            if (draft.isSplit) {
                SideControls(draft, draft.left, stringResource(R.string.templates_left), unit, lastWeightKnown) {
                    draft = draft.copy(left = it)
                }
                SideControls(draft, draft.right, stringResource(R.string.templates_right), unit, lastWeightKnown) {
                    draft = draft.copy(right = it)
                }
            } else {
                SideControls(draft, draft.left, null, unit, lastWeightKnown) { draft = draft.copy(left = it) }
            }
            if (weighted && !isDone) {
                Text(
                    stringResource(R.string.templates_weight_footer),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (canDelete) {
                TextButton(onClick = { onSave(null) }, modifier = Modifier.padding(bottom = 16.dp)) {
                    Text(stringResource(R.string.templates_delete_set), color = MaterialTheme.colorScheme.error)
                }
            } else {
                Row(Modifier.padding(bottom = 16.dp)) {}
            }
        }
    }
}

private val SetSheetDraftSaver = listSaver<SetSheetDraft, Any>(
    save = { it.toSaveable() },
    restore = { SetSheetDraft.fromSaveable(it) },
)

@Composable
private fun SideControls(
    draft: SetSheetDraft,
    input: SideInput,
    header: String?,
    unit: WeightUnit,
    lastWeightKnown: Boolean,
    onChange: (SideInput) -> Unit,
) {
    val resources = uiResources()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (header != null) {
            Text(
                header,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (draft.hasReps) {
            val label = stringResource(R.string.templates_reps)
            val value = resources.integerText(input.reps)
            Row(modifier = Modifier.fillMaxWidth().heightIn(min = MinRowHeight), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    label,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f).semantics { contentDescription = "$label, $value" },
                )
                Text(
                    value,
                    style = MaterialTheme.typography.bodyLarge.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clearAndSetSemantics {},
                )
                IconButton(onClick = { onChange(input.withReps(input.reps - 1)) }, enabled = input.reps > SetRanges.reps.first) {
                    Icon(Icons.Default.Remove, contentDescription = stringResource(R.string.templates_decrease, label))
                }
                IconButton(onClick = { onChange(input.withReps(input.reps + 1)) }, enabled = input.reps < SetRanges.reps.last) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.templates_increase, label))
                }
            }
        }
        if (draft.hasTime) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                WheelPicker(
                    count = 60,
                    selectedIndex = input.minutes,
                    onSelected = { onChange(input.copy(minutes = it)) },
                    label = { resources.getString(R.string.templates_wheel_minutes, it) },
                    description = stringResource(R.string.templates_minutes),
                    modifier = Modifier.weight(1f),
                )
                WheelPicker(
                    count = 60,
                    selectedIndex = input.seconds,
                    onSelected = { onChange(input.copy(seconds = it)) },
                    label = { resources.getString(R.string.common_seconds, it) },
                    description = stringResource(R.string.templates_seconds),
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (draft.weighted) {
            val unitText = stringResource(if (unit == WeightUnit.Kg) R.string.templates_unit_kg else R.string.templates_unit_lb)
            OutlinedTextField(
                value = input.weightText,
                onValueChange = { if (SideInput.acceptsWeightText(it)) onChange(input.copy(weightText = it)) },
                label = { Text(stringResource(R.string.templates_weight)) },
                placeholder = if (lastWeightKnown) ({ Text(stringResource(R.string.templates_last_weight)) }) else null,
                suffix = { Text(unitText) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                keyboardActions = singleLineKeyboardActions(),
                textStyle = MaterialTheme.typography.bodyLarge.tabular(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** iOS `DurationSheet.Style`: minutes and seconds for rest and timed sets, hours and minutes for a workout's length. */
enum class DurationStyle(val large: Int) {
    MinutesSeconds(60),
    HoursMinutes(3600),
    ;

    /** Seconds in one step of the right wheel. */
    val small: Int get() = large / 60
}

/**
 * Two wheels (iOS `DurationSheet`, DESIGN V6): minutes and seconds for rest, hours and minutes for a workout's
 * length (SPEC D19). Done is off while the total is outside [range].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DurationSheet(
    title: String,
    seconds: Int,
    range: IntRange,
    onSave: (Int) -> Unit,
    onDismiss: () -> Unit,
    style: DurationStyle = DurationStyle.MinutesSeconds,
) {
    val resources = uiResources()
    var large by rememberSaveable(seconds) { mutableIntStateOf(seconds / style.large) }
    var small by rememberSaveable(seconds) { mutableIntStateOf(seconds % style.large / style.small) }
    val total = large * style.large + small * style.small
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            SheetHeader(
                title = title,
                doneEnabled = total in range,
                onCancel = onDismiss,
                onDone = { onSave(total.coerceIn(range)) },
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                when (style) {
                    DurationStyle.MinutesSeconds -> {
                        WheelPicker(
                            count = range.last / 60 + 1,
                            selectedIndex = large.coerceAtMost(range.last / 60),
                            onSelected = { large = it },
                            label = { resources.getString(R.string.templates_wheel_minutes, it) },
                            description = stringResource(R.string.templates_minutes),
                            modifier = Modifier.weight(1f),
                        )
                        WheelPicker(
                            count = 60,
                            selectedIndex = small,
                            onSelected = { small = it },
                            label = { resources.getString(R.string.common_seconds, it) },
                            description = stringResource(R.string.templates_seconds),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    DurationStyle.HoursMinutes -> {
                        WheelPicker(
                            count = range.last / 3600 + 1,
                            selectedIndex = large.coerceAtMost(range.last / 3600),
                            onSelected = { large = it },
                            label = { resources.getString(R.string.templates_wheel_hours, it) },
                            description = stringResource(R.string.templates_hours),
                            modifier = Modifier.weight(1f),
                        )
                        WheelPicker(
                            count = 60,
                            selectedIndex = small,
                            onSelected = { small = it },
                            label = { resources.getString(R.string.templates_wheel_minutes, it) },
                            description = stringResource(R.string.templates_minutes),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

/** Cancel / title / Done, as the iOS sheets' navigation bar. */
@Composable
private fun SheetHeader(title: String, doneEnabled: Boolean, onCancel: () -> Unit, onDone: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onDone, enabled = doneEnabled) {
            Text(stringResource(R.string.action_done), fontWeight = FontWeight.SemiBold)
        }
    }
}
