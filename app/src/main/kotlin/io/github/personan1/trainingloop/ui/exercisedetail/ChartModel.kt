package io.github.personan1.trainingloop.ui.exercisedetail

import androidx.annotation.StringRes
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.ExerciseStats
import io.github.personan1.trainingloop.core.WeightUnit
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sqrt

// iOS Components/ExerciseStatsParts.swift: the chart's logic, kept apart from drawing so it is unit-tested.

/** The chart's period (DESIGN V7). */
enum class ChartPeriod(@param:StringRes val titleRes: Int, @param:StringRes val changeRes: Int) {
    Week(R.string.detail_period_week, R.string.detail_change_week),
    Month(R.string.detail_period_month, R.string.detail_change_month),
    ThreeMonths(R.string.detail_period_three_months, R.string.detail_change_three_months),
    Year(R.string.detail_period_year, R.string.detail_change_year),
    All(R.string.detail_period_all, R.string.detail_change_all),
    ;

    fun start(now: Instant, zone: ZoneId): Instant? {
        val here = now.atZone(zone)
        return when (this) {
            // The last seven days with today, whole days: today's workout is never cut off the axis.
            Week -> here.truncatedTo(ChronoUnit.DAYS).minusDays(6).toInstant()
            Month -> here.minusMonths(1).toInstant()
            ThreeMonths -> here.minusMonths(3).toInstant()
            Year -> here.minusYears(1).toInstant()
            All -> null
        }
    }
}

@get:StringRes
val ExerciseStats.Metric.titleRes: Int
    get() = when (this) {
        ExerciseStats.Metric.BestWeight -> R.string.detail_metric_weight
        ExerciseStats.Metric.Volume -> R.string.detail_metric_volume
        ExerciseStats.Metric.MaxReps -> R.string.detail_max_reps
        ExerciseStats.Metric.TotalReps -> R.string.detail_metric_total_reps
        ExerciseStats.Metric.MaxSeconds -> R.string.detail_max_time
        ExerciseStats.Metric.BestSetVolume -> R.string.detail_metric_set_volume
    }

/** The chart's value in the units shown: pounds when chosen. */
fun ExerciseStats.Metric.display(value: Double, unit: WeightUnit): Double = when (this) {
    ExerciseStats.Metric.BestWeight, ExerciseStats.Metric.Volume, ExerciseStats.Metric.BestSetVolume ->
        unit.fromKilograms(value)
    else -> value
}

/** Reps and seconds: whole marks on the axis. */
val ExerciseStats.Metric.isCount: Boolean
    get() = when (this) {
        ExerciseStats.Metric.BestWeight, ExerciseStats.Metric.Volume, ExerciseStats.Metric.BestSetVolume -> false
        else -> true
    }

/** Volume metrics, whose axis may be in tonnes. */
val ExerciseStats.Metric.isVolume: Boolean
    get() = this == ExerciseStats.Metric.Volume || this == ExerciseStats.Metric.BestSetVolume

/**
 * The Y range and its marks, set by hand (iOS `YAxis`): a flat line sits in the middle with room, and counts
 * don't get "5.5 reps".
 */
class YAxis(values: List<Double>, whole: Boolean) {
    val lower: Double
    val upper: Double
    val marks: List<Double>

    init {
        val low = values.minOrNull() ?: 0.0
        val high = values.maxOrNull() ?: 0.0
        val span = high - low
        val pad = if (span > 1e-9) span * 0.15 else max(if (whole) 2.0 else 1.0, abs(high) * 0.1)
        var lo = max(0.0, low - pad)
        var hi = high + pad
        var step = niceStep((hi - lo) / 4)
        if (whole) step = max(1.0, Math.round(step).toDouble())
        lo = floor(lo / step) * step
        hi = ceil(hi / step) * step
        lower = lo
        upper = hi
        val list = mutableListOf<Double>()
        var mark = lo
        while (mark <= hi + step / 2) {
            list += mark
            mark += step
        }
        marks = list
    }

    companion object {
        /** 1, 2 or 5 times a power of ten. */
        fun niceStep(raw: Double): Double {
            if (!(raw > 0)) return 1.0
            val magnitude = 10.0.pow(floor(log10(raw)))
            val fraction = raw / magnitude
            return (if (fraction <= 1) 1.0 else if (fraction <= 2) 2.0 else if (fraction <= 5) 5.0 else 10.0) * magnitude
        }
    }
}

/**
 * What the chart card shows for the chosen metric, period and set time (iOS `ExerciseChart`'s computed
 * properties). Built anew on each change; [now] and [zone] make it testable.
 */
class ChartData(
    val stats: ExerciseStats,
    metrics: List<ExerciseStats.Metric>,
    metric: ExerciseStats.Metric,
    val period: ChartPeriod,
    /** Reps in a set time (SPEC D27): the chart shows one set time. */
    val timed: Boolean,
    /** The chosen set time; null picks the most done. */
    seconds: Int?,
    val now: Instant,
    val zone: ZoneId,
) {
    val periodStart: Instant? = period.start(now, zone)

    /** The set times of the period, most done first (D27). */
    val times: List<ExerciseStats.TimeBest> = if (timed) stats.times(since = periodStart) else emptyList()

    /** The chosen time while the period has it, else the period's most done one. */
    val shownSeconds: Int? = when {
        !timed -> null
        seconds != null && times.any { it.seconds == seconds } -> seconds
        else -> times.firstOrNull()?.seconds
    }

    /** A time done only without weight has no set volume (D27): its chart is reps. */
    val shownMetrics: List<ExerciseStats.Metric> =
        if (timed && shownSeconds != null && times.firstOrNull { it.seconds == shownSeconds }?.isVolume == false) {
            metrics.filter { it != ExerciseStats.Metric.BestSetVolume }
        } else {
            metrics
        }

    val shownMetric: ExerciseStats.Metric = if (metric in shownMetrics) metric else shownMetrics.firstOrNull() ?: metric

    /** Reps in a set time chart one time; with none in the period there is nothing to chart. */
    private val allPoints: List<ExerciseStats.Point> =
        if (timed && shownSeconds == null) emptyList() else stats.points(shownMetric, seconds = shownSeconds)

    val points: List<ExerciseStats.Point> = periodStart?.let { start -> allPoints.filter { it.date >= start } } ?: allPoints

    /** The last point before the period: the change is counted from it ("over a month" = against a month ago). */
    val before: ExerciseStats.Point? = periodStart?.let { start -> allPoints.lastOrNull { it.date < start } }

    /** The point the change is counted from, when there is a change to show. */
    val changeBase: ExerciseStats.Point? = before ?: if (points.size > 1) points.first() else null

    /**
     * The whole period through the end of today, so a month looks like a month even with two workouts in it and
     * today's point isn't pressed against the edge.
     */
    val dateStart: Instant
    val dateEnd: Instant

    init {
        val today = now.atZone(zone).truncatedTo(ChronoUnit.DAYS)
        dateEnd = today.plusDays(1).toInstant()
        val start = periodStart ?: stats.sessions.firstOrNull()?.date ?: now
        dateStart = minOf(start, now)
    }

    /** Volume axis labels all in tonnes, so one axis doesn't mix "800 kg" with "1 t". */
    fun tonnes(unit: WeightUnit): Boolean =
        shownMetric.isVolume && unit == WeightUnit.Kg && points.any { it.value >= 1000 }

    fun yAxis(unit: WeightUnit): YAxis = YAxis(points.map { shownMetric.display(it.value, unit) }, whole = shownMetric.isCount)

    /** Labelled dates under the chart. */
    fun xMarks(): List<XMark> = if (period == ChartPeriod.Week) weekMarks() else automaticMarks(dateStart, dateEnd, zone)

    /**
     * A week is labelled every other day back from today, at midday so each label sits under its day. Today's
     * mark is the end of the axis, its label ending at the edge.
     */
    private fun weekMarks(): List<XMark> {
        val today = now.atZone(zone).truncatedTo(ChronoUnit.DAYS)
        val days = listOf(-6L, -4L, -2L).map { XMark(today.plusDays(it).plusHours(12).toInstant()) }
        return days + XMark(dateEnd, atEnd = true, labelDate = now)
    }

    /** The session behind a point, its sets of the shown time only. */
    fun sessionSets(point: ExerciseStats.Point) =
        stats.sessions[point.session].sets.filter { shownSeconds == null || it.seconds == shownSeconds }
}

/** A date mark on the X axis. [atEnd]: the label ends at the mark instead of being centred on it. */
data class XMark(val date: Instant, val atEnd: Boolean = false, val labelDate: Instant = date)

/**
 * About [desired] marks on whole days, weeks, months or years (Swift Charts' `.automatic(desiredCount: 4)`):
 * the finest step giving at most that many marks inside the range.
 */
fun automaticMarks(start: Instant, end: Instant, zone: ZoneId, desired: Int = 4): List<XMark> {
    if (!end.isAfter(start)) return emptyList()
    val steps: List<Pair<ChronoUnit, Long>> = listOf(
        ChronoUnit.DAYS to 1L, ChronoUnit.DAYS to 2L, ChronoUnit.WEEKS to 1L, ChronoUnit.WEEKS to 2L,
        ChronoUnit.MONTHS to 1L, ChronoUnit.MONTHS to 2L, ChronoUnit.MONTHS to 3L, ChronoUnit.MONTHS to 6L,
        ChronoUnit.YEARS to 1L, ChronoUnit.YEARS to 2L, ChronoUnit.YEARS to 5L, ChronoUnit.YEARS to 10L,
        ChronoUnit.YEARS to 25L, ChronoUnit.YEARS to 50L, ChronoUnit.YEARS to 100L,
    )
    var last: List<XMark> = emptyList()
    for ((unit, count) in steps) {
        val marks = marksEvery(unit, count, start, end, zone)
        last = marks
        if (marks.size <= desired) return marks
    }
    return last
}

private fun marksEvery(unit: ChronoUnit, count: Long, start: Instant, end: Instant, zone: ZoneId): List<XMark> {
    val from = start.atZone(zone)
    // The first boundary of the unit at or after the start, aligned to multiples of [count].
    var mark: ZonedDateTime = when (unit) {
        ChronoUnit.DAYS -> from.truncatedTo(ChronoUnit.DAYS)
        ChronoUnit.WEEKS -> from.truncatedTo(ChronoUnit.DAYS).minusDays((from.dayOfWeek.value - 1).toLong())
        ChronoUnit.MONTHS -> from.truncatedTo(ChronoUnit.DAYS).withDayOfMonth(1).let {
            it.minusMonths(((it.monthValue - 1) % count))
        }
        else -> from.truncatedTo(ChronoUnit.DAYS).withDayOfYear(1).let { it.minusYears(it.year % count) }
    }
    val result = mutableListOf<XMark>()
    var guard = 0
    while (!mark.toInstant().isAfter(end) && guard++ < 1000) {
        val instant = mark.toInstant()
        if (!instant.isBefore(start)) result += XMark(instant)
        mark = mark.plus(count, unit)
    }
    return result
}

/** The plot area and its scales: dates across, shown values up. Pixels, Y growing downwards. */
data class ChartGeometry(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val dateStart: Instant,
    val dateEnd: Instant,
    val lower: Double,
    val upper: Double,
) {
    private val span: Double = max(1.0, Duration.between(dateStart, dateEnd).toMillis().toDouble())

    fun x(date: Instant): Float =
        left + ((date.toEpochMilli() - dateStart.toEpochMilli()) / span * (right - left)).toFloat()

    fun y(value: Double): Float {
        val range = if (upper - lower > 1e-12) upper - lower else 1.0
        return bottom - ((value - lower) / range * (bottom - top)).toFloat()
    }

    /** The date under [x], clamped to the axis (iOS `proxy.value(atX:)`). */
    fun dateAt(x: Float): Instant {
        val fraction = ((x - left) / max(1f, right - left)).coerceIn(0f, 1f)
        return Instant.ofEpochMilli(dateStart.toEpochMilli() + (fraction * span).roundToLong())
    }
}

/** Tap and drag selection of the chart (iOS `selectedDate` and its tap gesture). */
object ChartSelection {
    /** The point nearest [date]; null without one. Of equally near points the earlier. */
    fun nearest(points: List<ExerciseStats.Point>, date: Instant?): ExerciseStats.Point? {
        if (date == null) return null
        return points.minByOrNull { abs(it.date.toEpochMilli() - date.toEpochMilli()) }
    }

    /** A tap picks the nearest workout; a second tap on it lets go (V7). Returns the new selected date. */
    fun tap(points: List<ExerciseStats.Point>, selected: Instant?, tapped: Instant): Instant? {
        val before = nearest(points, selected)
        val after = nearest(points, tapped)
        return if (before != null && before.session == after?.session) null else tapped
    }
}

/**
 * Tangents of a monotone cubic through the points (Fritsch–Carlson; Swift Charts' `.monotone`): the line never
 * overshoots a workout's value. [xs] must grow.
 */
fun monotoneTangents(xs: FloatArray, ys: FloatArray): FloatArray {
    val n = xs.size
    val tangents = FloatArray(n)
    if (n < 2) return tangents
    val slopes = FloatArray(n - 1) { i ->
        val h = xs[i + 1] - xs[i]
        if (h > 1e-6f) (ys[i + 1] - ys[i]) / h else 0f
    }
    tangents[0] = slopes[0]
    tangents[n - 1] = slopes[n - 2]
    for (i in 1 until n - 1) {
        tangents[i] = if (slopes[i - 1] * slopes[i] <= 0f) 0f else (slopes[i - 1] + slopes[i]) / 2
    }
    for (i in 0 until n - 1) {
        if (abs(slopes[i]) < 1e-9f) {
            tangents[i] = 0f
            tangents[i + 1] = 0f
            continue
        }
        val a = tangents[i] / slopes[i]
        val b = tangents[i + 1] / slopes[i]
        val s = a * a + b * b
        if (s > 9f) {
            val t = 3f / sqrt(s)
            tangents[i] = t * a * slopes[i]
            tangents[i + 1] = t * b * slopes[i]
        }
    }
    return tangents
}

/** Keeps a label of [width] inside [min]..[max] around its [center] (Swift Charts drops overhanging ones). */
fun clampLabel(center: Float, width: Float, minX: Float, maxX: Float): Float =
    min(max(center - width / 2, minX), max(minX, maxX - width))
