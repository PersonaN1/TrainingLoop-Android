package io.github.personan1.trainingloop.ui.exercisedetail

import android.content.res.Resources
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.ExerciseStats
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.ui.common.StatsFormat
import io.github.personan1.trainingloop.ui.common.TemplateFormat
import io.github.personan1.trainingloop.ui.common.integerText
import io.github.personan1.trainingloop.ui.common.locale
import io.github.personan1.trainingloop.ui.common.secondsText
import io.github.personan1.trainingloop.ui.common.weightText
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.floor

/** Texts of the exercise screen and its chart (iOS `ExerciseStats.Metric` texts, `HistoryFormat.volume`). */
object DetailFormat {
    /** "4,220 kg"; "no weight" when nothing was lifted (iOS `HistoryFormat.volume`). */
    fun volume(resources: Resources, kilograms: Double, unit: WeightUnit): String =
        if (kilograms > 0) wholeWeight(resources, kilograms, unit) else resources.getString(R.string.detail_no_weight)

    private fun wholeWeight(resources: Resources, kilograms: Double, unit: WeightUnit): String {
        val value = NumberFormat.getIntegerInstance(resources.locale).format(roundHalfUp(unit.fromKilograms(kilograms)))
        return when (unit) {
            WeightUnit.Kg -> resources.getString(R.string.common_weight_kg, value)
            WeightUnit.Lb -> resources.getString(R.string.common_weight_lb, value)
        }
    }

    /** Swift `rounded()`: half away from zero. */
    private fun roundHalfUp(value: Double): Long = (if (value < 0) -floor(-value + 0.5) else floor(value + 0.5)).toLong()

    private fun count(resources: Resources, value: Double): String {
        val n = value.toInt()
        return TemplateFormat.reps(resources, n..n)
    }

    /** "80 kg", "2,400 kg", "15 reps", "1:30". */
    fun metricText(resources: Resources, metric: ExerciseStats.Metric, value: Double, unit: WeightUnit): String =
        when (metric) {
            ExerciseStats.Metric.BestWeight -> resources.weightText(value, unit)
            ExerciseStats.Metric.Volume, ExerciseStats.Metric.BestSetVolume -> volume(resources, value, unit)
            ExerciseStats.Metric.MaxReps, ExerciseStats.Metric.TotalReps -> count(resources, value)
            ExerciseStats.Metric.MaxSeconds -> TemplateFormat.duration(value.toInt())
        }

    /** A Y-axis label from a shown value: "50 kg", "2.4 t", "15 reps", "1:30". */
    fun axisText(resources: Resources, metric: ExerciseStats.Metric, shown: Double, unit: WeightUnit, tonnes: Boolean): String =
        when (metric) {
            ExerciseStats.Metric.BestWeight -> resources.weightText(unit.toKilograms(shown), unit)
            ExerciseStats.Metric.Volume, ExerciseStats.Metric.BestSetVolume ->
                if (tonnes) {
                    val format = NumberFormat.getNumberInstance(resources.locale).apply {
                        minimumFractionDigits = 0
                        maximumFractionDigits = 1
                    }
                    resources.getString(R.string.detail_tonnes, format.format(shown / 1000))
                } else {
                    volume(resources, unit.toKilograms(shown), unit)
                }
            ExerciseStats.Metric.MaxReps, ExerciseStats.Metric.TotalReps -> count(resources, shown)
            ExerciseStats.Metric.MaxSeconds -> TemplateFormat.duration(shown.toInt())
        }

    /** A change in the chart's value: "▲ 7.5 kg", "▼ 120 kg", "▲ 3 reps", "▲ 0:15"; null when it's none. */
    fun changeText(resources: Resources, metric: ExerciseStats.Metric, delta: Double, unit: WeightUnit): String? {
        if (abs(delta) <= 1e-6) return null
        val size = abs(delta)
        val text = when (metric) {
            ExerciseStats.Metric.BestWeight -> resources.weightText(size, unit)
            ExerciseStats.Metric.Volume, ExerciseStats.Metric.BestSetVolume -> volume(resources, size, unit)
            ExerciseStats.Metric.MaxReps, ExerciseStats.Metric.TotalReps -> count(resources, size)
            ExerciseStats.Metric.MaxSeconds -> TemplateFormat.duration(size.toInt())
        }
        return (if (delta > 0) "▲ " else "▼ ") + text
    }

    /** "▲ 7.5 kg over 3 months". */
    fun periodChange(resources: Resources, period: ChartPeriod, change: String): String =
        resources.getString(period.changeRes, change)

    /** Estimates read better without hundredths: 93.33 → 93.3. */
    fun rounded1(value: Double): Double = floor(value * 10 + 0.5) / 10
}

/** A record tile's texts (iOS `RecordTile`); [info] marks the estimated 1RM tile with its ⓘ. */
data class RecordTileModel(val title: String, val value: String, val caption: String, val info: Boolean = false)

/** The exercise's facts the tiles need (from `ExerciseEntity`). */
data class TileExercise(val measure: Measure, val weighted: Boolean, val equipment: Equipment)

/** Set times shown as tiles of reps in a set time; the rest under "All Records" (iOS `timeTiles`). */
const val TIME_TILES = 3

/**
 * Best weight, ≈ 1RM, volume and max reps; without weight max reps; on time max time; the workout count last
 * (DESIGN V7; iOS `ExerciseDetailView.tiles`). Empty without workouts.
 */
fun recordTiles(
    resources: Resources,
    exercise: TileExercise,
    stats: ExerciseStats,
    unit: WeightUnit,
    now: Instant = Instant.now(),
    zone: ZoneId = ZoneId.systemDefault(),
): List<RecordTileModel> {
    if (stats.workoutCount == 0) return emptyList()
    val equipment = exercise.equipment
    fun date(instant: Instant) = StatsFormat.date(resources, instant, now, zone)
    fun caption(best: ExerciseStats.Highlight, withSet: Boolean = false): String {
        val set = best.set
        if (!withSet || set == null) return date(best.date)
        return StatsFormat.set(resources, set, equipment, unit) + " · " + date(best.date)
    }
    val tiles = mutableListOf<RecordTileModel>()
    val workouts = RecordTileModel(
        title = resources.getString(R.string.detail_workouts),
        value = resources.integerText(stats.workoutCount),
        caption = resources.getString(R.string.detail_since, date(stats.sessions[0].date)),
    )
    // Reps in a set time: a record for each time, the three most done (D27).
    if (exercise.measure == Measure.RepsAndTime) {
        for (time in stats.times().take(TIME_TILES).sortedBy { it.seconds }) {
            val set = time.best.set ?: continue
            tiles += RecordTileModel(
                title = resources.secondsText(time.seconds),
                value = StatsFormat.repsValue(resources, set, equipment, unit),
                caption = caption(time.best),
            )
        }
        if (exercise.weighted) {
            stats.bestVolume?.let {
                tiles += RecordTileModel(
                    resources.getString(R.string.detail_workout_volume), DetailFormat.volume(resources, it.value, unit), caption(it),
                )
            }
        }
        return tiles + workouts
    }
    stats.bestWeight?.let { best ->
        val set = best.set ?: return@let
        tiles += RecordTileModel(
            resources.getString(R.string.detail_best_weight), StatsFormat.set(resources, set, equipment, unit), caption(best),
        )
    }
    stats.estimatedMax?.let { best ->
        tiles += RecordTileModel(
            title = resources.getString(R.string.detail_est_1rm),
            value = "≈ " + resources.weightText(DetailFormat.rounded1(best.value), unit),
            caption = caption(best, withSet = true),
            info = true,
        )
    }
    if (exercise.weighted) {
        stats.bestVolume?.let {
            tiles += RecordTileModel(
                resources.getString(R.string.detail_workout_volume), DetailFormat.volume(resources, it.value, unit), caption(it),
            )
        }
    }
    stats.maxReps?.let {
        tiles += RecordTileModel(
            resources.getString(R.string.detail_max_reps), resources.integerText(it.value.toInt()),
            caption(it, withSet = exercise.weighted),
        )
    }
    stats.maxSeconds?.let {
        tiles += RecordTileModel(
            resources.getString(R.string.detail_max_time), TemplateFormat.duration(it.value.toInt()), caption(it),
        )
    }
    return tiles + workouts
}
