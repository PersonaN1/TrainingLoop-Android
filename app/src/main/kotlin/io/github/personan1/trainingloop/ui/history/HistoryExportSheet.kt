package io.github.personan1.trainingloop.ui.history

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.data.device
import io.github.personan1.trainingloop.ui.common.ExerciseLookup
import io.github.personan1.trainingloop.ui.common.integerText
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.components.GroupedRow
import io.github.personan1.trainingloop.ui.templates.shareText
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Which date field the date picker edits. */
private enum class DateField { From, To }

/**
 * "Export Workouts" (iOS `HistoryExportView`, SPEC D12): a period, how many workouts it holds, and Share, which
 * hands the text to the system share sheet. The text is made once per choice: a long History loads every set.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HistoryExportSheet(vm: HistoryViewModel, lookup: ExerciseLookup, unit: WeightUnit, onDismiss: () -> Unit) {
    val resources = uiResources()
    val context = LocalContext.current
    var period by rememberSaveable { mutableStateOf(ExportPeriod.Month) }
    var from by rememberSaveable { mutableStateOf(LocalDate.now().minusMonths(1)) }
    var to by rememberSaveable { mutableStateOf(LocalDate.now()) }
    var editing by rememberSaveable { mutableStateOf<DateField?>(null) }
    // The count comes first and quickly (iOS `chosen.count`); the text, null while being made, only holds Share.
    var count by remember { mutableStateOf<Int?>(null) }
    var text by remember { mutableStateOf<String?>(null) }
    val calendar = remember { CoreCalendar.device() }
    val interval = remember(period, from, to) { exportInterval(period, from, to, Instant.now(), calendar) }

    LaunchedEffect(interval) {
        count = null
        count = vm.exportCount(interval)
    }
    LaunchedEffect(interval, unit, lookup) {
        text = null
        val records = vm.exportRecords(interval)
        text = withContext(Dispatchers.Default) {
            if (records.isEmpty()) "" else HistoryTextExport(resources).period(records, lookup, unit, interval)
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.history_export),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Segmented(
                options = listOf(
                    ExportPeriod.Week to stringResource(R.string.history_week),
                    ExportPeriod.Month to stringResource(R.string.history_month),
                    ExportPeriod.Year to stringResource(R.string.history_year),
                    ExportPeriod.All to stringResource(R.string.history_all_time),
                    ExportPeriod.Dates to stringResource(R.string.history_dates),
                ),
                selected = period,
                onSelect = { period = it },
                label = stringResource(R.string.history_period),
            )
            Column {
                val rows = buildList<@Composable (Boolean, Boolean) -> Unit> {
                    if (period == ExportPeriod.Dates) {
                        add { first, last -> DateRow(stringResource(R.string.history_from), from, first, last) { editing = DateField.From } }
                        add { first, last -> DateRow(stringResource(R.string.history_to), to, first, last) { editing = DateField.To } }
                    } else if (interval != null) {
                        add { first, last ->
                            GroupedRow(first, last) {
                                LabeledValue(stringResource(R.string.history_period), HistoryFormat.exportPeriod(resources, interval, calendar.zone))
                            }
                        }
                    }
                    add { first, last ->
                        GroupedRow(first, last) {
                            LabeledValue(stringResource(R.string.history_workouts), count?.let(resources::integerText) ?: "")
                        }
                    }
                }
                rows.forEachIndexed { index, row -> row(index == 0, index == rows.lastIndex) }
                Text(
                    stringResource(R.string.history_export_footer),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
                )
            }
            val ready = text
            val empty = count == 0 || ready?.isEmpty() == true
            Button(
                onClick = { ready?.let { shareText(context, it) } },
                enabled = !ready.isNullOrEmpty(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                when {
                    empty -> Text(stringResource(R.string.history_export_empty))
                    ready == null -> CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    else -> {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(20.dp))
                        Text(
                            stringResource(R.string.history_share),
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
        }
    }

    editing?.let { field ->
        ExportDatePicker(
            initial = if (field == DateField.From) from else to,
            // From ≤ To, as the iOS pickers' ranges.
            min = if (field == DateField.To) from else null,
            max = if (field == DateField.From) to else null,
            onPick = { date -> if (field == DateField.From) from = date else to = date },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun DateRow(label: String, date: LocalDate, first: Boolean, last: Boolean, onClick: () -> Unit) {
    val resources = uiResources()
    GroupedRow(first, last) {
        LabeledValue(
            label,
            HistoryFormat.date(resources, date.atStartOfDay(ZoneOffset.UTC).toInstant(), ZoneOffset.UTC),
            modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
            valueColor = MaterialTheme.colorScheme.primary,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExportDatePicker(initial: LocalDate, min: LocalDate?, max: LocalDate?, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                val day = Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate()
                return (min == null || day >= min) && (max == null || day <= max)
            }
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                onDismiss()
            }) { Text(stringResource(R.string.action_done)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    ) { DatePicker(state = state) }
}
