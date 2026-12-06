package io.github.personan1.trainingloop.ui.common

import android.content.res.Resources
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.core.os.ConfigurationCompat
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.ExerciseSummary
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.core.estimatedMinutes
import io.github.personan1.trainingloop.core.setCount
import io.github.personan1.trainingloop.workout.formatWeightNumber
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Resources for the formatting helpers below, in a composable. Recomposes when the configuration (language)
 * changes. View models and tests pass `context.resources` / `ApplicationProvider.getApplicationContext()` ones.
 */
@Composable
fun uiResources(): Resources = LocalResources.current

/** The locale the resources are in: numbers and dates follow it, like the iOS `formatted()` calls. */
val Resources.locale: Locale get() = ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()

// ---- Numbers, weight, time (iOS ExerciseTitles.swift: WeightUnit.weightText, RepsInTimeText) ----

/** Swift `Int.formatted()`: "1,234" / "1 234". */
fun Resources.integerText(value: Int): String = NumberFormat.getIntegerInstance(locale).format(value)

/** "62.5" / "137.79": the stored kilograms converted to [unit], up to two decimals, no unit. */
fun Resources.weightNumber(kilograms: Double, unit: WeightUnit): String =
    formatWeightNumber(unit.fromKilograms(kilograms), locale)

/** "62.5 kg" / "137.79 lb" (iOS `WeightUnit.weightText`). Always pass `AppSettingsValues.weightUnit`. */
fun Resources.weightText(kilograms: Double, unit: WeightUnit): String {
    val number = weightNumber(kilograms, unit)
    return when (unit) {
        WeightUnit.Kg -> getString(R.string.common_weight_kg, number)
        WeightUnit.Lb -> getString(R.string.common_weight_lb, number)
    }
}

/** "0:45", "1:30", "75:00": Swift `Duration.formatted(.time(pattern: .minuteSecond))` (iOS `TemplateFormat.duration`). */
fun minuteSecondText(seconds: Int): String {
    val clamped = seconds.coerceAtLeast(0)
    return "%d:%02d".format(Locale.ROOT, clamped / 60, clamped % 60)
}

/** "60 s"; "1:30" from a minute and a half on (iOS `RepsInTimeText.secondsText`, SPEC D27). */
fun Resources.secondsText(seconds: Int): String =
    if (seconds < 90) getString(R.string.common_seconds, seconds) else minuteSecondText(seconds)

/** "25 in 60 s", "16 kg × 25 in 1:30" (iOS `RepsInTimeText.text`, SPEC D27). */
fun Resources.repsInTimeText(value: String, seconds: Int): String =
    getString(R.string.common_reps_in_time, value, secondsText(seconds))

/** "+" on a bodyweight exercise: the weight is added to the body ("+10 kg × 6"). */
fun Equipment.weightSign(): String = if (this == Equipment.Bodyweight) "+" else ""

// ---- Template texts (iOS TemplateParts.swift TemplateFormat; shared with detail, history, workout) ----

object TemplateFormat {
    /** "0:45", "1:30", "12:00". */
    fun duration(seconds: Int): String = minuteSecondText(seconds)

    /** "8", "8–12". */
    fun rangeText(range: IntRange): String =
        if (range.first == range.last) "${range.first}" else "${range.first}–${range.last}"

    /** "8 reps", "1 rep", "8–12 reps". */
    fun reps(resources: Resources, range: IntRange): String =
        if (range.first == range.last) {
            resources.getQuantityString(R.plurals.common_reps, range.first, range.first)
        } else {
            resources.getString(R.string.common_reps_range, rangeText(range))
        }

    /** "3 exercises". */
    fun exercises(resources: Resources, count: Int): String =
        resources.getQuantityString(R.plurals.common_exercises, count, count)

    /** "11 sets". */
    fun sets(resources: Resources, count: Int): String = resources.getQuantityString(R.plurals.common_sets, count, count)

    /** "~25 min". */
    fun minutes(resources: Resources, minutes: Int): String = resources.getString(R.string.common_minutes_approx, minutes)

    /** "3 exercises · 11 sets · ~25 min". */
    fun summary(resources: Resources, definition: TemplateDefinition): String {
        val parts = mutableListOf(exercises(resources, definition.exercises.size), sets(resources, definition.setCount))
        definition.estimatedMinutes?.let { parts += minutes(resources, it) }
        return parts.joinToString(" · ")
    }
}

// ---- Set texts (iOS ExerciseStatsParts.swift StatsFormat; shared with history and the workout summary) ----

object StatsFormat {
    /**
     * "80 kg × 5", "15 reps", "1:30", "+10 kg × 8" for added weight on a bodyweight exercise;
     * "L 14 kg × 10 / R 12 kg × 9" for a split set (D23).
     */
    fun set(resources: Resources, set: PlannedSet, equipment: Equipment, unit: WeightUnit): String {
        if (!set.isSplit) return side(resources, set.left, equipment, unit)
        val sides = set.sides
        return resources.getString(R.string.common_side_left, side(resources, sides[0], equipment, unit)) + " / " +
            resources.getString(R.string.common_side_right, side(resources, sides[1], equipment, unit))
    }

    private fun side(resources: Resources, set: PlannedSet, equipment: Equipment, unit: WeightUnit): String {
        val seconds = set.seconds
        if (set.isRepsInTime && seconds != null) {
            return resources.repsInTimeText(repsValue(resources, set, equipment, unit), seconds)
        }
        if (seconds != null) return TemplateFormat.duration(seconds)
        val reps = set.reps ?: 0
        val weight = set.weightKg
        if (weight == null || !(weight > 0)) return TemplateFormat.reps(resources, reps..reps)
        return equipment.weightSign() + resources.weightText(weight, unit) + " × $reps"
    }

    /** Reps in a set time without the time: "25", "16 kg × 25" (D27). */
    fun repsValue(resources: Resources, set: PlannedSet, equipment: Equipment, unit: WeightUnit): String {
        val reps = set.reps ?: 0
        val weight = set.weightKg
        if (weight == null || !(weight > 0)) return resources.integerText(reps)
        return equipment.weightSign() + resources.weightText(weight, unit) + " × $reps"
    }

    /** A workout's sets in one line: "60 kg × 10 · 70 kg × 5". */
    fun sets(resources: Resources, sets: List<PlannedSet>, equipment: Equipment, unit: WeightUnit): String =
        sets.joinToString(" · ") { set(resources, it, equipment, unit) }

    /** "27 Sep"; the year only when it isn't this one ("27 Sep 2025"). */
    fun date(
        resources: Resources,
        date: Instant,
        now: Instant = Instant.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val day = date.atZone(zone)
        val skeleton = if (day.year == now.atZone(zone).year) "dMMM" else "dMMMy"
        val locale = resources.locale
        return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(day)
    }
}

// ---- Catalog row (iOS ExerciseSummary.line, ExerciseSummary.Best.text; DESIGN V10) ----

/** "Barbell · 14 workouts · 80 kg × 6" or "Barbell · not done yet". */
fun Resources.summaryLine(summary: ExerciseSummary, equipment: Equipment, unit: WeightUnit): String {
    val equipmentTitle = equipment.title(this)
    if (summary.workoutCount <= 0) return "$equipmentTitle · ${getString(R.string.common_not_done_yet)}"
    val parts = mutableListOf(
        equipmentTitle,
        getQuantityString(R.plurals.common_workouts, summary.workoutCount, summary.workoutCount),
    )
    summary.best?.let { parts += bestText(it, equipment, unit) }
    return parts.joinToString(" · ")
}

/** "+10 kg × 6", "15", "1:30", "16 kg × 25 in 60 s". */
fun Resources.bestText(best: ExerciseSummary.Best, equipment: Equipment, unit: WeightUnit): String = when (best) {
    is ExerciseSummary.Best.Weight -> equipment.weightSign() + weightText(best.kg, unit) + " × ${best.reps}"
    is ExerciseSummary.Best.Reps -> integerText(best.reps)
    is ExerciseSummary.Best.Seconds -> minuteSecondText(best.seconds)
    is ExerciseSummary.Best.RepsIn -> {
        val value = best.kg?.let { weightText(it, unit) + " × ${best.reps}" } ?: integerText(best.reps)
        repsInTimeText(value, best.seconds)
    }
}
