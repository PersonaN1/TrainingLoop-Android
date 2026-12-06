package io.github.personan1.trainingloop.ui.calendar

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.data.TemplateEntity
import io.github.personan1.trainingloop.data.device
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.components.MinRowHeight
import io.github.personan1.trainingloop.ui.components.SingleLineKeyboardOptions
import io.github.personan1.trainingloop.ui.components.singleLineKeyboardActions
import io.github.personan1.trainingloop.ui.history.HistoryFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

// Rows shared by the session screen and "New Session" (iOS DatePicker, Toggle, TemplatePicker in a Form).

/** "Label        value" row that opens a picker. */
@Composable
internal fun ValueRow(label: String, value: String, onClick: () -> Unit, valueColor: Color = MaterialTheme.colorScheme.primary) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = MinRowHeight)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyLarge, color = valueColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A row with a switch; the whole row toggles (one TalkBack element). */
@Composable
internal fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = MinRowHeight)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** The name of a session without a template. */
@Composable
internal fun NameField(value: String, onChange: (String) -> Unit, enabled: Boolean = true) {
    TextField(
        value = value,
        onValueChange = onChange,
        enabled = enabled,
        placeholder = { Text(stringResource(R.string.calendar_name)) },
        label = null,
        singleLine = true,
        keyboardOptions = SingleLineKeyboardOptions,
        keyboardActions = singleLineKeyboardActions(),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            disabledContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** The date row: today's style ("Fri, 11 Dec"), a date picker on tap. */
@Composable
internal fun DateRow(day: CalendarDay, onPick: (CalendarDay) -> Unit, calendar: CoreCalendar = CoreCalendar.device()) {
    val resources = uiResources()
    var picking by rememberSaveable { mutableStateOf(false) }
    ValueRow(
        label = stringResource(R.string.calendar_date),
        value = HistoryFormat.date(resources, day.date(calendar), calendar.zone),
        onClick = { picking = true },
    )
    if (picking) {
        DayPickerDialog(day, onPick = { picking = false; onPick(it) }, onDismiss = { picking = false })
    }
}

/** "Start Time  18:00", a time picker on tap. */
@Composable
internal fun TimeRow(minuteOfDay: Int, onPick: (Int) -> Unit) {
    val resources = uiResources()
    var picking by rememberSaveable { mutableStateOf(false) }
    ValueRow(
        label = stringResource(R.string.calendar_start_time),
        value = CalendarFormat.time(resources, minuteOfDay, is24HourClock()),
        onClick = { picking = true },
    )
    if (picking) {
        MinutePickerDialog(minuteOfDay, onPick = { picking = false; onPick(it) }, onDismiss = { picking = false })
    }
}

/** "Template  Push" opening the list: "No Template", a deleted one the session still remembers, then the templates. */
@Composable
internal fun TemplateRow(templateId: UUID?, templates: List<TemplateEntity>, onPick: (UUID?) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val deleted = templateId != null && templates.none { it.id == templateId }
    val value = when {
        templateId == null -> stringResource(R.string.calendar_no_template)
        deleted -> stringResource(R.string.calendar_template_deleted)
        else -> templates.first { it.id == templateId }.name
    }
    ValueRow(label = stringResource(R.string.calendar_template), value = value, onClick = { picking = true })
    if (picking) {
        TemplatePickerSheet(
            templateId = templateId,
            templates = templates,
            showsDeleted = deleted,
            onPick = { id ->
                picking = false
                if (id != templateId) onPick(id)
            },
            onDismiss = { picking = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TemplatePickerSheet(
    templateId: UUID?,
    templates: List<TemplateEntity>,
    showsDeleted: Boolean,
    onPick: (UUID?) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text(
            stringResource(R.string.calendar_template),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() },
        )
        LazyColumn(Modifier.navigationBarsPadding()) {
            item(key = "none") { PickerOption(stringResource(R.string.calendar_no_template), templateId == null) { onPick(null) } }
            if (showsDeleted && templateId != null) {
                item(key = "deleted") { PickerOption(stringResource(R.string.calendar_template_deleted), true) { onPick(templateId) } }
            }
            items(templates, key = { it.id }) { template ->
                PickerOption(template.name, template.id == templateId) { onPick(template.id) }
            }
        }
    }
}

@Composable
private fun PickerOption(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = MinRowHeight)
            .padding(horizontal = 24.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(text, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPickerDialog(initial: CalendarDay, onPick: (CalendarDay) -> Unit, onDismiss: () -> Unit) {
    // The Material picker works in UTC milliseconds.
    val state = rememberDatePickerState(
        initialSelectedDateMillis = LocalDate.of(initial.year, initial.month, initial.day)
            .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val millis = state.selectedDateMillis ?: return@TextButton onDismiss()
                val date = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                onPick(CalendarDay(date.year, date.monthValue, date.dayOfMonth))
            }) { Text(stringResource(R.string.action_done)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    ) {
        DatePicker(state = state)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MinutePickerDialog(initial: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(
        initialHour = initial / 60 % 24,
        initialMinute = initial % 60,
        is24Hour = is24HourClock(),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.calendar_start_time)) },
        text = { Column { TimePicker(state = state) } },
        confirmButton = {
            TextButton(onClick = { onPick(state.hour * 60 + state.minute) }) { Text(stringResource(R.string.action_done)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** The system 12/24-hour switch: one source for the time rows, the day-list subtitle and the picker. */
@Composable
internal fun is24HourClock(): Boolean = android.text.format.DateFormat.is24HourFormat(LocalContext.current)
