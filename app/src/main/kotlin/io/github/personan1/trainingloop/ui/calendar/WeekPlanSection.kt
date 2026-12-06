package io.github.personan1.trainingloop.ui.calendar

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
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
import io.github.personan1.trainingloop.ui.components.TrainingLoopCard
import kotlin.math.abs

/**
 * Top of Workouts (iOS `WeekPlanSection`, DESIGN V16): this week with a dot per day, swiped by weeks; the month and
 * "Calendar" above it. Only the dots: a tap on a day calls [onShowDay], which opens that day in the Calendar tab.
 * Shown while Settings → "Calendar on Workouts" is on (`AppSettingsValues.showWeekOnWorkouts`).
 */
@Composable
fun WeekPlanSection(onShowDay: (CalendarDay) -> Unit, modifier: Modifier = Modifier) {
    val vm = appViewModel(key = "week-plan") { c -> WeekPlanViewModel(ScheduleStore(c.database), dayChanges = c.dayClock.day) }
    val state by vm.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
    WeekPlanContent(state, onShowDay, onNextWeek = vm::nextWeek, onPreviousWeek = vm::previousWeek, modifier = modifier)
}

@Composable
private fun WeekPlanContent(
    state: WeekPlanState,
    onShowDay: (CalendarDay) -> Unit,
    onNextWeek: () -> Unit,
    onPreviousWeek: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val resources = uiResources()
    val calendar = state.snapshot?.calendar ?: CoreCalendar.device()
    val threshold = with(LocalDensity.current) { 30.dp.toPx() }
    val next by rememberUpdatedState(onNextWeek)
    val previous by rememberUpdatedState(onPreviousWeek)
    val nextLabel = stringResource(R.string.calendar_next_week)
    val previousLabel = stringResource(R.string.calendar_previous_week)
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                CalendarFormat.month(resources, state.month),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            TextButton(onClick = { onShowDay(state.calendarTarget) }) {
                Text(stringResource(R.string.tab_calendar), style = MaterialTheme.typography.bodySmall)
            }
        }
        TrainingLoopCard(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .padding(horizontal = 4.dp, vertical = 8.dp)
                    .pointerInput(threshold) {
                        var total = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { total = 0f },
                            onDragEnd = {
                                if (abs(total) > threshold) {
                                    if (total < 0) next() else previous()
                                }
                            },
                        ) { _, amount -> total += amount }
                    },
            ) {
                // On each day: the row itself isn't a TalkBack stop.
                val weekActions = listOf(
                    CustomAccessibilityAction(nextLabel) { next(); true },
                    CustomAccessibilityAction(previousLabel) { previous(); true },
                )
                val symbols = CalendarFormat.weekdaySymbols(resources, calendar)
                state.days.forEachIndexed { index, day ->
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            symbols.getOrElse(index) { "" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.clearAndSetSemantics {},
                        )
                        DayCell(
                            day = day,
                            isSelected = false,
                            isToday = day == state.today,
                            mark = state.snapshot?.mark(day),
                            onClick = { onShowDay(day) },
                            modifier = Modifier.fillMaxWidth(),
                            calendar = calendar,
                            actions = weekActions,
                        )
                    }
                }
            }
        }
    }
}
