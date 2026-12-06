package io.github.personan1.trainingloop.ui.templates

import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.SetRanges
import io.github.personan1.trainingloop.core.WeightInput
import io.github.personan1.trainingloop.core.WeightUnit
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

/** What the controls of one side hold (iOS `SetSheet.SideInput`). */
data class SideInput(val reps: Int, val minutes: Int, val seconds: Int, val weightText: String) {
    val timeTotal: Int get() = minutes * 60 + seconds

    /** SPEC D15: reps 1–999, time 1 s – 59:59. */
    fun isValid(hasReps: Boolean, hasTime: Boolean): Boolean =
        (!hasReps || reps in SetRanges.reps) && (!hasTime || timeTotal in SetRanges.seconds)

    fun withReps(value: Int) = copy(reps = value.coerceIn(SetRanges.reps))

    companion object {
        /** A new set starts at 10 reps and 45 s when it has no value of its own. */
        fun of(reps: Int?, seconds: Int?, weightKg: Double?, unit: WeightUnit, locale: Locale): SideInput {
            val time = seconds ?: 45
            return SideInput(
                reps = reps ?: 10,
                minutes = time / 60,
                seconds = time % 60,
                weightText = weightKg?.let { weightFieldText(it, unit, locale) } ?: "",
            )
        }

        /** No grouping: "1,102.5" would not read back as a number. Up to two decimals in [unit]. */
        fun weightFieldText(kilograms: Double, unit: WeightUnit, locale: Locale): String {
            val value = WeightInput.displayValue(kilograms, unit)
            val format = NumberFormat.getNumberInstance(locale).apply {
                isGroupingUsed = false
                minimumFractionDigits = 0
                maximumFractionDigits = 2
            }
            return format.format(BigDecimal(value.toString()).setScale(2, RoundingMode.HALF_EVEN))
        }

        /** What the weight field accepts while typing: digits and one decimal separator, a few characters. */
        fun acceptsWeightText(text: String): Boolean {
            if (text.length > MAX_WEIGHT_CHARS) return false
            var separators = 0
            for (char in text) {
                when {
                    char.isDigit() -> Unit
                    char == '.' || char == ',' -> separators++
                    else -> return false
                }
            }
            return separators <= 1
        }

        private const val MAX_WEIGHT_CHARS = 7
    }
}

/**
 * The working copy of the set sheet (iOS `SetSheet`, SPEC D4, D15, D23, D27): reps or time and weight, one side or
 * a split into L and R. [isDone] is a set of a finished workout (History's record editor): an empty weight is no
 * weight there, and reps in a set time are kept.
 */
data class SetSheetDraft(
    val measure: Measure,
    val weighted: Boolean,
    val isDone: Boolean,
    val bothSides: Boolean,
    val left: SideInput,
    val right: SideInput,
    val isSplit: Boolean,
) {
    /** Reps in a set time plan the time only; the reps are the result, kept once the set is done (D27). */
    val hasReps: Boolean get() = if (measure == Measure.RepsAndTime) isDone else measure.recordsReps
    val hasTime: Boolean get() = measure.recordsSeconds

    val isValid: Boolean
        get() = left.isValid(hasReps, hasTime) && (!isSplit || right.isValid(hasReps, hasTime))

    fun result(unit: WeightUnit): PlannedSet {
        var set = values(left, unit).copy(bothSides = bothSides)
        if (isSplit) {
            val side = values(right, unit)
            set = set.copy(right = PlannedSet.Side(reps = side.reps, seconds = side.seconds, weightKg = side.weightKg))
        }
        return set
    }

    private fun values(input: SideInput, unit: WeightUnit) = PlannedSet(
        reps = if (hasReps) input.reps else null,
        seconds = if (hasTime) input.timeTotal else null,
        weightKg = if (weighted) WeightInput.kilograms(input.weightText, unit) else null,
    )

    /** Plain values for `rememberSaveable`: the sheet keeps what was typed across rotation or a theme change. */
    fun toSaveable(): List<Any> = listOf(
        measure.name, weighted, isDone, bothSides, isSplit,
        left.reps, left.minutes, left.seconds, left.weightText,
        right.reps, right.minutes, right.seconds, right.weightText,
    )

    companion object {
        /** Reads back [toSaveable]. */
        fun fromSaveable(values: List<Any>): SetSheetDraft = SetSheetDraft(
            measure = Measure.valueOf(values[0] as String),
            weighted = values[1] as Boolean,
            isDone = values[2] as Boolean,
            bothSides = values[3] as Boolean,
            isSplit = values[4] as Boolean,
            left = SideInput(values[5] as Int, values[6] as Int, values[7] as Int, values[8] as String),
            right = SideInput(values[9] as Int, values[10] as Int, values[11] as Int, values[12] as String),
        )

        fun of(
            set: PlannedSet,
            measure: Measure,
            weighted: Boolean,
            isDone: Boolean,
            bothSides: Boolean,
            unit: WeightUnit,
            locale: Locale,
        ): SetSheetDraft {
            // A set not split yet starts both sides alike.
            val right = set.sides.last()
            return SetSheetDraft(
                measure = measure,
                weighted = weighted,
                isDone = isDone,
                bothSides = bothSides,
                left = SideInput.of(set.reps, set.seconds, set.weightKg, unit, locale),
                right = SideInput.of(right.reps, right.seconds, right.weightKg, unit, locale),
                isSplit = bothSides && set.isSplit,
            )
        }
    }
}
