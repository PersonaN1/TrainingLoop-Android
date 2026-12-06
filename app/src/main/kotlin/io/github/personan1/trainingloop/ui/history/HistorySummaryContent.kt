package io.github.personan1.trainingloop.ui.history

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.HistorySummary
import io.github.personan1.trainingloop.core.SummaryPeriod
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.ui.common.integerText
import io.github.personan1.trainingloop.ui.common.locale
import io.github.personan1.trainingloop.ui.common.title
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.templates.tabular
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters

/** History summary for the current week, month or year (iOS `HistorySummaryView`, SPEC D11, DESIGN V9). */
@Composable
internal fun HistorySummaryContent(vm: HistoryViewModel, unit: WeightUnit, padding: PaddingValues, header: @Composable () -> Unit) {
    val period by vm.period.collectAsStateWithLifecycle()
    val summaries by vm.summaries.collectAsStateWithLifecycle()
    val summary = summaries[period]
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = padding.calculateTopPadding() + 8.dp,
            bottom = padding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "mode") { header() }
        item(key = "period") {
            Segmented(
                options = listOf(
                    SummaryPeriod.Week to stringResource(R.string.history_week),
                    SummaryPeriod.Month to stringResource(R.string.history_month),
                    SummaryPeriod.Year to stringResource(R.string.history_year),
                ),
                selected = period,
                onSelect = vm::setPeriod,
                label = stringResource(R.string.history_period),
            )
        }
        if (summary == null) {
            item(key = "loading") {
                Box(Modifier.fillMaxWidth().heightIn(min = 200.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
        } else {
            summaryItems(summary, period, unit)
        }
    }
}

/** Drawn against the moment and calendar [shown] was worked out for (iOS passes the summary's own `now`). */
private fun androidx.compose.foundation.lazy.LazyListScope.summaryItems(shown: ShownSummary, period: SummaryPeriod, unit: WeightUnit) {
    val summary = shown.summary
    val now = shown.now
    val calendar = shown.calendar
    val zone = calendar.zone
    item(key = "title") {
        val resources = uiResources()
        Text(
            HistoryFormat.periodTitle(resources, period, summary.interval, zone),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
    item(key = "tiles") {
        val resources = uiResources()
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(stringResource(R.string.history_workouts), resources.integerText(summary.workoutCount), Modifier.weight(1f))
                StatTile(stringResource(R.string.history_time), HistoryFormat.duration(resources, summary.totalSeconds), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    stringResource(R.string.history_volume),
                    HistoryFormat.totalVolume(resources, summary.volumeKg, unit),
                    Modifier.weight(1f),
                )
                StatTile(stringResource(R.string.history_week_streak), resources.integerText(summary.weekStreak), Modifier.weight(1f))
            }
        }
    }
    item(key = "volume") {
        val title = when (period) {
            SummaryPeriod.Week -> R.string.history_volume_by_day
            SummaryPeriod.Month -> R.string.history_volume_by_week
            SummaryPeriod.Year -> R.string.history_volume_by_month
        }
        SummaryCard(stringResource(title)) { VolumeChart(summary.buckets, period, unit, now, zone) }
    }
    if (period != SummaryPeriod.Year) {
        item(key = "calendar") {
            val resources = uiResources()
            SummaryCard(HistoryFormat.monthTitle(resources, now, zone)) { MonthCalendar(now, summary.trainingDays, calendar) }
        }
    }
    item(key = "groups") {
        SummaryCard(stringResource(R.string.history_sets_by_group)) { GroupBars(summary) }
    }
}

@Composable
private fun SummaryCard(title: String, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

/** Bars of volume per day, week or month; the current one lighter, its value over it (iOS `volumeChart`). */
@Composable
private fun VolumeChart(buckets: List<HistorySummary.Bucket>, period: SummaryPeriod, unit: WeightUnit, now: Instant, zone: ZoneId) {
    val resources = uiResources()
    val top = buckets.maxOfOrNull { it.volumeKg }?.takeIf { it > 0 } ?: 1.0
    val accent = MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier.fillMaxWidth().height(170.dp),
        horizontalArrangement = Arrangement.spacedBy(if (buckets.size > 8) 4.dp else 12.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        for (bucket in buckets) {
            val label = HistoryFormat.bucketLabel(resources, period, bucket.interval, now, zone)
            val value = if (bucket.volumeKg > 0) HistoryFormat.shortVolume(resources, bucket.volumeKg, unit) else ""
            val current = bucket.interval.start <= now && now < bucket.interval.end
            Column(
                modifier = Modifier.weight(1f).fillMaxHeight().semantics(mergeDescendants = true) {
                    contentDescription = "$label: ${HistoryFormat.volume(resources, bucket.volumeKg, unit)}"
                },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                // The bar and the space over its value share the height left by the labels: alone, a weighted
                // child takes all of it whatever its weight, and every bar was full height.
                val share = (bucket.volumeKg / top).toFloat().coerceIn(0f, 1f)
                Spacer(Modifier.weight((1f - share).coerceAtLeast(0.001f)))
                Text(
                    value,
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.clearAndSetSemantics {},
                )
                Box(
                    Modifier
                        .weight(share.coerceAtLeast(0.001f))
                        .fillMaxWidth()
                        .background(accent.copy(alpha = if (current) 0.45f else 1f), RoundedCornerShape(5.dp)),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.clearAndSetSemantics {},
                )
            }
        }
    }
}

/** The month of [now] with training days filled in, in the summary's [calendar] (iOS `MonthCalendar`, DESIGN V9). */
@Composable
private fun MonthCalendar(now: Instant, trainingDays: Set<Instant>, calendar: CoreCalendar) {
    val resources = uiResources()
    val zone = calendar.zone
    val today = calendar.localDate(now)
    val first = today.withDayOfMonth(1)
    val firstDay = calendar.firstDayOfWeek
    val leading = (first.dayOfWeek.value - firstDay.value + 7) % 7
    val days: List<LocalDate?> = List(leading) { null } + (0 until first.lengthOfMonth()).map { first.plusDays(it.toLong()) }
    val trained = trainingDays.map { it.atZone(zone).toLocalDate() }.toSet()
    val accent = MaterialTheme.colorScheme.primary
    val weekStart = today.with(TemporalAdjusters.previousOrSame(firstDay))
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row {
            for (offset in 0 until 7) {
                Text(
                    weekStart.plusDays(offset.toLong()).dayOfWeek.getDisplayName(TextStyle.SHORT_STANDALONE, resources.locale)
                        .capitalizedFirst(resources.locale),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).clearAndSetSemantics {},
                )
            }
        }
        for (week in days.chunked(7)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (index in 0 until 7) {
                    val day = week.getOrNull(index)
                    Box(Modifier.weight(1f).heightIn(min = 30.dp), contentAlignment = Alignment.Center) {
                        if (day != null) {
                            val isTrained = day in trained
                            val isToday = day == today
                            val future = day > today
                            val description = HistoryFormat.fullDate(resources, calendar.startOf(day), zone)
                            Box(
                                modifier = Modifier
                                    .widthIn(max = 34.dp)
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .then(if (isTrained) Modifier.background(accent, CircleShape) else Modifier)
                                    .then(if (isToday) Modifier.border(1.5.dp, accent, CircleShape) else Modifier)
                                    .semantics {
                                        contentDescription = description
                                        selected = isTrained
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    resources.integerText(day.dayOfMonth),
                                    style = MaterialTheme.typography.bodySmall.tabular(),
                                    fontWeight = if (isTrained) FontWeight.SemiBold else FontWeight.Normal,
                                    color = when {
                                        isTrained -> MaterialTheme.colorScheme.onPrimary
                                        future -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                        else -> MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier.clearAndSetSemantics {},
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Sets by muscle group; expanded, each group lists its target muscles under it (iOS `groupBars`, SPEC D9). */
@Composable
private fun GroupBars(summary: HistorySummary) {
    val resources = uiResources()
    var showsAll by rememberSaveable { mutableStateOf(false) }
    val groups = summary.setsByGroup
    val muscles = summary.setsByMuscle
    if (groups.isEmpty()) {
        Text(stringResource(R.string.history_no_sets_period), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val top = groups.first().sets.coerceAtLeast(1)
    val shown = if (showsAll) groups else groups.take(3)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (item in shown) {
            Bar(item.group.title(), item.sets, top, muscle = false)
            if (showsAll) {
                for (muscle in muscles.filter { it.muscle.group == item.group }) {
                    Bar(muscle.muscle.title(), muscle.sets, top, muscle = true)
                }
            }
        }
    }
    if (groups.size > 3 || muscles.isNotEmpty()) {
        val text = when {
            showsAll -> stringResource(R.string.history_show_less)
            groups.size > 3 -> resources.getQuantityString(R.plurals.history_more_groups, groups.size - 3, groups.size - 3)
            else -> stringResource(R.string.history_show_muscles)
        }
        TextButton(onClick = { showsAll = !showsAll }) { Text(text) }
    }
}

/** A muscle's row is indented and lighter than its group's. */
@Composable
private fun Bar(title: String, sets: Int, top: Int, muscle: Boolean) {
    val resources = uiResources()
    val accent = MaterialTheme.colorScheme.primary
    val style = if (muscle) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium
    Row(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            title,
            style = style,
            color = if (muscle) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(120.dp).padding(start = if (muscle) 12.dp else 0.dp),
        )
        Box(Modifier.weight(1f)) {
            Box(
                Modifier
                    .fillMaxWidth(sets.toFloat() / top.coerceAtLeast(1))
                    .height(if (muscle) 6.dp else 10.dp)
                    .background(accent.copy(alpha = if (muscle) 0.5f else 1f), CircleShape),
            )
        }
        Text(
            resources.integerText(sets),
            style = style.tabular(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.widthIn(min = 28.dp),
        )
    }
}
