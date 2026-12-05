package io.github.personan1.trainingloop.core

import java.text.BreakIterator
import java.text.Normalizer
import java.time.Instant
import java.util.Locale

object Limits {
    /** The catalog shows no counter; a hint appears only when adding is refused (SPEC D8). */
    const val maxCustomExercises = 1000
    const val maxTemplates = 100

    /** Exercise, template and workout names (SPEC D15), as in SetLoop. */
    const val maxNameLength = 60

    /** Notes, descriptions and exercise comments (SPEC D15). */
    const val maxNoteLength = 1000

    /** Finished workouts in the history; a warning shows from [historyWarningFrom] (SPEC D16). */
    const val maxWorkouts = 3000
    const val historyWarningFrom = 2900
}

/** Number of characters as Swift counts them (grapheme clusters). */
val String.graphemeCount: Int
    get() {
        val boundaries = BreakIterator.getCharacterInstance().also { it.setText(this) }
        var count = 0
        while (boundaries.next() != BreakIterator.DONE) count++
        return count
    }

/** Swift `prefix(n)`: the first [n] characters (grapheme clusters), or the whole string. */
fun String.graphemePrefix(n: Int): String {
    if (n <= 0) return ""
    val boundaries = BreakIterator.getCharacterInstance().also { it.setText(this) }
    var end = boundaries.first()
    repeat(n) {
        val next = boundaries.next()
        if (next == BreakIterator.DONE) return this
        end = next
    }
    return substring(0, end)
}

/** The name cut to [Limits.maxNameLength] characters. */
val String.cappedName: String get() = capped(Limits.maxNameLength)

/** The note cut to [Limits.maxNoteLength] characters. */
val String.cappedNote: String get() = capped(Limits.maxNoteLength)

private fun String.capped(length: Int): String = graphemePrefix(length)

/**
 * Swift `Character.isWhitespace` of a character (grapheme cluster) starting with [codePoint]: the Unicode White_Space
 * property of its first scalar. Unlike Kotlin's `isWhitespace`, U+001C–U+001F are not whitespace.
 */
internal fun isSwiftWhitespace(codePoint: Int): Boolean = when (codePoint) {
    in 0x09..0x0D, 0x20, 0x85, 0xA0, 0x1680, in 0x2000..0x200A, 0x2028, 0x2029, 0x202F, 0x205F, 0x3000 -> true
    else -> false
}

/** The characters (grapheme clusters) of the string, as Swift iterates a `String`. */
internal val String.graphemes: List<String>
    get() {
        val boundaries = BreakIterator.getCharacterInstance().also { it.setText(this) }
        val result = mutableListOf<String>()
        var start = boundaries.first()
        var end = boundaries.next()
        while (end != BreakIterator.DONE) {
            result.add(substring(start, end))
            start = end
            end = boundaries.next()
        }
        return result
    }

/**
 * Exercise names are unique (SPEC D8). Two names are the same when they differ only in case,
 * "ё"/"е" and other diacritics, or spacing: "Жим лёжа" and " жим  лежа" clash.
 */
object ExerciseName {
    enum class Problem { Empty, Duplicate }

    /**
     * The name as saved: trimmed, with inner runs of spaces collapsed, at most 60 characters.
     * As Swift's `split(whereSeparator: \.isWhitespace)`, it walks characters, so a space with a combining mark
     * on it is one whitespace character and goes as a whole.
     */
    fun cleaned(name: String): String {
        val words = mutableListOf<String>()
        val word = StringBuilder()
        for (character in name.graphemes) {
            if (isSwiftWhitespace(character.codePointAt(0))) {
                if (word.isNotEmpty()) words.add(word.toString())
                word.clear()
            } else {
                word.append(character)
            }
        }
        if (word.isNotEmpty()) words.add(word.toString())
        return words.joinToString(" ").cappedName
    }

    /**
     * The comparison key for uniqueness and search: Swift `folding(options: [.caseInsensitive,
     * .diacriticInsensitive, .widthInsensitive], locale: nil)` of the cleaned name, as Foundation does it
     * (checked against it on macOS), character by character after canonical decomposition:
     * - the first scalar takes its usual width ("Ａ" is "A", "ｶ" is "カ") and full case folding ("ß" and "ẞ" are "ss",
     *   "ﬁ" is "fi", every sigma is "σ", "ı" stays);
     * - the rest of the character loses its nonspacing marks, so "ё" is "е";
     * - halfwidth sound marks "ﾞ" and "ﾟ" go as diacritics after Latin letters and digits but stay after kana and
     *   other CJK letters; at the start of a character they widen;
     * - a character starting with halfwidth katakana keeps the rest as it is: "ｶﾞ" is "カﾞ".
     */
    fun key(name: String): String {
        val decomposed = Normalizer.normalize(cleaned(name), Normalizer.Form.NFD)
        val folded = StringBuilder(decomposed.length)
        for (character in decomposed.graphemes) {
            val first = character.codePointAt(0)
            val rest = character.substring(Character.charCount(first))
            if (first in 0xFF61..0xFF9F) {
                folded.appendCodePoint(widthFolded(first)).append(rest)
                continue
            }
            val base = caseFolded(widthFolded(first))
            folded.append(base)
            val keepsSoundMarks = base.codePointAt(0) >= 0x3000
            rest.codePoints().forEach { codePoint ->
                when {
                    codePoint == 0xFF9E || codePoint == 0xFF9F -> if (keepsSoundMarks) folded.appendCodePoint(codePoint)
                    Character.getType(codePoint) == Character.NON_SPACING_MARK.toInt() -> Unit
                    else -> folded.append(caseFolded(widthFolded(codePoint)))
                }
            }
        }
        return Normalizer.normalize(folded.toString(), Normalizer.Form.NFC)
    }

    /** Unicode full case folding of one code point, without the context rules of `lowercase` (final sigma). */
    private fun caseFolded(codePoint: Int): String {
        if (codePoint == 0x0131) return "\u0131"
        val upper = String(Character.toChars(Character.toLowerCase(codePoint))).uppercase(Locale.ROOT)
        val result = StringBuilder(upper.length)
        upper.codePoints().forEach { result.appendCodePoint(Character.toLowerCase(it)) }
        return result.toString()
    }

    /** The `<wide>` or `<narrow>` decomposition of a halfwidth or fullwidth form; "￣" and the rest as they are. */
    private fun widthFolded(codePoint: Int): Int = when (codePoint) {
        0xFFE3 -> codePoint
        in 0xFF01..0xFFEE -> Normalizer.normalize(String(Character.toChars(codePoint)), Normalizer.Form.NFKC)
            .let { if (it.codePointCount(0, it.length) == 1) it.codePointAt(0) else codePoint }
        else -> codePoint
    }

    /** Why [name] can't be saved, given the names of the other exercises (the edited one excluded). */
    fun problem(name: String, otherNames: Iterable<String>): Problem? {
        val key = key(name)
        if (key.isEmpty()) return Problem.Empty
        if (otherNames.any { key(it) == key }) return Problem.Duplicate
        return null
    }

    /** A free name for a copy: "Name (2)", "Name (3)"…, cut so the suffix fits in 60 characters. */
    fun copyName(of: String, otherNames: Iterable<String>): String {
        val taken = otherNames.map(::key).toSet()
        val base = cleaned(of)
        var number = 2
        while (true) {
            val suffix = " ($number)"
            val candidate = base.graphemePrefix(Limits.maxNameLength - suffix.graphemeCount) + suffix
            if (key(candidate) !in taken) return candidate
            number += 1
        }
    }
}

/**
 * The catalog filter (DESIGN V10): one muscle group, one kind of equipment, only custom ones,
 * only ones done in some workout.
 *
 * Immutable; [copy] stands for Swift's property assignment, including `group`'s `didSet`: assigning a group,
 * even the same one, drops a [muscle] of another group.
 */
class ExerciseFilter private constructor(
    val group: MuscleGroup?,
    /** A target muscle of [group]; only with a group chosen. */
    val muscle: Muscle?,
    val equipment: Equipment?,
    val onlyCustom: Boolean,
    val onlyDone: Boolean,
    @Suppress("UNUSED_PARAMETER") asGiven: Unit,
) {
    constructor(
        group: MuscleGroup? = null,
        muscle: Muscle? = null,
        equipment: Equipment? = null,
        onlyCustom: Boolean = false,
        onlyDone: Boolean = false,
    ) : this(group, if (muscle?.group == group) muscle else null, equipment, onlyCustom, onlyDone, Unit)

    /**
     * Swift's assignment of the plain properties, group kept. Like Swift's `muscle`, any muscle is stored as given,
     * even one of another group.
     */
    fun copy(
        muscle: Muscle? = this.muscle,
        equipment: Equipment? = this.equipment,
        onlyCustom: Boolean = this.onlyCustom,
        onlyDone: Boolean = this.onlyDone,
    ): ExerciseFilter = ExerciseFilter(group, muscle, equipment, onlyCustom, onlyDone, Unit)

    /**
     * Swift's assignment of [group] (the other values as in the plain [copy]), then its `didSet`, which runs on every
     * assignment, the same group included: a [muscle] of another group is dropped.
     */
    fun copy(
        group: MuscleGroup?,
        muscle: Muscle? = this.muscle,
        equipment: Equipment? = this.equipment,
        onlyCustom: Boolean = this.onlyCustom,
        onlyDone: Boolean = this.onlyDone,
    ): ExerciseFilter {
        val keptMuscle = if (muscle != null && muscle.group != group) null else muscle
        return ExerciseFilter(group, keptMuscle, equipment, onlyCustom, onlyDone, Unit)
    }

    /** Number of active conditions, for "Filter (N)". */
    val activeCount: Int
        get() = (if (group == null) 0 else 1) + (if (muscle == null) 0 else 1) + (if (equipment == null) 0 else 1) +
            (if (onlyCustom) 1 else 0) + (if (onlyDone) 1 else 0)

    val isActive: Boolean get() = activeCount > 0

    /** Filters by the primary group, like statistics, then by its target muscles (SPEC D9). */
    fun matches(
        primaryGroup: MuscleGroup,
        muscles: List<Muscle> = emptyList(),
        equipment: Equipment,
        isCustom: Boolean,
        isDone: Boolean = false,
    ): Boolean {
        if (group != null && group != primaryGroup) return false
        if (muscle != null && muscle !in muscles) return false
        val wanted = this.equipment
        if (wanted != null && wanted != equipment) return false
        if (onlyCustom && !isCustom) return false
        if (onlyDone && !isDone) return false
        return true
    }

    override fun equals(other: Any?): Boolean =
        other is ExerciseFilter && group == other.group && muscle == other.muscle && equipment == other.equipment &&
            onlyCustom == other.onlyCustom && onlyDone == other.onlyDone

    override fun hashCode(): Int = listOf(group, muscle, equipment, onlyCustom, onlyDone).hashCode()

    override fun toString(): String =
        "ExerciseFilter(group=$group, muscle=$muscle, equipment=$equipment, onlyCustom=$onlyCustom, onlyDone=$onlyDone)"
}

object ExerciseSearch {
    /**
     * Every word of the query occurs in one of the names. Built-in exercises pass their name
     * in each language, so "squat" finds «Присед» in the Russian interface too.
     */
    fun matches(query: String, names: List<String>): Boolean {
        val words = ExerciseName.key(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return true
        val keys = names.map(ExerciseName::key)
        return keys.any { key -> words.all { key.contains(it) } }
    }
}

/** One recorded set, as far as the catalog row needs it. */
data class PerformedSet(
    val reps: Int? = null,
    val seconds: Int? = null,
    val weightKg: Double? = null,
    val workoutStartedAt: Instant,
)

/** "N workouts · best result" under the name in the catalog (DESIGN V10). */
data class ExerciseSummary(
    val workoutCount: Int,
    val best: Best?,
) {
    sealed interface Best {
        /** Heaviest real set; ties go to more reps. */
        data class Weight(val kg: Double, val reps: Int) : Best

        data class Reps(val reps: Int) : Best

        data class Seconds(val seconds: Int) : Best

        /** Reps in a set time (D27): the best set of the most done time; [kg] when it had weight. */
        data class RepsIn(val reps: Int, val seconds: Int, val kg: Double?) : Best
    }

    constructor(sets: List<PerformedSet>, measure: Measure) :
        this(sets.map { it.workoutStartedAt }.toSet().size, best(sets, measure))

    private companion object {
        fun best(sets: List<PerformedSet>, measure: Measure): Best? = when (measure) {
            Measure.Time -> sets.mapNotNull { it.seconds }.maxOrNull()?.let { Best.Seconds(it) }
            Measure.RepsAndTime -> bestRepsIn(sets)
            Measure.Reps -> {
                val weighted = sets.mapNotNull { set ->
                    val kg = set.weightKg
                    val reps = set.reps
                    if (kg == null || !(kg > 0) || reps == null) null else kg to reps
                }
                val top = weighted.maxWithOrNull(compareBy<Pair<Double, Int>>({ it.first }, { it.second }))
                if (top != null) {
                    Best.Weight(kg = top.first, reps = top.second)
                } else {
                    sets.mapNotNull { it.reps }.maxOrNull()?.let { Best.Reps(it) }
                }
            }
        }

        private class TimeCount(val seconds: Int, val count: Int, val last: Instant)

        private fun bestRepsIn(sets: List<PerformedSet>): Best? {
            val timed = sets.filter { it.reps != null && it.seconds != null }
            // As the chart's first chip: most done, of equals the latest, then the shortest.
            val counts = timed.groupBy { it.seconds ?: 0 }.map { (seconds, ofTime) ->
                TimeCount(
                    seconds = seconds,
                    count = ofTime.map { it.workoutStartedAt }.toSet().size,
                    last = ofTime.maxOfOrNull { it.workoutStartedAt } ?: Instant.MIN,
                )
            }
            val seconds = counts.maxWithOrNull(
                compareBy<TimeCount>({ it.count }, { it.last }, { -it.seconds }),
            )?.seconds ?: return null
            val ofTime = timed.filter { it.seconds == seconds }
            val top = ofTime.maxWithOrNull(
                compareBy<PerformedSet>({ WorkoutVolume.of(it.weightKg, it.reps) }, { it.reps ?: 0 }),
            ) ?: return null
            val kg = top.weightKg
            return Best.RepsIn(reps = top.reps ?: 0, seconds = seconds, kg = if (kg != null && kg > 0) kg else null)
        }
    }
}
