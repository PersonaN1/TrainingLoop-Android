package io.github.personan1.trainingloop.ui.exercisedetail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.ExerciseStats
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.ui.common.StatsFormat
import io.github.personan1.trainingloop.ui.common.secondsText
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.theme.RoundedFontFamily
import io.github.personan1.trainingloop.ui.theme.TrainingLoopCoral
import java.time.Instant
import java.time.ZoneId

/** Charts of more points than this drop the 🏆 over the record: they would overlap; the coral point stays. */
private const val MAX_POINTS_WITH_CUPS = 12

/** The chart card: metric, current value and change, the line with the record point, the period (DESIGN V7). */
@Composable
fun ExerciseChart(
    stats: ExerciseStats,
    metrics: List<ExerciseStats.Metric>,
    equipment: Equipment,
    unit: WeightUnit,
    choice: ChartChoice,
    timed: Boolean,
    onMetric: (ExerciseStats.Metric) -> Unit,
    onPeriod: (ChartPeriod) -> Unit,
    onSeconds: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val zone = remember { ZoneId.systemDefault() }
    val data = remember(stats, metrics, choice, timed) {
        ChartData(stats, metrics, choice.metric, choice.period, timed, choice.seconds, Instant.now(), zone)
    }
    // Let go of the selection when the metric, period or time changes (iOS onChange(of:)).
    var selectedMillis by rememberSaveable(choice.metric, choice.period, choice.seconds) { mutableStateOf<Long?>(null) }
    val selected = ChartSelection.nearest(data.points, selectedMillis?.let(Instant::ofEpochMilli))

    Column(modifier = modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (data.shownMetrics.size > 1) {
            val label = stringResource(R.string.detail_chart)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().semantics { contentDescription = label }) {
                data.shownMetrics.forEachIndexed { index, metric ->
                    SegmentedButton(
                        selected = metric == data.shownMetric,
                        onClick = { onMetric(metric) },
                        shape = SegmentedButtonDefaults.itemShape(index, data.shownMetrics.size),
                        icon = {},
                    ) { Text(stringResource(metric.titleRes), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
        // Even one time shows its chip: "25 reps" means nothing without it.
        if (data.times.isNotEmpty()) TimeChips(data, onSeconds)
        ChartHeader(data, selected, equipment, unit)
        if (data.points.isEmpty()) {
            Box(Modifier.fillMaxWidth().heightIn(min = 180.dp), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.detail_no_workouts_in_period),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            ChartCanvas(
                data = data,
                unit = unit,
                selected = selected,
                onTap = { tapped ->
                    selectedMillis = ChartSelection.tap(data.points, selectedMillis?.let(Instant::ofEpochMilli), tapped)
                        ?.toEpochMilli()
                },
                onDrag = { selectedMillis = it.toEpochMilli() },
            )
        }
        val periodLabel = stringResource(R.string.detail_period)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().semantics { contentDescription = periodLabel }) {
            ChartPeriod.entries.forEachIndexed { index, period ->
                SegmentedButton(
                    selected = period == choice.period,
                    onClick = { onPeriod(period) },
                    shape = SegmentedButtonDefaults.itemShape(index, ChartPeriod.entries.size),
                    icon = {},
                    // Five segments are narrow: "3 Months" got clipped with the default 12dp padding.
                    contentPadding = PaddingValues(horizontal = 4.dp),
                ) {
                    Text(
                        stringResource(period.titleRes),
                        maxLines = 1,
                        softWrap = false,
                        autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = MaterialTheme.typography.labelLarge.fontSize),
                    )
                }
            }
        }
    }
}

/** Three most done times in order, the rest under "More" (DESIGN V17); one chosen from there takes its place. */
@Composable
private fun TimeChips(data: ChartData, onSeconds: (Int) -> Unit) {
    val resources = uiResources()
    val front = data.times.take(3).sortedBy { it.seconds }
    val rest = data.times.drop(3).sortedBy { it.seconds }
    val shown = data.shownSeconds
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        for (time in front) {
            TimeChip(resources.secondsText(time.seconds), selected = time.seconds == shown) { onSeconds(time.seconds) }
        }
        if (rest.isNotEmpty()) {
            val chosen = rest.firstOrNull { it.seconds == shown }
            var open by remember { mutableStateOf(false) }
            Box {
                TimeChip(
                    text = chosen?.let { resources.secondsText(it.seconds) }
                        ?: stringResource(R.string.detail_more),
                    selected = chosen != null,
                    hasMenu = true,
                ) { open = true }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    for (time in rest) {
                        val count = resources.getQuantityString(
                            R.plurals.common_workouts, time.workoutCount, time.workoutCount,
                        )
                        DropdownMenuItem(
                            text = { Text(resources.secondsText(time.seconds) + " · " + count) },
                            onClick = {
                                open = false
                                onSeconds(time.seconds)
                            },
                        )
                    }
                }
            }
        }
    }
}

/** A set time to chart (DESIGN V17): a capsule, sea-blue when chosen. */
@Composable
private fun TimeChip(text: String, selected: Boolean, hasMenu: Boolean = false, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.heightIn(min = 48.dp).padding(vertical = 6.dp).semantics { this.selected = selected },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(text, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"))
            if (hasMenu) Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(16.dp))
        }
    }
}

/** The big value; a tapped point's date and sets, or the change over the period (iOS `header`). */
@Composable
private fun ChartHeader(data: ChartData, selected: ExerciseStats.Point?, equipment: Equipment, unit: WeightUnit) {
    val point = selected ?: data.points.lastOrNull() ?: return
    val resources = uiResources()
    val metric = data.shownMetric
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            DetailFormat.metricText(resources, metric, point.value, unit),
            style = TextStyle(fontFamily = RoundedFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, lineHeight = 34.sp, fontFeatureSettings = "tnum"),
        )
        // A tapped point: its date and the sets behind it. Their space is kept when nothing is tapped, so the
        // chart doesn't jump.
        Box(Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth().alpha(if (selected == null) 0f else 1f)
                    .then(if (selected == null) Modifier.clearAndSetSemantics { } else Modifier),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    StatsFormat.date(resources, point.date),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                )
                Text(
                    StatsFormat.sets(resources, data.sessionSets(point), equipment, unit),
                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val base = data.changeBase
            if (selected == null && base != null) {
                val change = DetailFormat.changeText(resources, metric, point.value - base.value, unit)
                if (change != null) {
                    Text(
                        DetailFormat.periodChange(resources, data.period, change),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                        color = if (point.value > base.value) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** The line with its points, Y labels on the left and dates under it, drawn on a Canvas (iOS `chart`). */
@Composable
private fun ChartCanvas(
    data: ChartData,
    unit: WeightUnit,
    selected: ExerciseStats.Point?,
    onTap: (Instant) -> Unit,
    onDrag: (Instant) -> Unit,
) {
    val resources = uiResources()
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val metric = data.shownMetric
    val axis = remember(data, unit) { data.yAxis(unit) }
    val tonnes = data.tonnes(unit)
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val accent = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val rule = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
    val yLabels = axis.marks.map { DetailFormat.axisText(resources, metric, it, unit, tonnes) }
    val xMarks = remember(data) { data.xMarks() }
    val xLabels = xMarks.map { StatsFormat.date(resources, it.labelDate, data.now, data.zone) }
    var size by remember { mutableStateOf(IntSize.Zero) }

    val geometry = with(density) {
        val labelWidth = yLabels.maxOfOrNull { measurer.measure(it, labelStyle).size.width } ?: 0
        val xLabelHeight = measurer.measure("0", labelStyle).size.height
        ChartGeometry(
            left = labelWidth + 8.dp.toPx(),
            top = 18.dp.toPx(),
            right = size.width.toFloat() - 4.dp.toPx(),
            bottom = size.height - xLabelHeight - 6.dp.toPx(),
            dateStart = data.dateStart,
            dateEnd = data.dateEnd,
            lower = axis.lower,
            upper = axis.upper,
        )
    }
    val currentGeometry by rememberUpdatedState(geometry)
    val currentTap by rememberUpdatedState(onTap)
    val currentDrag by rememberUpdatedState(onDrag)
    val chartLabel = stringResource(metric.titleRes)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(200.dp)
            .onSizeChanged { size = it }
            .semantics { contentDescription = chartLabel }
            .pointerInput(Unit) { detectTapGestures { currentTap(currentGeometry.dateAt(it.x)) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { currentDrag(currentGeometry.dateAt(it.x)) },
                    onHorizontalDrag = { change, _ -> currentDrag(currentGeometry.dateAt(change.position.x)) },
                )
            },
    ) {
        if (size == IntSize.Zero) return@Canvas
        // Grid and Y labels.
        axis.marks.forEachIndexed { index, mark ->
            val y = geometry.y(mark)
            drawLine(grid, Offset(geometry.left, y), Offset(geometry.right, y), strokeWidth = 1.dp.toPx())
            val layout = measurer.measure(yLabels[index], labelStyle)
            drawText(layout, topLeft = Offset(0f, y - layout.size.height / 2f))
        }
        // Dates.
        xMarks.forEachIndexed { index, mark ->
            val layout = measurer.measure(xLabels[index], labelStyle)
            val x = geometry.x(mark.date)
            val left = if (mark.atEnd) {
                geometry.right - layout.size.width
            } else {
                clampLabel(x, layout.size.width.toFloat(), geometry.left, geometry.right)
            }
            drawText(layout, topLeft = Offset(left, geometry.bottom + 6.dp.toPx()))
        }
        selected?.let {
            val x = geometry.x(it.date)
            drawLine(rule, Offset(x, geometry.top), Offset(x, geometry.bottom), strokeWidth = 1.dp.toPx())
        }
        val points = data.points
        val xs = FloatArray(points.size) { geometry.x(points[it].date) }
        val ys = FloatArray(points.size) { geometry.y(metric.display(points[it].value, unit)) }
        if (points.size > 1) {
            val tangents = monotoneTangents(xs, ys)
            val path = Path().apply {
                moveTo(xs[0], ys[0])
                for (i in 0 until points.size - 1) {
                    val h = xs[i + 1] - xs[i]
                    cubicTo(
                        xs[i] + h / 3, ys[i] + tangents[i] * h / 3,
                        xs[i + 1] - h / 3, ys[i + 1] - tangents[i + 1] * h / 3,
                        xs[i + 1], ys[i + 1],
                    )
                }
            }
            drawPath(path, accent, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
        }
        val showsCups = points.size <= MAX_POINTS_WITH_CUPS
        val cupStyle = TextStyle(fontSize = 11.sp)
        points.forEachIndexed { index, point ->
            val radius = (if (point.isRecord) 4.7.dp else 3.1.dp).toPx()
            val center = Offset(xs[index], ys[index])
            drawCircle(if (point.isRecord) TrainingLoopCoral else accent, radius, center)
            if (point.isRecord && showsCups) {
                val cup = measurer.measure("🏆", cupStyle)
                drawText(cup, topLeft = Offset(center.x - cup.size.width / 2f, center.y - radius - 2.dp.toPx() - cup.size.height))
            }
        }
    }
}
