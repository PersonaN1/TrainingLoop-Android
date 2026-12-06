package io.github.personan1.trainingloop.ui.calendar

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.data.device
import io.github.personan1.trainingloop.ui.common.appViewModel
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.components.GroupedRow
import io.github.personan1.trainingloop.ui.components.MinRowHeight
import io.github.personan1.trainingloop.ui.components.TitledScreenScaffold
import io.github.personan1.trainingloop.ui.components.TrainingLoopCard
import io.github.personan1.trainingloop.ui.navigation.AppNavigator
import io.github.personan1.trainingloop.tips.Tip
import io.github.personan1.trainingloop.ui.tips.TipCard
import io.github.personan1.trainingloop.ui.tips.rememberTips
import java.util.UUID
import kotlin.math.abs

/**
 * A day to show in the Calendar tab, set from outside it (iOS `AppRouter.calendarDay`): History's session line and
 * the week on Workouts. The root keeps one, sets [day] and opens the tab; the Calendar takes it and clears it.
 */
@Stable
class CalendarDayRequest {
    var day: CalendarDay? by mutableStateOf(null)

    fun show(day: CalendarDay) {
        this.day = day
    }
}

/**
 * The Calendar tab (iOS `CalendarView`, SPEC D26, DESIGN V16): the month with one dot per day, the selected day's
 * sessions and workouts below. "Today" and "+" sit in the top bar. [onOpenSession] pushes a session, [onNewSession]
 * opens "New Session" for the selected day; a workout row opens its record through [navigator]. [dayRequest] brings
 * a day from another tab. The D25 legend tip ("Dots show how a day went", iOS `CalendarLegendTip`) sits under the
 * month; tapping ⓘ (the tip's action) closes it.
 */
@Composable
fun CalendarScreen(
    navigator: AppNavigator,
    onOpenSession: (UUID) -> Unit,
    onNewSession: (CalendarDay) -> Unit,
    dayRequest: CalendarDayRequest? = null,
) {
    val tips = rememberTips()
    val vm = appViewModel(key = "calendar") { c -> CalendarViewModel(ScheduleStore(c.database), dayChanges = c.dayClock.day) }
    val state by vm.state.collectAsStateWithLifecycle()
    val starter = rememberSessionStarter()
    var showsLegend by rememberSaveable { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
    val requested = dayRequest?.day
    LaunchedEffect(requested) {
        if (requested != null) {
            vm.show(requested)
            dayRequest.day = null
        }
    }

    TitledScreenScaffold(
        title = stringResource(R.string.tab_calendar),
        largeTitle = true,
        actions = {
            TextButton(onClick = vm::showToday, enabled = state.canShowToday) { Text(stringResource(R.string.calendar_today)) }
            IconButton(onClick = { onNewSession(state.selected) }) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.calendar_new_session))
            }
        },
    ) { padding ->
        val snapshot = state.snapshot
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
        ) {
            item(key = "month") {
                TrainingLoopCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                        MonthHeader(
                            month = state.month,
                            onPrevious = { vm.changeMonth(-1) },
                            onNext = { vm.changeMonth(1) },
                            onLegend = {
                                tips.dismiss(Tip.CalendarLegend)
                                showsLegend = true
                            },
                        )
                        MonthGrid(
                            month = state.month,
                            selected = state.selected,
                            snapshot = snapshot,
                            onSelect = vm::select,
                            onSwipe = vm::changeMonth,
                        )
                    }
                }
            }
            tips.visible(Tip.CalendarLegend)?.let { tip ->
                item(key = "tip") { TipCard(tip, onClose = { tips.dismiss(tip) }, modifier = Modifier.padding(top = 16.dp)) }
            }
            if (snapshot != null) daySection(state.selected, snapshot, onOpenSession, navigator, starter, onNewSession)
        }
    }

    if (showsLegend) LegendSheet(onDismiss = { showsLegend = false })
}

/** ‹  December 2026 ⓘ  › */
@Composable
private fun MonthHeader(month: CalendarDay, onPrevious: () -> Unit, onNext: () -> Unit, onLegend: () -> Unit) {
    val resources = uiResources()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPrevious) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = stringResource(R.string.calendar_previous_month),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Text(
                CalendarFormat.month(resources, month),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() },
            )
            IconButton(onClick = onLegend, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.Outlined.Info,
                    contentDescription = stringResource(R.string.calendar_legend_open),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        IconButton(onClick = onNext) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = stringResource(R.string.calendar_next_month),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** Weeks of a month, a dot under each day; the selected day filled, today in the accent (DESIGN V9, V16). */
@Composable
private fun MonthGrid(
    month: CalendarDay,
    selected: CalendarDay,
    snapshot: ScheduleSnapshot?,
    onSelect: (CalendarDay) -> Unit,
    onSwipe: (Int) -> Unit,
) {
    val resources = uiResources()
    val calendar = snapshot?.calendar ?: CoreCalendar.device()
    val cells = monthCells(month, calendar)
    val threshold = with(LocalDensity.current) { 30.dp.toPx() }
    val currentOnSwipe by rememberUpdatedState(onSwipe)
    Column(
        modifier = Modifier.pointerInput(threshold) {
            var total = 0f
            detectHorizontalDragGestures(
                onDragStart = { total = 0f },
                onDragEnd = { if (abs(total) > threshold) currentOnSwipe(if (total < 0) 1 else -1) },
            ) { _, amount -> total += amount }
        },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.clearAndSetSemantics {}) {
            for (symbol in CalendarFormat.weekdaySymbols(resources, calendar)) {
                Text(
                    symbol,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        for (week in cells.chunked(7)) {
            Row {
                for (index in 0 until 7) {
                    val day = week.getOrNull(index)
                    if (day != null) {
                        DayCell(
                            day = day,
                            isSelected = day == selected,
                            isToday = day == snapshot?.today,
                            mark = snapshot?.mark(day),
                            onClick = { onSelect(day) },
                            modifier = Modifier.weight(1f),
                            calendar = calendar,
                        )
                    } else {
                        Box(Modifier.weight(1f).heightIn(min = 44.dp))
                    }
                }
            }
        }
    }
}

/** The selected day: its sessions, then its other workouts, "Add Session" last. */
private fun androidx.compose.foundation.lazy.LazyListScope.daySection(
    selected: CalendarDay,
    snapshot: ScheduleSnapshot,
    onOpenSession: (UUID) -> Unit,
    navigator: AppNavigator,
    starter: SessionStarter,
    onNewSession: (CalendarDay) -> Unit,
) {
    val sessions = snapshot.sessions(selected)
    val workouts = snapshot.otherWorkouts(selected)
    val empty = sessions.isEmpty() && workouts.isEmpty()
    item(key = "header") {
        val resources = uiResources()
        SectionHeader(CalendarFormat.header(resources, selected, snapshot.calendar))
    }
    itemsIndexed(sessions, key = { _, it -> "s-${it.id}" }) { index, session ->
        GroupedRow(first = index == 0, last = false) {
            SessionRow(
                session = session,
                snapshot = snapshot,
                onOpen = { onOpenSession(session.id) },
                onStart = { starter.start(session, snapshot.title(session)) },
            )
        }
    }
    itemsIndexed(workouts, key = { _, it -> "w-${it.id}" }) { index, workout ->
        GroupedRow(first = sessions.isEmpty() && index == 0, last = false) {
            DayWorkoutRow(workout, snapshot, onOpen = { navigator.openWorkoutRecord(workout.id) })
        }
    }
    if (empty) {
        item(key = "empty") {
            GroupedRow(first = true, last = false) {
                Text(
                    stringResource(if (selected < snapshot.today) R.string.calendar_no_workouts_day else R.string.calendar_nothing_planned),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().heightIn(min = MinRowHeight).padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }
    }
    item(key = "add") {
        GroupedRow(first = false, last = true) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { onNewSession(selected) }
                    .heightIn(min = MinRowHeight)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.calendar_add_session), color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** ⓘ: "Dots in the Calendar" as a half-height sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LegendSheet(onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(start = 24.dp, end = 12.dp, bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.calendar_legend_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.calendar_close))
                }
            }
            CalendarLegendContent(Modifier.padding(top = 8.dp, end = 12.dp))
        }
    }
}
