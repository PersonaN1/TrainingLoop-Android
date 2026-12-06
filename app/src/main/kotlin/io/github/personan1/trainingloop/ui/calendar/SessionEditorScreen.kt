package io.github.personan1.trainingloop.ui.calendar

import androidx.compose.foundation.background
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.Schedule
import io.github.personan1.trainingloop.data.device
import io.github.personan1.trainingloop.ui.common.appViewModel
import io.github.personan1.trainingloop.ui.common.integerText
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.components.GroupedRow
import io.github.personan1.trainingloop.ui.components.MinRowHeight
import java.time.DayOfWeek

/**
 * "New Session" (iOS `SessionEditorView`, DESIGN V16): ✕ / New Session / Add. Template or a name, date, optional
 * time, repeat on weekdays for 1–12 weeks. [day] is the day selected in the Calendar. [onClose] goes back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionEditorScreen(day: CalendarDay, onClose: () -> Unit) {
    val vm = appViewModel(key = "session-editor-${day.key}") { c -> SessionEditorViewModel(day, c.templates, c.sessions) }
    val state by vm.state.collectAsStateWithLifecycle()
    val currentOnClose by rememberUpdatedState(onClose)
    LaunchedEffect(vm) { vm.closeEvents.collect { currentOnClose() } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.calendar_new_session), maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_cancel))
                    }
                },
                actions = {
                    TextButton(onClick = vm::save, enabled = state.canAdd) {
                        Text(stringResource(R.string.calendar_add), fontWeight = FontWeight.SemiBold)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (!state.loaded) {
            Box(Modifier.fillMaxSize().padding(padding))
        } else {
            EditorForm(state, vm, padding)
        }
    }

    if (state.limitReached) {
        AlertDialog(
            onDismissRequest = vm::dismissLimit,
            title = { Text(stringResource(R.string.calendar_limit_title)) },
            text = { Text(stringResource(R.string.calendar_limit_message, Schedule.maxSessions)) },
            confirmButton = { TextButton(onClick = vm::dismissLimit) { Text(stringResource(R.string.action_ok)) } },
        )
    }
    state.countCandidate?.let { candidate ->
        AlertDialog(
            onDismissRequest = vm::notNow,
            title = { Text(stringResource(R.string.calendar_count_title)) },
            text = { Text(stringResource(R.string.calendar_count_message, candidate.workoutName)) },
            confirmButton = { TextButton(onClick = vm::count) { Text(stringResource(R.string.calendar_count)) } },
            dismissButton = { TextButton(onClick = vm::notNow) { Text(stringResource(R.string.calendar_not_now)) } },
        )
    }
}

@Composable
private fun EditorForm(state: SessionEditorState, vm: SessionEditorViewModel, padding: PaddingValues) {
    val resources = uiResources()
    val draft = state.draft
    val calendar = CoreCalendar.device()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = padding.calculateTopPadding() + 8.dp,
            bottom = padding.calculateBottomPadding() + 24.dp,
        ),
    ) {
        item(key = "template") {
            GroupedRow(first = true, last = draft.templateId != null) {
                TemplateRow(draft.templateId, state.templates, vm::setTemplate)
            }
        }
        if (draft.templateId == null) {
            item(key = "name") { GroupedRow(first = false, last = true) { NameField(draft.name, vm::setName) } }
            item(key = "name-footer") { SectionFooter(stringResource(R.string.calendar_without_template_footer)) }
        }
        item(key = "date") {
            Column(Modifier.padding(top = 20.dp)) {
                GroupedRow(first = true, last = false) { DateRow(draft.day, vm::setDay, calendar) }
            }
        }
        item(key = "time") {
            GroupedRow(first = false, last = !draft.hasTime) {
                SwitchRow(stringResource(R.string.calendar_time), draft.hasTime, vm::setHasTime)
            }
        }
        if (draft.hasTime) {
            item(key = "start-time") { GroupedRow(first = false, last = true) { TimeRow(draft.minuteOfDay, vm::setMinute) } }
        }
        item(key = "repeat-header") { SectionHeader(stringResource(R.string.calendar_repeat)) }
        item(key = "weekdays") {
            GroupedRow(first = true, last = draft.weekdays.isEmpty()) {
                WeekdayChips(draft.weekdays, calendar, vm::toggleWeekday)
            }
        }
        if (draft.weekdays.isNotEmpty()) {
            item(key = "weeks") { GroupedRow(first = false, last = true) { WeeksStepper(draft.weeks, vm::setWeeks) } }
            state.plannedDays.lastOrNull()?.let { last ->
                item(key = "repeat-footer") {
                    SectionFooter(
                        stringResource(
                            R.string.calendar_repeat_footer,
                            state.plannedDays.size,
                            CalendarFormat.day(resources, last, calendar),
                        ),
                    )
                }
            }
        }
    }
}

/** Mo … Su as toggles, starting on the locale's first weekday. */
@Composable
private fun WeekdayChips(selection: Set<DayOfWeek>, calendar: CoreCalendar, onToggle: (DayOfWeek) -> Unit) {
    val resources = uiResources()
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (weekday in calendar.orderedWeekdays()) {
            val isOn = weekday in selection
            val fullName = CalendarFormat.fullWeekday(resources, weekday)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 34.dp)
                    .clip(CircleShape)
                    .background(if (isOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                    .toggleable(value = isOn, role = Role.Checkbox) { onToggle(weekday) }
                    .heightIn(min = MinRowHeight - 10.dp)
                    .semantics { contentDescription = fullName },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    CalendarFormat.shortWeekday(resources, weekday),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isOn) Color.White else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }
    }
}

/** "Weeks   4  − +" (iOS Stepper 1…12). */
@Composable
private fun WeeksStepper(weeks: Int, onChange: (Int) -> Unit) {
    val resources = uiResources()
    val label = stringResource(R.string.calendar_weeks)
    val value = resources.integerText(weeks)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MinRowHeight)
            .padding(start = 16.dp, end = 4.dp)
            .semantics(mergeDescendants = true) { stateDescription = value },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        IconButton(onClick = { onChange(weeks - 1) }, enabled = weeks > 1) {
            Icon(Icons.Default.Remove, contentDescription = stringResource(R.string.templates_decrease, label))
        }
        IconButton(onClick = { onChange(weeks + 1) }, enabled = weeks < Schedule.maxRepeatWeeks) {
            Icon(Icons.Default.Add, contentDescription = stringResource(R.string.templates_increase, label))
        }
    }
}
