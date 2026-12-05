package io.github.personan1.trainingloop.core

import io.github.personan1.trainingloop.core.generated.ExportStrings
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sign

/**
 * A template, a workout or a period as plain text for a messenger (SPEC D12, TECH T11).
 * Words come from the `Export` String Catalog ([ExportStrings]) in the given locale's language; weights in [unit].
 */
class TextExport(
    val unit: WeightUnit,
    val locale: Locale,
    val calendar: CoreCalendar = CoreCalendar.current(locale),
    private val exercise: (UUID) -> ExerciseInfo,
) {
    /** What the text needs to know about an exercise. */
    data class ExerciseInfo(
        val name: String,
        /** Bodyweight equipment: a weight is added to the body, "+5 kg × 6". */
        val addsWeight: Boolean,
    )

    /** A finished workout: its exercises and done sets as a definition, like the record editor. */
    data class Workout(
        val name: String,
        val startedAt: Instant,
        val durationSeconds: Int,
        val note: String,
        val definition: TemplateDefinition,
        /** Comments of the exercises in `definition.exercises` order; empty for none. */
        val exerciseNotes: List<String> = emptyList(),
    )

    private val language: CoreLanguage = CoreLanguage.fromLocale(locale)

    /** Dates and durations in the full locale, region included, as ICU writes them on iOS. */
    private val formats: ExportFormats = ExportFormats.forLocale(locale)

    // Texts

    /** "Legs + Pull-ups", "5 exercises · 15 sets · ~40 min", then the exercises with planned sets and rests. */
    fun template(name: String, definition: TemplateDefinition): String {
        val summary = mutableListOf(
            localized("%lld exercises", definition.exercises.size),
            localized("%lld sets", definition.setCount),
        )
        definition.estimatedMinutes?.let { summary.add(localized("~%lld min", it)) }
        val blocks = definition.items.map { item ->
            when (item) {
                is TemplateItem.Exercise -> {
                    val exercise = item.exercise
                    exerciseLine(exercise, planned = true) +
                        (if (exercise.restSeconds > 0) " · " + localized("rest %@", clock(exercise.restSeconds)) else "")
                }
                is TemplateItem.Superset -> {
                    val superset = item.superset
                    val rounds = superset.exercises.maxOfOrNull { it.sets.size } ?: 0
                    val header = listOf(
                        localized("Superset"),
                        localized("%lld rounds", rounds),
                        localized("rest %@ / %@", clock(superset.restWithinSeconds), clock(superset.restAfterSeconds)),
                    )
                    (listOf(header.joinToString(" · ")) +
                        superset.exercises.map { "– " + exerciseLine(it, planned = true) }).joinToString("\n")
                }
            }
        }
        return (listOf(name + "\n" + summary.joinToString(" · ")) + blocks).joinToString("\n\n")
    }

    /** Name; "Wed, 14 October 2026 · 18:05 · 52 min"; every exercise with every done set; totals and the note. */
    fun workout(workout: Workout): String = workoutBody(workout, withYear = true)

    /**
     * "TrainingLoop · 1–31 October 2026", the period's totals, then the workouts oldest first.
     * [interval] is the chosen period; null means all of them: from the first workout to the last.
     */
    fun period(workouts: List<Workout>, interval: DateInterval?): String {
        val sorted = workouts.sortedBy { it.startedAt }
        var header = "TrainingLoop"
        val first = sorted.firstOrNull()?.startedAt
        val last = sorted.lastOrNull()?.startedAt
        if (first != null && last != null) {
            val start = interval?.start ?: first
            // The interval's end is exclusive: its last day is the one before.
            val end = interval?.let { maxOf(it.start, it.end.minusSeconds(1)) } ?: last
            header += " · " + dayRange(start, end)
        }
        val totals = mutableListOf(
            localized("%lld workouts", sorted.size),
            duration(sorted.sumOf { it.durationSeconds }),
        )
        val volume = sorted.fold(0.0) { sum, workout -> sum + volume(workout.definition) }
        if (volume > 0) totals.add(wholeWeight(volume))
        val spansYears = sorted.firstOrNull()?.let { firstWorkout ->
            sorted.any { !calendar.isSame(CoreCalendar.Unit.Year, it.startedAt, firstWorkout.startedAt) }
        } ?: false
        val bodies = sorted.map { "———\n" + workoutBody(it, withYear = spansYears) }
        return (listOf(header + "\n" + totals.joinToString(" · ")) + bodies).joinToString("\n\n")
    }

    // Parts

    private fun workoutBody(workout: Workout, withYear: Boolean): String {
        val definition = workout.definition
        val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).withZone(calendar.zone)
        val whenParts = listOf(
            day(workout.startedAt, withYear),
            time.format(workout.startedAt),
            duration(workout.durationSeconds),
        )
        var index = 0

        /** The exercise's line, then its comment, if any, on the next line. */
        fun line(exercise: TemplateExercise): String {
            val note = if (index < workout.exerciseNotes.size) workout.exerciseNotes[index].trim() else ""
            index += 1
            return exerciseLine(exercise, planned = false) + (if (note.isEmpty()) "" else "\n  $note")
        }
        val blocks = definition.items.map { item ->
            when (item) {
                is TemplateItem.Exercise -> line(item.exercise)
                is TemplateItem.Superset ->
                    (listOf(localized("Superset")) + item.superset.exercises.map { "– " + line(it) })
                        .joinToString("\n")
            }
        }
        val totals = mutableListOf(
            localized("%lld exercises", definition.exercises.size),
            localized("%lld sets", definition.setCount),
        )
        val volume = volume(definition)
        if (volume > 0) totals.add(wholeWeight(volume))
        var tail = localized("Total: %@", totals.joinToString(" · "))
        val note = workout.note.trim()
        if (note.isNotEmpty()) tail += "\n" + localized("Note: %@", note)
        return (listOf(workout.name + "\n" + whenParts.joinToString(" · ")) + blocks + listOf(tail))
            .joinToString("\n\n")
    }

    /** "Romanian Deadlift: 80 kg × 10, 80 kg × 8". A template's identical sets fold: "4 × 8 · 60 kg", "3 sets". */
    private fun exerciseLine(item: TemplateExercise, planned: Boolean): String {
        val info = exercise(item.exerciseID)
        val first = item.sets.firstOrNull()
        val sets = when {
            first == null -> "—"
            planned && item.sets.all { it == first } -> {
                val parts = mutableListOf<String>()
                val value = value(first)
                if (value != null) {
                    parts.add("${item.sets.size} × $value")
                } else {
                    parts.add(localized("%lld sets", item.sets.size))
                }
                first.weightKg?.let { parts.add(signedWeight(it, info.addsWeight)) }
                parts.joinToString(" · ")
            }
            else -> item.sets.joinToString(", ") { set(it, info.addsWeight) }
        }
        return "${info.name}: $sets"
    }

    /**
     * "80 kg × 10", "+5 kg × 6", "8", "0:45", "60 kg"; "—" for a set with nothing in it.
     * A split set: "L 14 kg × 10 / R 12 kg × 9" (D23).
     */
    private fun set(set: PlannedSet, adds: Boolean): String {
        val sides = set.sides
        if (!set.isSplit) return side(set.left, adds)
        return localized("L %@", side(sides[0], adds)) + " / " + localized("R %@", side(sides[1], adds))
    }

    private fun side(set: PlannedSet, adds: Boolean): String {
        val weight = set.weightKg?.let { signedWeight(it, adds) }
        val value = value(set)
        return when {
            weight != null && value != null -> "$weight × $value"
            weight != null -> weight
            value != null -> value
            else -> "—"
        }
    }

    /** Reps or time of a set. */
    private fun value(set: PlannedSet): String? {
        val reps = set.reps
        val seconds = set.seconds
        if (reps != null && seconds != null) return localized("%@ in %@", integer(reps.toLong()), clock(seconds))
        if (seconds != null) return clock(seconds)
        return reps?.let { integer(it.toLong()) }
    }

    private fun signedWeight(kilograms: Double, adds: Boolean): String = (if (adds) "+" else "") + weight(kilograms)

    /**
     * "62.5 kg", up to two decimals. As ICU, halves round to even on the shortest decimal form of the value,
     * not on its binary one: 2.675 is "2.68".
     */
    private fun weight(kilograms: Double): String {
        val format = NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 0
            maximumFractionDigits = 2
        }
        val value = unit.fromKilograms(kilograms)
        val rounded = BigDecimal(value.toString()).setScale(2, RoundingMode.HALF_EVEN)
        return unitText(format.format(rounded))
    }

    /** "4,220 kg" for totals. */
    private fun wholeWeight(kilograms: Double): String {
        val value = unit.fromKilograms(kilograms)
        // Swift `rounded()`: to the nearest, halves away from zero.
        val rounded = sign(value) * floor(abs(value) + 0.5)
        val format = NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 0
            maximumFractionDigits = 0
        }
        return unitText(format.format(rounded))
    }

    private fun unitText(value: String): String = when (unit) {
        WeightUnit.Kg -> localized("%@ kg", value)
        WeightUnit.Lb -> localized("%@ lb", value)
    }

    /** A whole number with the locale's grouping, Swift `formatted(.number.locale(locale))`. */
    private fun integer(value: Long): String {
        return NumberFormat.getIntegerInstance(locale).format(value)
    }

    /** "0:45", "1:30". */
    private fun clock(seconds: Int): String = "${seconds / 60}:" + String.format(Locale.ROOT, "%02d", seconds % 60)

    /** "52 min", "1 hr, 5 min": Swift's abbreviated `Duration.UnitsFormatStyle` of hours and minutes. */
    private fun duration(seconds: Int): String {
        val minutes = max(0, seconds) / 60
        return formats.duration(minutes / 60, minutes % 60)
    }

    /** "Wed, 14 October 2026"; the weekday, day and wide month (and year) in the locale's order. */
    private fun day(date: Instant, withYear: Boolean): String {
        val text = formats.day(calendar.localDate(date), withYear)
        // Swift `prefix(1).uppercased()`: without the locale's rules.
        val first = text.graphemePrefix(1)
        return first.uppercase(Locale.ROOT) + text.substring(first.length)
    }

    /** "1–31 October 2026", "1—31 октября 2026 г."; one day alone when the period is a day. */
    private fun dayRange(start: Instant, end: Instant): String =
        formats.dayRange(calendar.localDate(start), calendar.localDate(maxOf(start, end)))

    private fun volume(definition: TemplateDefinition): Double =
        definition.exercises.flatMap { it.sets }.fold(0.0) { sum, set -> sum + set.volumeKg }

    private fun localized(key: String, vararg args: Any?): String = ExportStrings.format(key, language, *args)
}
