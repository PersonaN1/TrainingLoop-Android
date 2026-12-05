package io.github.personan1.trainingloop.core

import java.time.Duration
import java.time.Instant
import java.util.Objects
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sign
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Required
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * The workout in progress (SPEC D6, D7, D19; DESIGN V3, V4). Kept as one JSON file and saved after every
 * action; it becomes a history record only on "Save", so unfinished workouts never reach the statistics.
 *
 * Swift `mutating` functions return the changed workout here.
 */
@Serializable
data class ActiveWorkout(
    @Required @Serializable(with = UuidSerializer::class) val id: UUID = UUID.randomUUID(),
    val name: String,
    /** The template it started from; null for a free workout. */
    @Serializable(with = UuidSerializer::class) val templateID: UUID? = null,
    /** The calendar session it counts for (SPEC D26); null when none. Missing in files from before 1.3. */
    @Serializable(with = UuidSerializer::class) val sessionID: UUID? = null,
    @Serializable(with = AppleDateSerializer::class) val startedAt: Instant,
    /** Last mark or edit: finds a forgotten workout (D19). */
    @Required @Serializable(with = AppleDateSerializer::class) val lastActivityAt: Instant = startedAt,
    @Required val items: List<Item> = emptyList(),
    val rest: Rest? = null,
    /** The set timer in progress (SPEC D27); null in files from before 1.4. */
    val setTimer: SetTimer? = null,
) {
    /**
     * A copy of the template (D6). [previous] gives last time's sets of each exercise, in order.
     * Swift `init(template:name:templateID:startedAt:previous:)`.
     */
    constructor(
        template: TemplateDefinition,
        name: String,
        templateID: UUID?,
        startedAt: Instant,
        previous: Map<UUID, List<PlannedSet>>,
    ) : this(name = name, templateID = templateID, startedAt = startedAt, items = itemsOf(template, previous))

    /**
     * A single exercise or a superset, as in a template.
     * Stored as Swift's synthesized `Codable` writes it: `{"exercise":{"_0":{…}}}` or `{"superset":{"_0":{…}}}`.
     */
    @Serializable(with = ActiveWorkoutItemSerializer::class)
    sealed interface Item {
        data class Exercise(val exercise: ActiveWorkout.Exercise) : Item

        data class Superset(val superset: ActiveWorkout.Superset) : Item

        val id: UUID
            get() = when (this) {
                is Exercise -> exercise.id
                is Superset -> superset.id
            }

        val exercises: List<ActiveWorkout.Exercise>
            get() = when (this) {
                is Exercise -> listOf(exercise)
                is Superset -> superset.exercises
            }

        val isSuperset: Boolean get() = this is Superset
    }

    /** One exercise of the workout with its set rows. */
    @Serializable
    data class Exercise(
        @Required @Serializable(with = UuidSerializer::class) val id: UUID = UUID.randomUUID(),
        @Serializable(with = UuidSerializer::class) val exerciseID: UUID,
        val restSeconds: Int,
        val sets: List<SetRow>,
        /** The user's comment under the sets (D7); kept with the workout. A workout saved before notes came has none. */
        val note: String = "",
    )

    /** Two or more exercises done in rounds. */
    @Serializable
    data class Superset(
        @Required @Serializable(with = UuidSerializer::class) val id: UUID = UUID.randomUUID(),
        val exercises: List<Exercise>,
        val restWithinSeconds: Int,
        val restAfterSeconds: Int,
    )

    /**
     * One set row (D7).
     *
     * Not a data class, to keep Swift's semantics: the constructor (Swift `init`) sets [bySide] when the set
     * [isSplit], while [copy] (Swift property assignment) stores the values as given.
     */
    @Serializable(with = SetRowSerializer::class)
    class SetRow private constructor(
        val id: UUID,
        /** From the template; what "Update template" keeps (D6: changed values don't count). */
        val planned: PlannedSet,
        /** The same-numbered set of the last workout with this exercise: the "Last time" column. */
        val previous: PlannedSet?,
        /** Typed by the user; a null field shows the suggestion in grey. */
        val entered: PlannedSet,
        val doneAt: Instant?,
        /** The exercise is done with both arms or legs (D23): one line counts for each side. */
        val bySide: Boolean,
        /**
         * The sides differ: a line for each, L and R; the values are the left side, `right` the right one.
         * One tick covers both.
         */
        val isSplit: Boolean,
        @Suppress("UNUSED_PARAMETER") asGiven: Unit,
    ) {
        constructor(
            id: UUID = UUID.randomUUID(),
            planned: PlannedSet,
            previous: PlannedSet?,
            entered: PlannedSet = PlannedSet(),
            doneAt: Instant? = null,
            bySide: Boolean = false,
            isSplit: Boolean = false,
        ) : this(id, planned, previous, entered, doneAt, bySide || isSplit, isSplit, Unit)

        /** Swift's `var` assignment: the values exactly as given, [bySide] not derived from [isSplit]. */
        fun copy(
            id: UUID = this.id,
            planned: PlannedSet = this.planned,
            previous: PlannedSet? = this.previous,
            entered: PlannedSet = this.entered,
            doneAt: Instant? = this.doneAt,
            bySide: Boolean = this.bySide,
            isSplit: Boolean = this.isSplit,
        ): SetRow = SetRow(id, planned, previous, entered, doneAt, bySide, isSplit, Unit)

        val isDone: Boolean get() = doneAt != null

        /**
         * Template value, else last time's, else empty (D7). The template's value is for both sides;
         * last time's right side suggests the right side, or its only value when it wasn't split.
         */
        val suggested: PlannedSet
            get() {
                val result = PlannedSet(
                    reps = planned.reps ?: previous?.reps,
                    seconds = planned.seconds ?: previous?.seconds,
                    weightKg = planned.weightKg ?: previous?.weightKg,
                    bothSides = bySide,
                )
                if (!isSplit) return result
                val plannedRight = planned.right
                    ?: PlannedSet.Side(reps = planned.reps, seconds = planned.seconds, weightKg = planned.weightKg)
                val previousRight = previous?.right
                    ?: previous?.let { PlannedSet.Side(reps = it.reps, seconds = it.seconds, weightKg = it.weightKg) }
                return result.copy(
                    right = PlannedSet.Side(
                        reps = plannedRight.reps ?: previousRight?.reps,
                        seconds = plannedRight.seconds ?: previousRight?.seconds,
                        weightKg = plannedRight.weightKg ?: previousRight?.weightKg,
                    ),
                )
            }

        /** What a tick records: the typed values over the suggestion. */
        val value: PlannedSet
            get() {
                val suggested = suggested
                val result = PlannedSet(
                    reps = entered.reps ?: suggested.reps,
                    seconds = entered.seconds ?: suggested.seconds,
                    weightKg = entered.weightKg ?: suggested.weightKg,
                    bothSides = bySide,
                )
                val right = suggested.right ?: return result
                return result.copy(
                    right = PlannedSet.Side(
                        reps = entered.right?.reps ?: right.reps,
                        seconds = entered.right?.seconds ?: right.seconds,
                        weightKg = entered.right?.weightKg ?: right.weightKg,
                    ),
                )
            }

        /**
         * Ticking needs what the exercise records: reps, or time (D7), on both sides of a set by sides.
         * Unticking always works.
         * Reps in a set time need both (D27).
         */
        fun canTick(measure: Measure): Boolean =
            isDone || value.sides.all {
                (!measure.recordsReps || it.reps != null) && (!measure.recordsSeconds || it.seconds != null)
            }

        override fun equals(other: Any?): Boolean =
            other is SetRow && id == other.id && planned == other.planned && previous == other.previous &&
                entered == other.entered && doneAt == other.doneAt && bySide == other.bySide &&
                isSplit == other.isSplit

        override fun hashCode(): Int = Objects.hash(id, planned, previous, entered, doneAt, bySide, isSplit)

        override fun toString(): String =
            "SetRow(id=$id, planned=$planned, previous=$previous, entered=$entered, doneAt=$doneAt, " +
                "bySide=$bySide, isSplit=$isSplit)"
    }

    /**
     * The set timer (SPEC D27): counts down a set's time from [startedAt], like the rest an end time
     * rather than a counter (TECH T6). On time it counts on past zero until stopped; for reps in a set
     * time it ends at zero and waits for the reps ([stoppedAt] set).
     */
    @Serializable
    data class SetTimer(
        @Serializable(with = UuidSerializer::class) val setID: UUID,
        @Serializable(with = AppleDateSerializer::class) val startedAt: Instant,
        val targetSeconds: Int,
        /** Reps in a set time: the time is up or "Stop" was tapped, the reps are asked for. */
        val stoppedAt: @Serializable(with = AppleDateSerializer::class) Instant? = null,
    ) {
        val endsAt: Instant get() = startedAt.plusSeconds(targetSeconds.toLong())

        /** Whole seconds done by [date]: what a set on time records when stopped. */
        fun elapsedSeconds(date: Instant): Int =
            max(0, roundedHalfAway(secondsBetween(startedAt, stoppedAt ?: date)).toInt())

        /** Positive before zero, negative past it (seconds). */
        fun left(date: Instant): Double = secondsBetween(stoppedAt ?: date, endsAt)
    }

    /** The rest countdown: an end time, not a counter, so a frozen app still shows the right time (TECH T6). */
    @Serializable
    data class Rest(
        @Serializable(with = AppleDateSerializer::class) val endsAt: Instant,
        val totalSeconds: Int,
        /** Time left when paused, in seconds (SPEC D19: only the rest has a pause); [endsAt] is moved on resume. */
        val pausedLeft: Double? = null,
    ) {
        val isPaused: Boolean get() = pausedLeft != null

        /** Seconds left at [date]. */
        fun left(date: Instant): Double = pausedLeft ?: max(0.0, secondsBetween(date, endsAt))
    }

    // MARK: - Order of sets

    /** Where a set is: item, exercise in the item, set in the exercise. */
    data class Position(val item: Int, val exercise: Int, val set: Int)

    /**
     * Every set in the order it is done: an exercise's sets one after another; a superset in rounds,
     * one set of each exercise that still has one (D3).
     */
    val order: List<Position>
        get() {
            val result = mutableListOf<Position>()
            items.forEachIndexed { itemIndex, item ->
                val exercises = item.exercises
                val rounds = exercises.maxOfOrNull { it.sets.size } ?: 0
                if (item.isSuperset) {
                    for (round in 0 until rounds) {
                        exercises.forEachIndexed { exerciseIndex, exercise ->
                            if (round < exercise.sets.size) result.add(Position(itemIndex, exerciseIndex, round))
                        }
                    }
                } else {
                    for (set in 0 until rounds) result.add(Position(itemIndex, 0, set))
                }
            }
            return result
        }

    operator fun get(position: Position): SetRow = items[position.item].exercises[position.exercise].sets[position.set]

    fun exercise(position: Position): Exercise = items[position.item].exercises[position.exercise]

    fun position(setID: UUID): Position? = order.firstOrNull { this[it].id == setID }

    /** The highlighted set: the first one in [order] not done yet. */
    val nextPosition: Position? get() = order.firstOrNull { !this[it].isDone }

    /**
     * The rest after finishing the set at [after] (D5): an exercise's own rest; in a superset, the rest
     * inside the round while the round goes on, the rest after it at its end.
     */
    fun restSeconds(after: Position): Int = when (val item = items[after.item]) {
        is Item.Exercise -> item.exercise.restSeconds
        is Item.Superset -> {
            val superset = item.superset
            val laterInRound = superset.exercises.indices.any {
                it > after.exercise && after.set < superset.exercises[it].sets.size
            }
            if (laterInRound) superset.restWithinSeconds else superset.restAfterSeconds
        }
    }

    val setCount: Int get() = items.sumOf { item -> item.exercises.sumOf { it.sets.size } }
    val doneSetCount: Int get() = items.sumOf { item -> item.exercises.sumOf { e -> e.sets.count { it.isDone } } }

    // MARK: - Editing

    /** Changes the exercise with [id] wherever it is. */
    fun updateExercise(id: UUID, change: (Exercise) -> Exercise): ActiveWorkout {
        for ((index, item) in items.withIndex()) {
            when (item) {
                is Item.Exercise -> if (item.exercise.id == id) {
                    return copy(items = items.replacing(index, Item.Exercise(change(item.exercise))))
                }
                is Item.Superset -> {
                    val superset = item.superset
                    val inner = superset.exercises.indexOfFirst { it.id == id }
                    if (inner >= 0) {
                        val exercises = superset.exercises.replacing(inner, change(superset.exercises[inner]))
                        return copy(items = items.replacing(index, Item.Superset(superset.copy(exercises = exercises))))
                    }
                }
            }
        }
        return this
    }

    fun updateSet(id: UUID, change: (SetRow) -> SetRow): ActiveWorkout {
        val position = position(id) ?: return this
        return updateExercise(exercise(position).id) {
            it.copy(sets = it.sets.replacing(position.set, change(it.sets[position.set])))
        }
    }

    /**
     * "+ Set" copies the last row as shown, suggestions included (D4): the new set has no "Last time"
     * of its own to suggest from. Swift `addSet(to:)`.
     */
    fun addSet(exerciseID: UUID): ActiveWorkout = updateExercise(exerciseID) { exercise ->
        val last = exercise.sets.lastOrNull()
        val added = if (last == null) {
            SetRow(planned = PlannedSet(), previous = null)
        } else {
            SetRow(planned = last.planned, previous = null, entered = last.value, bySide = last.bySide, isSplit = last.isSplit)
        }
        exercise.copy(sets = exercise.sets + added)
    }

    /**
     * "Split into L and R" (D23): the set gets a line for each side, both starting from what it shows.
     * Joining keeps the left side's values for both.
     */
    fun setSplit(id: UUID, isSplit: Boolean): ActiveWorkout = updateSet(id) { set ->
        if (!set.bySide || set.isSplit == isSplit) return@updateSet set
        val entered = if (isSplit) {
            val value = set.value
            PlannedSet(
                reps = value.reps,
                seconds = value.seconds,
                weightKg = value.weightKg,
                right = PlannedSet.Side(reps = value.reps, seconds = value.seconds, weightKg = value.weightKg),
            )
        } else {
            set.entered.copy(right = null)
        }
        set.copy(entered = entered, isSplit = isSplit)
    }

    fun removeSet(id: UUID): ActiveWorkout {
        val position = position(id) ?: return this
        val exercise = exercise(position)
        return if (exercise.sets.size == 1) {
            removeExercise(exercise.id)
        } else {
            updateExercise(exercise.id) { it.copy(sets = it.sets.filterIndexed { index, _ -> index != position.set }) }
        }
    }

    /** Takes an exercise out; a superset left with one exercise becomes a plain one. */
    fun removeExercise(id: UUID): ActiveWorkout {
        for (index in items.indices.reversed()) {
            when (val item = items[index]) {
                is Item.Exercise -> if (item.exercise.id == id) {
                    return copy(items = items.filterIndexed { i, _ -> i != index })
                }
                is Item.Superset -> {
                    val superset = item.superset
                    val inner = superset.exercises.indexOfFirst { it.id == id }
                    if (inner < 0) continue
                    val exercises = superset.exercises.filterIndexed { i, _ -> i != inner }
                    val replacement = if (exercises.size == 1) {
                        Item.Exercise(exercises[0].copy(restSeconds = superset.restAfterSeconds))
                    } else {
                        Item.Superset(superset.copy(exercises = exercises))
                    }
                    return copy(items = items.replacing(index, replacement))
                }
            }
        }
        return this
    }

    /**
     * "Change Order" (D6), as in the template editor: moved exercises keep their superset while they stay
     * next to it; dropped between two exercises of a superset they join it; anywhere else they become plain.
     * [source] and [destination] are offsets in the flat list of exercises, as SwiftUI's `onMove` gives them.
     */
    fun moveExercises(source: Collection<Int>, destination: Int): ActiveWorkout {
        val offsets = source.toSortedSet().toList()
        val rows = items.flatMap { item ->
            item.exercises.map { Row(it, if (item.isSuperset) item.id else null) }
        }.toMutableList()
        val ownGroups = offsets.map { rows[it].group }.toSet()
        val start = destination - offsets.count { it < destination }
        val moved = offsets.map { rows[it] }
        for (index in offsets.reversed()) rows.removeAt(index)
        rows.addAll(start, moved)
        val end = start + offsets.size
        val before = if (start > 0) rows[start - 1].group else null
        val after = if (end < rows.size) rows[end].group else null
        val own = ownGroups.singleOrNull()
        val group = when {
            own != null && (before == own || after == own) -> own
            before != null && before == after -> before
            else -> null
        }
        for (index in start until end) rows[index] = rows[index].copy(group = group)

        val supersets = items.filterIsInstance<Item.Superset>().associate { it.superset.id to it.superset }
        val rebuilt = mutableListOf<Item>()
        val used = mutableSetOf<UUID>()
        var index = 0
        while (index < rows.size) {
            val id = rows[index].group
            val old = id?.let { supersets[it] }
            if (id == null || old == null) {
                rebuilt.add(Item.Exercise(rows[index].exercise))
                index += 1
                continue
            }
            val run = mutableListOf<Exercise>()
            while (index < rows.size && rows[index].group == id) {
                run.add(rows[index].exercise)
                index += 1
            }
            if (run.size == 1) {
                rebuilt.add(Item.Exercise(run[0].copy(restSeconds = old.restAfterSeconds)))
            } else {
                // A superset split in two by a drag keeps its ID only once.
                rebuilt.add(
                    Item.Superset(
                        Superset(
                            id = if (id in used) UUID.randomUUID() else id,
                            exercises = run,
                            restWithinSeconds = old.restWithinSeconds,
                            restAfterSeconds = old.restAfterSeconds,
                        ),
                    ),
                )
                used.add(id)
            }
        }
        return copy(items = rebuilt)
    }

    private data class Row(val exercise: Exercise, val group: UUID?)

    /**
     * "Replace": another exercise from the catalog with fresh sets. Done sets stay with the old exercise
     * (D7: ticked sets are saved); the new one then follows it with the sets still to do.
     * Planned reps or time carry over; [fitSets] drops them when the measures differ.
     * Swift `replaceExercise(_:with:previous:)`.
     */
    fun replaceExercise(id: UUID, exerciseID: UUID, previous: List<PlannedSet>): ActiveWorkout {
        val old = items.flatMap { it.exercises }.firstOrNull { it.id == id } ?: return this
        val open = old.sets.filter { !it.isDone }
        val done = old.sets.size - open.size
        val sets = (if (done == 0 || open.isEmpty()) old.sets else open).mapIndexed { index, set ->
            SetRow(
                planned = PlannedSet(reps = set.planned.reps, seconds = set.planned.seconds),
                previous = previous.getOrNull(index),
            )
        }
        if (done == 0) {
            return updateExercise(id) { it.copy(exerciseID = exerciseID, sets = sets) }
        }
        return updateExercise(id) { exercise -> exercise.copy(sets = exercise.sets.filter { it.isDone }) }
            .inserting(Exercise(exerciseID = exerciseID, restSeconds = old.restSeconds, sets = sets), after = id)
    }

    /** Puts [exercise] right after the one with [after], in its superset if it has one. */
    private fun inserting(exercise: Exercise, after: UUID): ActiveWorkout {
        for ((index, item) in items.withIndex()) {
            when (item) {
                is Item.Exercise -> if (item.exercise.id == after) {
                    return copy(items = items.toMutableList().apply { add(index + 1, Item.Exercise(exercise)) })
                }
                is Item.Superset -> {
                    val superset = item.superset
                    val inner = superset.exercises.indexOfFirst { it.id == after }
                    if (inner < 0) continue
                    val exercises = superset.exercises.toMutableList().apply { add(inner + 1, exercise) }
                    return copy(items = items.replacing(index, Item.Superset(superset.copy(exercises = exercises))))
                }
            }
        }
        return this
    }

    /** The way an exercise records its sets, for [fitSets]. */
    data class Kind(val measure: Measure, val weighted: Boolean, val bySide: Boolean)

    /**
     * Drops the values an exercise doesn't record (D2) from its sets: reps or time of the other measure
     * (after "Replace"), a weight when "With Weight" is off (from the template or last time), a right
     * side when it doesn't go by sides; sets of an exercise that does are split (D23).
     * [kind] gives an exercise's way of recording; an unknown exercise is left as it is.
     */
    fun fitSets(kind: (UUID) -> Kind?): ActiveWorkout = copy(
        items = items.map { item ->
            when (item) {
                is Item.Exercise -> Item.Exercise(fit(item.exercise, kind))
                is Item.Superset ->
                    Item.Superset(item.superset.copy(exercises = item.superset.exercises.map { fit(it, kind) }))
            }
        },
    )

    // MARK: - Finishing

    /** Only ticked sets are kept (D7); exercises without them are dropped. */
    val doneItems: List<Item>
        get() = items.mapNotNull { item ->
            when (item) {
                is Item.Exercise -> {
                    val exercise = item.exercise.copy(sets = item.exercise.sets.filter { it.isDone })
                    if (exercise.sets.isEmpty()) null else Item.Exercise(exercise)
                }
                is Item.Superset -> {
                    val exercises = item.superset.exercises.mapNotNull { exercise ->
                        val done = exercise.copy(sets = exercise.sets.filter { it.isDone })
                        if (done.sets.isEmpty()) null else done
                    }
                    when (exercises.size) {
                        0 -> null
                        1 -> Item.Exercise(exercises[0])
                        else -> Item.Superset(item.superset.copy(exercises = exercises))
                    }
                }
            }
        }

    /** The last tick, or the start: a finished workout's length runs to its last mark (D19). */
    val lastMarkAt: Instant
        get() = items.flatMap { it.exercises }.flatMap { it.sets }.mapNotNull { it.doneAt }.maxOrNull() ?: startedAt

    /** The current list as a template: planned values where the template had them, else what was done. */
    val asTemplate: TemplateDefinition
        get() {
            fun exercise(exercise: Exercise) = TemplateExercise(
                exerciseID = exercise.exerciseID,
                sets = exercise.sets.map { set ->
                    // A template's value is for both sides (D23).
                    if (set.planned.reps == null && set.planned.seconds == null) set.value.left else set.planned.left
                },
                restSeconds = exercise.restSeconds,
            )
            return TemplateDefinition(
                items = items.map { item ->
                    when (item) {
                        is Item.Exercise -> TemplateItem.Exercise(exercise(item.exercise))
                        is Item.Superset -> TemplateItem.Superset(
                            TemplateSuperset(
                                exercises = item.superset.exercises.map(::exercise),
                                restWithinSeconds = item.superset.restWithinSeconds,
                                restAfterSeconds = item.superset.restAfterSeconds,
                            ),
                        )
                    }
                },
            )
        }

    /** The exercises and set counts differ from the template's (D6); weights and reps don't count. */
    fun compositionDiffers(template: TemplateDefinition): Boolean {
        val mine = items.map { item -> item.exercises.map { it.exerciseID to it.sets.size } }
        val theirs = template.items.map { item ->
            when (item) {
                is TemplateItem.Exercise -> listOf(item.exercise.exerciseID to item.exercise.sets.size)
                is TemplateItem.Superset -> item.superset.exercises.map { it.exerciseID to it.sets.size }
            }
        }
        return mine != theirs
    }

    companion object {
        /**
         * An exercise added during the workout: last time's sets, or [defaultSets] empty ones (one; more are
         * a tap away).
         */
        fun newExercise(exerciseID: UUID, restSeconds: Int, previous: List<PlannedSet>, defaultSets: Int = 1): Exercise {
            val sets = if (previous.isEmpty()) {
                List(defaultSets) { SetRow(planned = PlannedSet(), previous = null) }
            } else {
                previous.map { SetRow(planned = PlannedSet(), previous = it) }
            }
            return Exercise(exerciseID = exerciseID, restSeconds = restSeconds, sets = sets)
        }

        private fun itemsOf(definition: TemplateDefinition, previous: Map<UUID, List<PlannedSet>>): List<Item> {
            fun exercise(planned: TemplateExercise): Exercise {
                val last = previous[planned.exerciseID].orEmpty()
                return Exercise(
                    exerciseID = planned.exerciseID,
                    restSeconds = planned.restSeconds,
                    sets = planned.sets.mapIndexed { index, set -> SetRow(planned = set, previous = last.getOrNull(index)) },
                )
            }
            return definition.items.map { item ->
                when (item) {
                    is TemplateItem.Exercise -> Item.Exercise(exercise(item.exercise))
                    is TemplateItem.Superset -> Item.Superset(
                        Superset(
                            exercises = item.superset.exercises.map(::exercise),
                            restWithinSeconds = item.superset.restWithinSeconds,
                            restAfterSeconds = item.superset.restAfterSeconds,
                        ),
                    )
                }
            }
        }

        private fun fit(exercise: Exercise, kind: (UUID) -> Kind?): Exercise {
            val way = kind(exercise.exerciseID) ?: return exercise
            return exercise.copy(
                sets = exercise.sets.map { original ->
                    // A done set keeps its shape: it was recorded the way the exercise went then.
                    val set = if (original.isDone) {
                        original
                    } else {
                        original.copy(bySide = way.bySide, isSplit = original.isSplit && way.bySide)
                    }
                    set.copy(
                        planned = set.planned.fitted(way.measure, way.weighted, bothSides = set.isSplit),
                        previous = set.previous?.let { it.fitted(way.measure, way.weighted, bothSides = it.bothSides) },
                        entered = set.entered.fitted(way.measure, way.weighted, bothSides = set.isSplit),
                    )
                },
            )
        }
    }
}

/** Foundation `Date.timeIntervalSince`: seconds from [from] to [to], fractional. */
private fun secondsBetween(from: Instant, to: Instant): Double {
    val duration = Duration.between(from, to)
    return duration.seconds.toDouble() + duration.nano / 1_000_000_000.0
}

/** Swift `Double.rounded()`: to the nearest whole number, halves away from zero. */
private fun roundedHalfAway(value: Double): Double = sign(value) * floor(abs(value) + 0.5)

private fun <T> List<T>.replacing(index: Int, element: T): List<T> = toMutableList().apply { this[index] = element }

/** The keyed form of [ActiveWorkout.SetRow]; rows saved by an earlier build have no `bySide` nor `isSplit`. */
@Serializable
private class SetRowSurrogate(
    @Serializable(with = UuidSerializer::class) val id: UUID,
    val planned: PlannedSet,
    val previous: PlannedSet? = null,
    val entered: PlannedSet,
    val doneAt: @Serializable(with = AppleDateSerializer::class) Instant? = null,
    val bySide: Boolean = false,
    val isSplit: Boolean = false,
)

internal object SetRowSerializer : KSerializer<ActiveWorkout.SetRow> {
    private val surrogate = SetRowSurrogate.serializer()
    override val descriptor = surrogate.descriptor

    override fun serialize(encoder: Encoder, value: ActiveWorkout.SetRow) = encoder.encodeSerializableValue(
        surrogate,
        SetRowSurrogate(value.id, value.planned, value.previous, value.entered, value.doneAt, value.bySide, value.isSplit),
    )

    /** Stored values are taken as they are, as Swift's `init(from:)` does. */
    override fun deserialize(decoder: Decoder): ActiveWorkout.SetRow {
        val stored = decoder.decodeSerializableValue(surrogate)
        return ActiveWorkout.SetRow(planned = stored.planned, previous = stored.previous).copy(
            id = stored.id,
            entered = stored.entered,
            doneAt = stored.doneAt,
            bySide = stored.bySide,
            isSplit = stored.isSplit,
        )
    }
}

/** Swift's synthesized form of an enum case with one unlabeled associated value: `{"_0": …}`. */
@Serializable
private class Payload<T>(@SerialName("_0") val value: T)

@Serializable
private class ActiveWorkoutItemSurrogate(
    val exercise: Payload<ActiveWorkout.Exercise>? = null,
    val superset: Payload<ActiveWorkout.Superset>? = null,
)

internal object ActiveWorkoutItemSerializer : KSerializer<ActiveWorkout.Item> {
    private val surrogate = ActiveWorkoutItemSurrogate.serializer()
    override val descriptor = surrogate.descriptor

    override fun serialize(encoder: Encoder, value: ActiveWorkout.Item) {
        val keyed = when (value) {
            is ActiveWorkout.Item.Exercise -> ActiveWorkoutItemSurrogate(exercise = Payload(value.exercise))
            is ActiveWorkout.Item.Superset -> ActiveWorkoutItemSurrogate(superset = Payload(value.superset))
        }
        encoder.encodeSerializableValue(surrogate, keyed)
    }

    override fun deserialize(decoder: Decoder): ActiveWorkout.Item {
        val keyed = decoder.decodeSerializableValue(surrogate)
        keyed.exercise?.let { return ActiveWorkout.Item.Exercise(it.value) }
        keyed.superset?.let { return ActiveWorkout.Item.Superset(it.value) }
        throw SerializationException("No exercise nor superset")
    }
}
