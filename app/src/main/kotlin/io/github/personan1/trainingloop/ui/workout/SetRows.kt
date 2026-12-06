package io.github.personan1.trainingloop.ui.workout

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.ActiveWorkout
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.SetRanges
import io.github.personan1.trainingloop.core.WeightInput
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.ui.common.integerText
import io.github.personan1.trainingloop.ui.common.locale
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.components.singleLineKeyboardActions
import io.github.personan1.trainingloop.ui.templates.SideInput
import io.github.personan1.trainingloop.ui.templates.tabular
import io.github.personan1.trainingloop.workout.WorkoutController
import java.util.Locale

private val NumberWidth = 34.dp
private val CheckWidth = 40.dp

/** Width of one value field: three fields in a row (D27) are narrower. */
private fun fieldWidth(measure: Measure, weighted: Boolean): Dp = if (WorkoutFormat.isNarrow(measure, weighted)) 54.dp else 64.dp

/** Column captions over the set rows (D7): # · Last Time · kg · Reps · Sec. */
@Composable
fun SetColumnsHeader(measure: Measure, weighted: Boolean, bothSides: Boolean, unit: WeightUnit, modifier: Modifier = Modifier) {
    val width = fieldWidth(measure, weighted)
    val style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    @Composable
    fun Caption(text: String, modifier: Modifier, align: TextAlign = TextAlign.Center) = Text(
        text.uppercase(uiResources().locale),
        style = style,
        color = color,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        textAlign = align,
        modifier = modifier,
    )
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Caption(stringResource(R.string.workout_column_number), Modifier.width(NumberWidth), TextAlign.Start)
        Caption(
            stringResource(if (WorkoutFormat.isNarrow(measure, weighted)) R.string.workout_column_before else R.string.workout_column_last_time),
            Modifier.weight(1f),
            TextAlign.Start,
        )
        if (weighted) {
            val res = when {
                unit == WeightUnit.Kg && bothSides -> R.string.workout_column_kg_both
                unit == WeightUnit.Kg -> R.string.workout_column_kg
                bothSides -> R.string.workout_column_lb_both
                else -> R.string.workout_column_lb
            }
            Caption(stringResource(res), Modifier.width(width))
        }
        if (measure.recordsReps) Caption(stringResource(R.string.workout_column_reps), Modifier.width(width))
        if (measure.recordsSeconds) Caption(stringResource(R.string.workout_column_seconds), Modifier.width(width))
        Spacer(Modifier.width(CheckWidth))
    }
}

/**
 * № · last time · weight · reps or seconds · tick (iOS `SetRowView`, D7). Suggested values show in grey and a tick
 * takes them. A split set has a line for each side, L and R, and one tick for both (D23). A set with a set timer
 * has ▶ instead of the tick; a long press on it ticks without the timer (D27). A long press on the row (the iOS
 * swipes) offers "Split into L and R" and Delete, also as TalkBack actions.
 */
@Composable
fun SetRow(
    number: Int,
    row: ActiveWorkout.SetRow,
    measure: Measure,
    weighted: Boolean,
    unit: WeightUnit,
    isNext: Boolean,
    isRecord: Boolean,
    timerRunning: Boolean,
    controller: WorkoutController,
    modifier: Modifier = Modifier,
    /** The set is being split (not joined): the split tip is done (D23). */
    onSplit: () -> Unit = {},
) {
    val resources = uiResources()
    var menuOpen by rememberSaveable(row.id) { mutableStateOf(false) }
    val delete = stringResource(R.string.action_delete)
    val splitText = stringResource(if (row.isSplit) R.string.workout_join_sides else R.string.workout_split_sides)
    val toggleSplit = {
        if (!row.isSplit) onSplit()
        controller.setSplit(row.id, !row.isSplit)
    }
    val remove = { controller.removeSet(row.id) }
    Box(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (isNext) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else androidx.compose.ui.graphics.Color.Transparent)
                .pointerInput(row.id) { detectTapGestures(onLongPress = { menuOpen = true }) }
                .semantics {
                    customActions = buildList {
                        if (row.bySide) add(CustomAccessibilityAction(splitText) { toggleSplit(); true })
                        add(CustomAccessibilityAction(delete) { remove(); true })
                    }
                }
                .heightIn(min = 52.dp)
                .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.width(NumberWidth), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    resources.integerText(number),
                    style = MaterialTheme.typography.bodyLarge.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (isRecord) {
                    Icon(
                        Icons.Filled.EmojiEvents,
                        contentDescription = stringResource(R.string.workout_record),
                        tint = WorkoutColors.Record,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (row.isSplit) {
                    SetLineRow(row, SetSide.Left, measure, weighted, unit, controller)
                    SetLineRow(row, SetSide.Right, measure, weighted, unit, controller)
                } else {
                    SetLineRow(row, SetSide.Whole, measure, weighted, unit, controller)
                }
            }
            val canTick = row.canTick(measure)
            if (measure.hasSetTimer && !row.isDone) {
                TimerButton(row, canTick, timerRunning, controller)
            } else {
                IconButton(onClick = { controller.toggle(row.id) }, enabled = canTick, modifier = Modifier.size(CheckWidth)) {
                    Icon(
                        if (row.isDone) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                        contentDescription = stringResource(if (row.isDone) R.string.workout_done else R.string.workout_mark_done),
                        tint = if (row.isDone) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            if (row.bySide) {
                DropdownMenuItem(text = { Text(splitText) }, onClick = { menuOpen = false; toggleSplit() })
            }
            DropdownMenuItem(
                text = { Text(delete, color = MaterialTheme.colorScheme.error) },
                onClick = { menuOpen = false; remove() },
            )
        }
    }
}

/** ▶ starts the set timer, ■ stops the one running here; a long press ticks without it (D27). */
@Composable
private fun TimerButton(row: ActiveWorkout.SetRow, canTick: Boolean, running: Boolean, controller: WorkoutController) {
    val markDone = stringResource(R.string.workout_mark_done)
    val label = stringResource(if (running) R.string.workout_stop else R.string.workout_start_set_timer)
    val action = { if (running) controller.stopSetTimer() else controller.startSetTimer(row.id) }
    val tick = if (canTick && !running) ({ controller.toggle(row.id) }) else null
    Box(
        modifier = Modifier
            .size(CheckWidth)
            .combinedClickable(
                role = Role.Button,
                onClick = action,
                onLongClick = tick,
                onLongClickLabel = if (tick != null) markDone else null,
            )
            .semantics {
                contentDescription = label
                if (tick != null) customActions = listOf(CustomAccessibilityAction(markDone) { tick(); true })
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (running) Icons.Filled.StopCircle else Icons.Filled.PlayCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(30.dp),
        )
    }
}

/** One line of a set: the side, last time, and the value fields. */
@Composable
private fun SetLineRow(
    row: ActiveWorkout.SetRow,
    side: SetSide,
    measure: Measure,
    weighted: Boolean,
    unit: WeightUnit,
    controller: WorkoutController,
) {
    val resources = uiResources()
    val suggested = WorkoutFormat.values(row.suggested, side)
    val entered = WorkoutFormat.entered(row, side)
    val width = fieldWidth(measure, weighted)
    val update = { change: (PlannedSet) -> PlannedSet ->
        controller.updateEntered(row.id) { WorkoutFormat.updateEntered(it, side, change) }
    }
    val sideLabel = when (side) {
        SetSide.Whole -> null
        SetSide.Left -> stringResource(R.string.workout_side_left)
        SetSide.Right -> stringResource(R.string.workout_side_right)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (side != SetSide.Whole) {
                Text(
                    stringResource(if (side == SetSide.Left) R.string.workout_side_l else R.string.workout_side_r),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clearAndSetSemantics { contentDescription = sideLabel.orEmpty() },
                )
            }
            Text(
                WorkoutFormat.lastTime(resources, row, side, weighted, unit),
                style = MaterialTheme.typography.bodyMedium.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (WorkoutFormat.isNarrow(measure, weighted)) 2 else 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val label = { res: Int -> listOfNotNull(sideLabel, resources.getString(res)).joinToString(", ") }
        if (weighted) {
            WeightField(
                kilograms = entered.weightKg,
                placeholder = suggested.weightKg?.let { WorkoutFormat.weight(resources, it, unit) } ?: "–",
                label = label(R.string.workout_field_weight),
                unit = unit,
                width = width,
                onChange = { kg -> update { it.copy(weightKg = kg) } },
            )
        }
        if (measure.recordsReps) {
            IntField(
                value = entered.reps,
                placeholder = suggested.reps?.let(resources::integerText) ?: "–",
                label = label(R.string.workout_field_reps),
                range = SetRanges.reps,
                width = width,
                onChange = { reps -> update { it.copy(reps = reps) } },
            )
        }
        if (measure.recordsSeconds) {
            IntField(
                value = entered.seconds,
                placeholder = suggested.seconds?.let(resources::integerText) ?: "–",
                label = label(R.string.workout_field_seconds),
                range = SetRanges.seconds,
                width = width,
                onChange = { seconds -> update { it.copy(seconds = seconds) } },
            )
        }
    }
}

/** Whole numbers, clamped to [range]; empty is "not typed" (the suggestion shows). */
@Composable
private fun IntField(value: Int?, placeholder: String, label: String, range: IntRange, width: Dp, onChange: (Int?) -> Unit) {
    val parse = { text: String -> text.toIntOrNull()?.coerceIn(range) }
    ValueField(
        external = value?.toString().orEmpty(),
        placeholder = placeholder,
        label = label,
        keyboardType = KeyboardType.Number,
        width = width,
        filter = { text -> text.filter(Char::isDigit).take(range.last.toString().length) },
        same = { a, b -> parse(a) == parse(b) },
        onChange = { onChange(parse(it)) },
    )
}

/** A weight in the chosen unit; "," and "." both work as the decimal separator. */
@Composable
private fun WeightField(kilograms: Double?, placeholder: String, label: String, unit: WeightUnit, width: Dp, onChange: (Double?) -> Unit) {
    val locale = uiResources().locale
    val external = remember(kilograms, unit, locale) { weightFieldText(kilograms, unit, locale) }
    val parse = { text: String -> WeightInput.kilograms(text, unit) }
    ValueField(
        external = external,
        placeholder = placeholder,
        label = label,
        keyboardType = KeyboardType.Decimal,
        width = width,
        filter = { text -> text.filter { it.isDigit() || it == ',' || it == '.' }.take(7) },
        same = { a, b -> parse(a) == parse(b) },
        onChange = { onChange(parse(it)) },
    )
}

/**
 * The stored weight as its field shows it: in [unit], rounded as stored, with [locale]'s decimal separator
 * ("22,5" in Russian); empty when nothing is entered.
 */
internal fun weightFieldText(kilograms: Double?, unit: WeightUnit, locale: Locale): String =
    kilograms?.let { SideInput.weightFieldText(it, unit, locale) }.orEmpty()

/**
 * What a value field shows: while [focused], what is being typed ("62,") unless it means another value than the
 * stored [external] (a tick, a split, the set timer changed it); once editing ends, [external] itself: the stored
 * value, clamped, rounded and formatted for the locale, as iOS `TextField(value:format:)` shows it on commit.
 */
internal fun valueFieldText(typed: String, external: String, focused: Boolean, same: (String, String) -> Boolean): String =
    if (focused && same(typed, external)) typed else external

/**
 * A grey rounded value field (iOS `.field(width:)`): keeps what is being typed while the stored value follows, and
 * shows the stored value once it loses focus or Done is pressed ([valueFieldText]).
 */
@Composable
private fun ValueField(
    external: String,
    placeholder: String,
    label: String,
    keyboardType: KeyboardType,
    width: Dp,
    filter: (String) -> String,
    same: (String, String) -> Boolean,
    onChange: (String) -> Unit,
) {
    var text by remember { mutableStateOf(external) }
    var focused by remember { mutableStateOf(false) }
    // Again when the stored value arrives after focus is gone: the last keystroke's value may land a frame later.
    LaunchedEffect(external, focused) { text = valueFieldText(text, external, focused, same) }
    val style = MaterialTheme.typography.bodyLarge.tabular().copy(
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurface,
    )
    BasicTextField(
        value = text,
        onValueChange = {
            val filtered = filter(it)
            text = filtered
            onChange(filtered)
        },
        modifier = Modifier
            .width(width)
            .onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = label },
        textStyle = style,
        singleLine = true,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
        keyboardActions = singleLineKeyboardActions(),
        decorationBox = { inner ->
            Box(
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (text.isEmpty()) {
                    Text(placeholder, style = style.copy(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)), maxLines = 1)
                }
                inner()
            }
        },
    )
}
