package io.github.personan1.trainingloop.core

import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

/** The exercise's or the superset's ID. */
val TemplateItem.id: UUID
    get() = when (this) {
        is TemplateItem.Exercise -> exercise.id
        is TemplateItem.Superset -> superset.id
    }

val TemplateItem.isSuperset: Boolean get() = this is TemplateItem.Superset

val TemplateItem.exercises: List<TemplateExercise>
    get() = when (this) {
        is TemplateItem.Exercise -> listOf(exercise)
        is TemplateItem.Superset -> superset.exercises
    }

/** A newly added exercise (SPEC D4): one set of 10 reps or 45 s, no weight; more are a tap away. */
fun TemplateExercise.Companion.new(exerciseID: UUID, measure: Measure, restSeconds: Int): TemplateExercise =
    TemplateExercise(exerciseID = exerciseID, sets = listOf(PlannedSet.default(measure)), restSeconds = restSeconds)

/**
 * The same exercise with fresh IDs, for "Duplicate". Swift `copy()`; renamed because the data class
 * `copy()` keeps the ID.
 */
internal fun TemplateExercise.duplicated(): TemplateExercise =
    TemplateExercise(exerciseID = exerciseID, sets = sets, restSeconds = restSeconds)

fun PlannedSet.Companion.default(measure: Measure): PlannedSet = when (measure) {
    Measure.Reps -> PlannedSet(reps = 10)
    Measure.Time -> PlannedSet(seconds = 45)
    // The reps are the result; a template plans the time only (D27).
    Measure.RepsAndTime -> PlannedSet(seconds = 60)
}

/** Something to record: an empty set can't be ticked from the lock screen (D7). */
val PlannedSet.hasValue: Boolean get() = reps != null || seconds != null || weightKg != null

// MARK: Editing (DESIGN V6)

/** Swift `TemplateDefinition.MergeError`. */
sealed class MergeError : Exception() {
    /** Fewer than two exercises, or the selection isn't a run of neighbouring items. */
    data object NotContiguous : MergeError()

    /** The selection already is one whole superset. */
    data object AlreadySuperset : MergeError()
}

/**
 * "Merge into Superset" (SPEC D3): neighbouring top-level items become one superset.
 * A selected superset brings all its exercises; the first selected superset keeps its rests.
 *
 * @throws MergeError
 */
fun TemplateDefinition.mergeIntoSuperset(
    itemIDs: Set<UUID>,
    restWithinSeconds: Int,
    restAfterSeconds: Int,
): TemplateDefinition {
    val positions = items.indices.filter { items[it].id in itemIDs }
    if (positions.size != itemIDs.size || positions.isEmpty()) throw MergeError.NotContiguous
    val first = positions.first()
    val last = positions.last()
    if (last - first + 1 != positions.size) throw MergeError.NotContiguous
    val selected = items.subList(first, last + 1)
    val members = selected.flatMap { it.exercises }
    if (members.size < 2) throw MergeError.NotContiguous
    if (selected.size == 1) throw MergeError.AlreadySuperset

    val existing = selected.firstNotNullOfOrNull { (it as? TemplateItem.Superset)?.superset }
    val superset = TemplateSuperset(
        id = existing?.id ?: UUID.randomUUID(),
        exercises = members,
        restWithinSeconds = existing?.restWithinSeconds ?: restWithinSeconds,
        restAfterSeconds = existing?.restAfterSeconds ?: restAfterSeconds,
    )
    return copy(items = items.subList(0, first) + TemplateItem.Superset(superset) + items.subList(last + 1, items.size))
}

/** "Split": the superset's exercises become separate items, with their own rests. */
fun TemplateDefinition.splitSuperset(id: UUID): TemplateDefinition {
    val index = items.indexOfFirst { it.id == id }
    if (index < 0) return this
    val superset = (items[index] as? TemplateItem.Superset)?.superset ?: return this
    return copy(
        items = items.subList(0, index) + superset.exercises.map { TemplateItem.Exercise(it) } +
            items.subList(index + 1, items.size),
    )
}

/** Removes an exercise; a superset left with one exercise turns back into a plain one. */
fun TemplateDefinition.removeExercise(id: UUID): TemplateDefinition {
    for (index in items.indices) {
        when (val item = items[index]) {
            is TemplateItem.Exercise -> if (item.exercise.id == id) {
                return copy(items = items.filterIndexed { i, _ -> i != index })
            }
            is TemplateItem.Superset -> if (item.superset.exercises.any { it.id == id }) {
                val superset = item.superset.copy(exercises = item.superset.exercises.filter { it.id != id })
                val replacement = if (superset.exercises.size == 1) {
                    TemplateItem.Exercise(superset.exercises[0])
                } else {
                    TemplateItem.Superset(superset)
                }
                return copy(items = items.replacing(index, replacement))
            }
        }
    }
    return this
}

/** Puts a copy right after the exercise, inside its superset if it's in one. */
fun TemplateDefinition.duplicateExercise(id: UUID): TemplateDefinition {
    for (index in items.indices) {
        when (val item = items[index]) {
            is TemplateItem.Exercise -> if (item.exercise.id == id) {
                val result = items.toMutableList()
                result.add(index + 1, TemplateItem.Exercise(item.exercise.duplicated()))
                return copy(items = result)
            }
            is TemplateItem.Superset -> {
                val position = item.superset.exercises.indexOfFirst { it.id == id }
                if (position < 0) continue
                val exercises = item.superset.exercises.toMutableList()
                exercises.add(position + 1, exercises[position].duplicated())
                return copy(items = items.replacing(index, TemplateItem.Superset(item.superset.copy(exercises = exercises))))
            }
        }
    }
    return this
}

/**
 * "Replace" (SPEC D6): another exercise in the same place. The sets stay; when the type differs,
 * each set gets the new type's default value and keeps its weight.
 */
fun TemplateDefinition.replaceExercise(id: UUID, exerciseID: UUID, measure: Measure): TemplateDefinition =
    updateExercise(id) { exercise ->
        exercise.copy(
            exerciseID = exerciseID,
            sets = exercise.sets.map { set ->
                val fits = if (measure.recordsSeconds) set.seconds != null else set.reps != null
                if (fits) {
                    set.fitted(measure, weighted = true, bothSides = set.bothSides)
                } else {
                    PlannedSet.default(measure).copy(weightKg = set.weightKg)
                }
            },
        )
    }

fun TemplateDefinition.updateExercise(id: UUID, change: (TemplateExercise) -> TemplateExercise): TemplateDefinition {
    for (index in items.indices) {
        when (val item = items[index]) {
            is TemplateItem.Exercise -> if (item.exercise.id == id) {
                return copy(items = items.replacing(index, TemplateItem.Exercise(change(item.exercise))))
            }
            is TemplateItem.Superset -> {
                val position = item.superset.exercises.indexOfFirst { it.id == id }
                if (position < 0) continue
                val exercises = item.superset.exercises.replacing(position, change(item.superset.exercises[position]))
                return copy(items = items.replacing(index, TemplateItem.Superset(item.superset.copy(exercises = exercises))))
            }
        }
    }
    return this
}

fun TemplateDefinition.updateSuperset(id: UUID, change: (TemplateSuperset) -> TemplateSuperset): TemplateDefinition {
    val index = items.indexOfFirst { it.id == id }
    if (index < 0) return this
    val superset = (items[index] as? TemplateItem.Superset)?.superset ?: return this
    return copy(items = items.replacing(index, TemplateItem.Superset(change(superset))))
}

/** "Add Exercises" from a superset's menu: they go to the end of it. */
fun TemplateDefinition.appendExercises(exercises: List<TemplateExercise>, toSuperset: UUID): TemplateDefinition =
    updateSuperset(toSuperset) { it.copy(exercises = it.exercises + exercises) }

/** "Remove from Superset": the exercise goes right after its superset as a plain one. */
fun TemplateDefinition.takeOutOfSuperset(exerciseID: UUID): TemplateDefinition {
    val index = items.indexOfFirst { item -> item.isSuperset && item.exercises.any { it.id == exerciseID } }
    if (index < 0) return this
    val superset = (items[index] as? TemplateItem.Superset)?.superset ?: return this
    val exercise = superset.exercises.firstOrNull { it.id == exerciseID } ?: return this
    val remaining = superset.copy(exercises = superset.exercises.filter { it.id != exerciseID })
    val rest: TemplateItem = if (remaining.exercises.size == 1) {
        TemplateItem.Exercise(remaining.exercises[0])
    } else {
        TemplateItem.Superset(remaining)
    }
    return copy(
        items = items.subList(0, index) + listOf(rest, TemplateItem.Exercise(exercise)) +
            items.subList(index + 1, items.size),
    )
}

/** The superset an exercise is in; null for a plain exercise. */
fun TemplateDefinition.supersetID(containing: UUID): UUID? =
    items.firstOrNull { item -> item.isSuperset && item.exercises.any { it.id == containing } }?.id

/**
 * "Merge into Superset" with exercises selected one by one (select mode, DESIGN V6).
 * An exercise of a superset brings the whole superset.
 *
 * Swift `mergeIntoSuperset(exerciseIDs:…)`; renamed because Kotlin can't overload on the label alone.
 *
 * @throws MergeError
 */
fun TemplateDefinition.mergeExercisesIntoSuperset(
    exerciseIDs: Set<UUID>,
    restWithinSeconds: Int,
    restAfterSeconds: Int,
): TemplateDefinition {
    val itemIDs = items.filter { item -> item.exercises.any { it.id in exerciseIDs } }.map { it.id }.toSet()
    return mergeIntoSuperset(itemIDs, restWithinSeconds = restWithinSeconds, restAfterSeconds = restAfterSeconds)
}

/**
 * Drag in select mode, where every exercise is its own row (DESIGN V6).
 * Moved exercises keep their superset while they stay next to it, so a superset can be reordered;
 * dropped between two exercises of a superset, they join it; anywhere else they become plain.
 *
 * [fromOffsets] is Swift's `IndexSet`: the row indices, in any order.
 */
fun TemplateDefinition.moveExercises(fromOffsets: Iterable<Int>, toOffset: Int): TemplateDefinition {
    data class Row(val exercise: TemplateExercise, val group: UUID?)

    val source = fromOffsets.toSortedSet().toList()
    val rows = items.flatMap { item ->
        item.exercises.map { Row(it, if (item.isSuperset) item.id else null) }
    }.toMutableList()
    val ownGroups = source.map { rows[it].group }.toSet()
    val start = toOffset - source.count { it < toOffset }
    val moved = source.map { rows[it] }
    for (index in source.reversed()) rows.removeAt(index)
    rows.addAll(start, moved)
    val end = start + source.size
    val before = if (start > 0) rows[start - 1].group else null
    val after = if (end < rows.size) rows[end].group else null
    val own = ownGroups.singleOrNull()
    val group: UUID? = when {
        ownGroups.size == 1 && own != null && (before == own || after == own) -> own
        before != null && before == after -> before
        else -> null
    }
    for (index in start until end) rows[index] = rows[index].copy(group = group)

    val supersets = items.mapNotNull { (it as? TemplateItem.Superset)?.superset }.associateBy { it.id }
    val rebuilt = mutableListOf<TemplateItem>()
    val used = mutableSetOf<UUID>()
    var index = 0
    while (index < rows.size) {
        val id = rows[index].group
        val template = id?.let { supersets[it] }
        if (id == null || template == null) {
            rebuilt.add(TemplateItem.Exercise(rows[index].exercise))
            index += 1
            continue
        }
        val run = mutableListOf<TemplateExercise>()
        while (index < rows.size && rows[index].group == id) {
            run.add(rows[index].exercise)
            index += 1
        }
        if (run.size == 1) {
            rebuilt.add(TemplateItem.Exercise(run[0]))
        } else {
            // A superset split in two by a drag keeps its ID only once.
            val superset = TemplateSuperset(
                id = if (id in used) UUID.randomUUID() else id,
                exercises = run,
                restWithinSeconds = template.restWithinSeconds,
                restAfterSeconds = template.restAfterSeconds,
            )
            used.add(id)
            rebuilt.add(TemplateItem.Superset(superset))
        }
    }
    return copy(items = rebuilt)
}

private fun <T> List<T>.replacing(index: Int, element: T): List<T> =
    toMutableList().also { it[index] = element }

// MARK: Summary (DESIGN V5)

val TemplateDefinition.setCount: Int get() = exercises.sumOf { it.sets.size }

/** Seconds per set in the duration estimate (DESIGN V5). */
val TemplateDefinition.Companion.secondsPerSet: Int get() = 40

/** Sets × ~40 s plus the template's rests. No rest after the very last set. */
val TemplateDefinition.estimatedSeconds: Int
    get() {
        var total = setCount * TemplateDefinition.secondsPerSet
        for (item in items) {
            when (item) {
                is TemplateItem.Exercise -> total += item.exercise.sets.size * item.exercise.restSeconds
                is TemplateItem.Superset -> {
                    val superset = item.superset
                    val rounds = superset.exercises.maxOfOrNull { it.sets.size } ?: 0
                    for (round in 0 until rounds) {
                        val inRound = superset.exercises.count { it.sets.size > round }
                        total += (inRound - 1) * superset.restWithinSeconds + superset.restAfterSeconds
                    }
                }
            }
        }
        lastRestSeconds?.let { total -= it }
        return max(total, 0)
    }

/** Rounded up to whole minutes, at least one; null for an empty template. */
val TemplateDefinition.estimatedMinutes: Int?
    get() = if (setCount == 0) null else max(1, (estimatedSeconds + 59) / 60)

private val TemplateDefinition.lastRestSeconds: Int?
    get() = when (val last = items.lastOrNull()) {
        is TemplateItem.Exercise -> if (last.exercise.sets.isEmpty()) null else last.exercise.restSeconds
        is TemplateItem.Superset -> if (last.superset.exercises.isEmpty()) null else last.superset.restAfterSeconds
        null -> null
    }

/** "4×8", "3×10–12", "3×45 s" on a template card (DESIGN V5). */
class SetsSummary(sets: List<PlannedSet>) {
    sealed interface Value {
        data class Reps(val range: IntRange) : Value

        data class Seconds(val range: IntRange) : Value
    }

    val count: Int = sets.size

    /** null when no set has a value. */
    val value: Value?

    init {
        val reps = sets.mapNotNull { it.reps }
        val seconds = sets.mapNotNull { it.seconds }
        // Reps in a set time plan the time (D27): reps saved from a workout are a result, not the plan.
        val timed = sets.any { it.isRepsInTime }
        value = if (!timed && reps.isNotEmpty()) {
            Value.Reps(reps.min()..reps.max())
        } else if (seconds.isNotEmpty()) {
            Value.Seconds(seconds.min()..seconds.max())
        } else {
            null
        }
    }

    override fun equals(other: Any?): Boolean = other is SetsSummary && count == other.count && value == other.value

    override fun hashCode(): Int = 31 * count + (value?.hashCode() ?: 0)

    override fun toString(): String = "SetsSummary(count=$count, value=$value)"
}

object TemplateNaming {
    /**
     * "New Workout", then "New Workout 2", "New Workout 3"… among the other templates' names,
     * cut so the number fits in the name limit.
     */
    fun unique(base: String, among: Iterable<String>): String {
        val taken = among.map(ExerciseName::key).toSet()
        if (ExerciseName.key(base) !in taken) return base
        var number = 2
        while (true) {
            val suffix = " $number"
            val candidate = base.graphemePrefix(Limits.maxNameLength - suffix.graphemeCount) + suffix
            if (ExerciseName.key(candidate) !in taken) return candidate
            number += 1
        }
    }
}

/** Weight entry (SPEC D15): steps of 0.25 in the chosen unit, 0–999.75 kg. */
object WeightInput {
    const val maxKilograms = 999.75

    /**
     * Kilograms from what was typed in [unit]; accepts "," and "." as the decimal separator.
     * Empty text is null (no weight); text that isn't a number is null too.
     */
    fun kilograms(text: String, unit: WeightUnit): Double? {
        val normalized = text.trim { it == '\t' || Character.getType(it) == Character.SPACE_SEPARATOR.toInt() }
            .replace(",", ".")
        val value = parseSwiftDouble(normalized) ?: return null
        if (!value.isFinite() || value < 0) return null
        val rounded = roundedHalfAwayFromZero(value * 4) / 4
        return min(unit.toKilograms(rounded), maxKilograms)
    }

    /** The stored weight in [unit], rounded to 0.25 for display and editing. */
    fun displayValue(kilograms: Double, unit: WeightUnit): Double =
        roundedHalfAwayFromZero(unit.fromKilograms(kilograms) * 4) / 4

    /**
     * Swift `Double(String)`: unlike Kotlin's parser, no surrounding whitespace and no `d`/`f` type suffix.
     * Hex takes a lowercase "0x" only and needs no binary exponent: "0x10" is 16, "0x1.8" is 1.5, "0X10" is nil.
     */
    private fun parseSwiftDouble(text: String): Double? {
        if (text.isEmpty() || text.first().code <= ' '.code || text.last().code <= ' '.code) return null
        val unsigned = if (text.first() == '+' || text.first() == '-') text.substring(1) else text
        if (unsigned.startsWith("0X")) return null
        if (unsigned.startsWith("0x")) {
            // Without an exponent, a trailing "d" or "f" is a hex digit, not a type suffix.
            if (unsigned.none { it == 'p' || it == 'P' }) return (text + "p0").toDoubleOrNull()
        }
        if (text.last() in "dDfF") return null
        return text.toDoubleOrNull()
    }

    /** Swift `rounded()`: to the nearest, halves away from zero. */
    private fun roundedHalfAwayFromZero(value: Double): Double =
        if (abs(value) >= 1e15) value else sign(value) * Math.round(abs(value)).toDouble()
}

object SetRanges {
    /** SPEC D15. */
    val reps: IntRange = 1..999
    val seconds: IntRange = 1..3599
}
