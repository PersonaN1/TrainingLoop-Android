package io.github.personan1.trainingloop.workout

import android.content.Context
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.WeightUnit
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

/**
 * Localized texts of the running workout that the controller builds itself: the free workout's name and the
 * lock-screen content (iOS `WorkoutController.activityState`, `planText`, `sideText`). The notification and the
 * screens use the same ones.
 */
interface WorkoutTexts {
    /** "Free Workout": the name of a workout started without a template. */
    fun freeWorkoutName(): String

    /** "Exercise": the name of an exercise that is not in the database. */
    fun unknownExercise(): String

    /** "Superset · next Pull-ups". */
    fun supersetNext(exerciseName: String): String

    /** "L 14 kg × 10 · R 12 kg × 9" (D23). */
    fun splitPlan(left: String, right: String): String

    /** "45 s". */
    fun seconds(seconds: Int): String

    /** "62.5 kg" or "137.5 lb": the stored kilograms in [unit], up to two decimals (iOS `weightText`). */
    fun weight(kilograms: Double, unit: WeightUnit): String
}

/** [WorkoutTexts] from the app's string resources, in the current locale. */
class ResourceWorkoutTexts(context: Context) : WorkoutTexts {
    private val context = context.applicationContext

    override fun freeWorkoutName(): String = context.getString(R.string.workout_free_name)

    override fun unknownExercise(): String = context.getString(R.string.workout_unknown_exercise)

    override fun supersetNext(exerciseName: String): String =
        context.getString(R.string.workout_superset_next, exerciseName)

    override fun splitPlan(left: String, right: String): String = context.getString(R.string.workout_split_plan, left, right)

    override fun seconds(seconds: Int): String = context.getString(R.string.workout_seconds, seconds)

    override fun weight(kilograms: Double, unit: WeightUnit): String {
        val number = formatWeightNumber(unit.fromKilograms(kilograms), Locale.getDefault())
        return when (unit) {
            WeightUnit.Kg -> context.getString(R.string.workout_weight_kg, number)
            WeightUnit.Lb -> context.getString(R.string.workout_weight_lb, number)
        }
    }
}

/**
 * Swift `formatted(.number.precision(.fractionLength(0...2)))`: grouping, up to two decimals, halves to even on
 * the shortest decimal form of the value (as `TextExport` does).
 */
internal fun formatWeightNumber(value: Double, locale: Locale): String {
    val format = NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits = 0
        maximumFractionDigits = 2
    }
    if (!value.isFinite()) return format.format(value)
    return format.format(BigDecimal(value.toString()).setScale(2, RoundingMode.HALF_EVEN))
}
