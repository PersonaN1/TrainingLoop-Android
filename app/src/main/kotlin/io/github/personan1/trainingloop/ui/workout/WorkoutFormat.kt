package io.github.personan1.trainingloop.ui.workout

import android.content.res.Resources
import android.icu.text.MeasureFormat
import android.icu.util.MeasureUnit
import android.text.format.DateFormat
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.ActiveWorkout
import io.github.personan1.trainingloop.core.MuscleGroup
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.RecordMetric
import io.github.personan1.trainingloop.core.WeightInput
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.core.WorkoutRecords
import io.github.personan1.trainingloop.ui.common.ExerciseLookup
import io.github.personan1.trainingloop.ui.common.integerText
import io.github.personan1.trainingloop.ui.common.locale
import io.github.personan1.trainingloop.ui.common.minuteSecondText
import io.github.personan1.trainingloop.ui.common.secondsText
import io.github.personan1.trainingloop.ui.common.title
import io.github.personan1.trainingloop.ui.common.weightText
import io.github.personan1.trainingloop.ui.exercisedetail.DetailFormat
import io.github.personan1.trainingloop.ui.history.HistoryFormat
import io.github.personan1.trainingloop.workout.formatWeightNumber
import java.text.NumberFormat
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID
import kotlin.math.ceil

/** Which values a line of a set row shows: the whole set, or one side of a split set (D23). */
enum class SetSide { Whole, Left, Right }

/** Texts and small rules of the workout screen and its summary (iOS `WorkoutView`, `WorkoutSummaryView`, `RestFormat`). */
object WorkoutFormat {
    // ---- Time ----

    /** "1:05": whole seconds rounded up, so 0:00 shows only at the end (iOS `RestFormat.time`). */
    fun restTime(left: Double): String = minuteSecondText(ceil(left - 1e-9).toInt())

    /** The set timer's digits: the time left, then "+0:12" past zero (D27). */
    fun setTimerTime(left: Double): String = if (left >= 0) restTime(left) else "+" + restTime(-left - 1)

    /** "0:41", "12:05", "1:02:03": the workout's running time (SwiftUI `Text(date, style: .timer)`). */
    fun elapsed(from: Instant, now: Instant): String {
        val seconds = Duration.between(from, now).seconds.coerceAtLeast(0)
        val hours = seconds / 3600
        val minutes = seconds % 3600 / 60
        val rest = seconds % 60
        return if (hours > 0) "%d:%02d:%02d".format(java.util.Locale.ROOT, hours, minutes, rest)
        else "%d:%02d".format(java.util.Locale.ROOT, minutes, rest)
    }

    /** "52 min", "1 hr, 5 min"; a zero hour is left out (iOS `HistoryFormat.duration`). */
    fun duration(resources: Resources, seconds: Long): String =
        HistoryFormat.duration(resources, seconds.coerceIn(0, Int.MAX_VALUE.toLong()).toInt())

    /** "1 minute, 5 seconds" for TalkBack on the rest ring. */
    fun spokenDuration(resources: Resources, left: Double): String {
        val seconds = ceil(left - 1e-9).toInt().coerceAtLeast(0)
        val format = MeasureFormat.getInstance(resources.locale, MeasureFormat.FormatWidth.WIDE)
        val parts = buildList {
            if (seconds >= 60) add(android.icu.util.Measure(seconds / 60, MeasureUnit.MINUTE))
            if (seconds % 60 > 0 || seconds < 60) add(android.icu.util.Measure(seconds % 60, MeasureUnit.SECOND))
        }
        return format.formatMeasures(*parts.toTypedArray())
    }

    /** "5 Oct 2026, 18:05": the summary's start (Swift `.abbreviated` date, `.shortened` time). */
    fun startedAt(resources: Resources, date: Instant, zone: ZoneId = ZoneId.systemDefault()): String {
        val locale = resources.locale
        val pattern = DateFormat.getBestDateTimePattern(locale, "dMMMyjmm")
        return DateTimeFormatter.ofPattern(pattern, locale).format(date.atZone(zone))
    }

    /** "14 October 2026" (Swift `.long` date). */
    fun longDate(resources: Resources, date: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
        DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(resources.locale).format(date.atZone(zone))

    // ---- Titles ----

    /** "Superset · round 2 of 4": the round of the next set while the superset goes on (DESIGN V4). */
    fun supersetRound(workout: ActiveWorkout, itemIndex: Int): Pair<Int, Int> {
        val superset = (workout.items[itemIndex] as? ActiveWorkout.Item.Superset)?.superset ?: return 1 to 0
        val rounds = superset.exercises.maxOfOrNull { it.sets.size } ?: 0
        val next = workout.nextPosition
        val round = when {
            next != null && next.item == itemIndex -> next.set + 1
            superset.exercises.all { exercise -> exercise.sets.all { it.isDone } } -> rounds
            else -> 1
        }
        return round to rounds
    }

    /** "Push-ups · set 2". */
    fun setTitle(resources: Resources, workout: ActiveWorkout, setId: UUID, lookup: ExerciseLookup): String {
        val position = workout.position(setId) ?: return ""
        val name = lookup.name(workout.exercise(position).exerciseID, resources)
        return resources.getString(R.string.workout_set_title, name, position.set + 1)
    }

    /** "Next: Squat, set 3"; null when every set is done. */
    fun nextText(resources: Resources, workout: ActiveWorkout, lookup: ExerciseLookup): String? {
        val position = workout.nextPosition ?: return null
        val name = lookup.name(workout.exercise(position).exerciseID, resources)
        return resources.getString(R.string.workout_next, name, position.set + 1)
    }

    /** The first unfinished exercise done by both sides: where the split tip goes (D23). */
    fun splitTipExercise(workout: ActiveWorkout, lookup: ExerciseLookup): UUID? =
        workout.items.flatMap { it.exercises }
            .firstOrNull { exercise -> lookup[exercise.exerciseID]?.bySide == true && !exercise.sets.all { it.isDone } }
            ?.id

    /** "1/3" on a row of Change Order: sets done of all (iOS `WorkoutOrderView`). */
    fun orderProgress(resources: Resources, exercise: ActiveWorkout.Exercise): String =
        "${resources.integerText(exercise.sets.count { it.isDone })}/${resources.integerText(exercise.sets.size)}"

    /**
     * How far to scroll so the row from [rowTop] to [rowBottom] sits in the middle of the visible band from [top]
     * to [bottom]; null when it is fully inside already. A row taller than the band goes to its top.
     */
    fun centringScroll(rowTop: Float, rowBottom: Float, top: Float, bottom: Float): Float? {
        if (rowTop >= top && rowBottom <= bottom) return null
        if (rowBottom - rowTop >= bottom - top) return rowTop - top
        return (rowTop + rowBottom) / 2 - (top + bottom) / 2
    }

    // ---- Set rows (D7, D23, D27) ----

    /** One line's values of a set; a right line of a set not split shows the set itself. */
    fun values(set: PlannedSet, side: SetSide): PlannedSet = when (side) {
        SetSide.Whole -> set
        SetSide.Left -> set.left
        SetSide.Right -> set.sides.lastOrNull() ?: set
    }

    /** What was typed on a line; null fields show the suggestion. */
    fun entered(row: ActiveWorkout.SetRow, side: SetSide): PlannedSet {
        if (side != SetSide.Right) return row.entered.left
        val right = row.entered.right
        return PlannedSet(reps = right?.reps, seconds = right?.seconds, weightKg = right?.weightKg)
    }

    /** [entered] with one line changed by [change] (iOS `SetRowView.update`). */
    fun updateEntered(entered: PlannedSet, side: SetSide, change: (PlannedSet) -> PlannedSet): PlannedSet {
        if (side != SetSide.Right) {
            val changed = change(entered)
            return entered.copy(reps = changed.reps, seconds = changed.seconds, weightKg = changed.weightKg)
        }
        val current = entered.right
        val right = change(PlannedSet(reps = current?.reps, seconds = current?.seconds, weightKg = current?.weightKg))
        return entered.copy(right = PlannedSet.Side(reps = right.reps, seconds = right.seconds, weightKg = right.weightKg))
    }

    /** Three fields in a row (weight, reps and time, D27) leave the columns narrow. */
    fun isNarrow(measure: io.github.personan1.trainingloop.core.Measure, weighted: Boolean): Boolean =
        measure == io.github.personan1.trainingloop.core.Measure.RepsAndTime && weighted

    /** "62.5": a weight in [unit], rounded to 0.25 as typed (iOS `WeightInput.displayValue` formatted). */
    fun weight(resources: Resources, kilograms: Double, unit: WeightUnit): String =
        formatWeightNumber(WeightInput.displayValue(kilograms, unit), resources.locale)

    /** "60 × 8", "× 8", "45 s", "25/60 s", "24 × 8\n20 s" or "–" (the Last Time column). */
    fun lastTime(resources: Resources, row: ActiveWorkout.SetRow, side: SetSide, weighted: Boolean, unit: WeightUnit): String {
        val previous = row.previous?.let { values(it, side) } ?: return "–"
        val reps = previous.reps
        val seconds = previous.seconds
        val weight = previous.weightKg
        if (previous.isRepsInTime && reps != null && seconds != null) {
            val time = resources.getString(R.string.common_seconds, seconds)
            if (weight != null && weighted) return "${weight(resources, weight, unit)} × $reps\n$time"
            return "$reps/$time"
        }
        val amount = reps?.toString() ?: seconds?.let { resources.getString(R.string.common_seconds, it) } ?: ""
        if (weight != null && weighted) return "${weight(resources, weight, unit)} × $amount"
        return if (reps != null) "× $amount" else amount
    }

    // ---- Summary (DESIGN V8) ----

    /** Weight × reps of the ticked sets, both sides counted (D23). */
    fun volume(doneItems: List<ActiveWorkout.Item>): Double =
        doneItems.flatMap { it.exercises }.flatMap { it.sets }.sumOf { it.value.volumeKg }

    /** "36.4 t" in a summary tile; pounds and less than a tonne stay whole (iOS `HistoryFormat.totalVolume`). */
    fun totalVolume(resources: Resources, kilograms: Double, unit: WeightUnit): String =
        HistoryFormat.totalVolume(resources, kilograms, unit)

    /** "Legs 8 · Back 6 · Chest 3": ticked sets per primary group, most first; null when none is known. */
    fun groupsLine(resources: Resources, doneItems: List<ActiveWorkout.Item>, lookup: ExerciseLookup): String? {
        val sets = linkedMapOf<MuscleGroup, Int>()
        for (exercise in doneItems.flatMap { it.exercises }) {
            val group = lookup[exercise.exerciseID]?.primaryGroup ?: continue
            sets[group] = (sets[group] ?: 0) + exercise.sets.size
        }
        if (sets.isEmpty()) return null
        return sets.entries
            .sortedWith(compareByDescending<Map.Entry<MuscleGroup, Int>> { it.value }.thenBy { it.key.title(resources) })
            .joinToString(" · ") { "${it.key.title(resources)} ${resources.integerText(it.value)}" }
    }

    /** "Weight", "Weight for 5 reps", "In 60 s" (iOS `RecordMetric.title`). */
    fun metricTitle(resources: Resources, metric: RecordMetric): String = when (metric) {
        RecordMetric.Weight -> resources.getString(R.string.workout_metric_weight)
        is RecordMetric.WeightForReps -> resources.getString(R.string.workout_metric_weight_for_reps, metric.reps)
        RecordMetric.Reps -> resources.getString(R.string.workout_metric_reps)
        RecordMetric.Seconds -> resources.getString(R.string.workout_metric_time)
        RecordMetric.Volume -> resources.getString(R.string.workout_metric_volume)
        is RecordMetric.RepsIn -> resources.getString(R.string.workout_metric_in, resources.secondsText(metric.seconds))
        is RecordMetric.SetVolumeIn -> resources.getString(R.string.workout_metric_in, resources.secondsText(metric.seconds))
    }

    /** "100 kg × 5", "100 kg", "12", "1:30", "2,400 kg" (iOS `WorkoutSummaryView.value(of:)`). */
    fun recordValue(resources: Resources, record: WorkoutRecords.Record, unit: WeightUnit): String {
        val set = record.set ?: PlannedSet()
        return when (record.metric) {
            RecordMetric.Weight -> {
                val weight = resources.weightText(set.weightKg ?: 0.0, unit)
                set.reps?.let { "$weight × $it" } ?: weight
            }
            is RecordMetric.WeightForReps -> resources.weightText(set.weightKg ?: 0.0, unit)
            RecordMetric.Reps -> resources.integerText(set.reps ?: 0)
            RecordMetric.Seconds -> minuteSecondText(set.seconds ?: 0)
            RecordMetric.Volume -> DetailFormat.volume(resources, record.volumeKg ?: 0.0, unit)
            // A split set: the better side holds the record.
            is RecordMetric.RepsIn -> resources.integerText(set.sides.mapNotNull { it.reps }.maxOrNull() ?: 0)
            is RecordMetric.SetVolumeIn -> {
                val side = set.sides.maxByOrNull { it.volumeKg } ?: set
                resources.weightText(side.weightKg ?: 0.0, unit) + " × ${side.reps ?: 0}"
            }
        }
    }

    /** "Squat · Weight". */
    fun recordTitle(resources: Resources, record: WorkoutRecords.Record, lookup: ExerciseLookup): String =
        "${lookup.name(record.exerciseID, resources)} · ${metricTitle(resources, record.metric)}"
}
