package io.github.personan1.trainingloop.core

import java.util.Objects
import java.util.UUID
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Required
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** The whole structure of a template, stored as one JSON value (TECH T2, ADR 0001). */
@Serializable
data class TemplateDefinition(
    @Required val items: List<TemplateItem> = emptyList(),
) {
    /** Every exercise in order, superset members included. */
    val exercises: List<TemplateExercise>
        get() = items.flatMap { item ->
            when (item) {
                is TemplateItem.Exercise -> listOf(item.exercise)
                is TemplateItem.Superset -> item.superset.exercises
            }
        }

    val exerciseIDs: List<UUID> get() = exercises.map { it.exerciseID }

    /**
     * The same template with every use of one exercise switched to another, sets and rests kept
     * (merging two exercises, SPEC D24).
     */
    fun replacingExerciseID(old: UUID, new: UUID): TemplateDefinition {
        fun replaced(exercise: TemplateExercise): TemplateExercise =
            if (exercise.exerciseID == old) exercise.copy(exerciseID = new) else exercise
        return TemplateDefinition(
            items = items.map { item ->
                when (item) {
                    is TemplateItem.Exercise -> TemplateItem.Exercise(replaced(item.exercise))
                    is TemplateItem.Superset ->
                        TemplateItem.Superset(item.superset.copy(exercises = item.superset.exercises.map(::replaced)))
                }
            },
        )
    }

    /**
     * Whether both hold the same exercises, sets and rests. The element IDs are left out: they are
     * made anew for every copy, so two devices' copies of one example differ only in them.
     */
    fun hasSameContent(other: TemplateDefinition): Boolean = withoutIDs == other.withoutIDs

    private val withoutIDs: TemplateDefinition
        get() {
            fun strip(exercise: TemplateExercise) = exercise.copy(id = blankID)
            return TemplateDefinition(
                items = items.map { item ->
                    when (item) {
                        is TemplateItem.Exercise -> TemplateItem.Exercise(strip(item.exercise))
                        is TemplateItem.Superset -> TemplateItem.Superset(
                            item.superset.copy(id = blankID, exercises = item.superset.exercises.map(::strip)),
                        )
                    }
                },
            )
        }

    /** The stored JSON, as Swift `JSONEncoder` writes it. */
    fun toJson(): String = CoreJson.encodeToString(serializer(), this)

    companion object {
        private val blankID = UUID(0L, 0L)

        fun fromJson(text: String): TemplateDefinition = CoreJson.decodeFromString(serializer(), text)
    }
}

/**
 * A top-level element of a template: a single exercise or a superset (no nesting, SPEC D3).
 * Stored as `{"kind":"exercise","exercise":{…}}` or `{"kind":"superset","superset":{…}}`.
 */
@Serializable(with = TemplateItemSerializer::class)
sealed interface TemplateItem {
    data class Exercise(val exercise: TemplateExercise) : TemplateItem

    data class Superset(val superset: TemplateSuperset) : TemplateItem
}

/** The keyed form of [TemplateItem], as the Swift `Codable` conformance writes it. */
@Serializable
private class TemplateItemSurrogate(
    val kind: Kind,
    val exercise: TemplateExercise? = null,
    val superset: TemplateSuperset? = null,
) {
    @Serializable
    enum class Kind {
        @SerialName("exercise") Exercise,
        @SerialName("superset") Superset,
    }
}

internal object TemplateItemSerializer : KSerializer<TemplateItem> {
    private val surrogate = TemplateItemSurrogate.serializer()
    override val descriptor = surrogate.descriptor

    override fun serialize(encoder: Encoder, value: TemplateItem) {
        val keyed = when (value) {
            is TemplateItem.Exercise -> TemplateItemSurrogate(TemplateItemSurrogate.Kind.Exercise, exercise = value.exercise)
            is TemplateItem.Superset -> TemplateItemSurrogate(TemplateItemSurrogate.Kind.Superset, superset = value.superset)
        }
        encoder.encodeSerializableValue(surrogate, keyed)
    }

    override fun deserialize(decoder: Decoder): TemplateItem {
        val keyed = decoder.decodeSerializableValue(surrogate)
        return when (keyed.kind) {
            TemplateItemSurrogate.Kind.Exercise ->
                TemplateItem.Exercise(keyed.exercise ?: throw kotlinx.serialization.SerializationException("No exercise"))
            TemplateItemSurrogate.Kind.Superset ->
                TemplateItem.Superset(keyed.superset ?: throw kotlinx.serialization.SerializationException("No superset"))
        }
    }
}

/** An exercise with its planned sets. Inside a superset its own rest is unused: the superset's rests apply. */
@Serializable
data class TemplateExercise(
    @Required @Serializable(with = UuidSerializer::class) val id: UUID = UUID.randomUUID(),
    /** `Exercise.id` of the stored exercise, built-in or custom. */
    @Serializable(with = UuidSerializer::class) val exerciseID: UUID,
    val sets: List<PlannedSet>,
    val restSeconds: Int,
) {
    companion object
}

/**
 * One planned set (SPEC D4). Reps or seconds depending on the exercise's measure;
 * weight is optional — when missing, the previous time's weight is offered (D7).
 * A set of an exercise done with both arms or legs (D23) is [bothSides]: its values are each side's.
 * When the sides differ the set is split: the left side in its own values, the right one in [right].
 *
 * Not a data class, to keep Swift's semantics: the constructor (Swift `init`) sets [bothSides] when there is a
 * [right] side, while [copy] (Swift property assignment) stores the values as given.
 */
@Serializable(with = PlannedSetSerializer::class)
class PlannedSet private constructor(
    val reps: Int?,
    val seconds: Int?,
    val weightKg: Double?,
    val bothSides: Boolean,
    val right: Side?,
    @Suppress("UNUSED_PARAMETER") asGiven: Unit,
) {
    constructor(
        reps: Int? = null,
        seconds: Int? = null,
        weightKg: Double? = null,
        bothSides: Boolean = false,
        right: Side? = null,
    ) : this(reps, seconds, weightKg, bothSides || right != null, right, Unit)

    /** Swift's `var` assignment: the values exactly as given, [bothSides] not derived from [right]. */
    fun copy(
        reps: Int? = this.reps,
        seconds: Int? = this.seconds,
        weightKg: Double? = this.weightKg,
        bothSides: Boolean = this.bothSides,
        right: Side? = this.right,
    ): PlannedSet = PlannedSet(reps, seconds, weightKg, bothSides, right, Unit)

    /** Left and right have values of their own. */
    val isSplit: Boolean get() = right != null

    /** The values of one side. */
    @Serializable
    data class Side(
        val reps: Int? = null,
        val seconds: Int? = null,
        val weightKg: Double? = null,
    ) {
        /** Swift `Hashable`: weights compare as numbers, so -0.0 and 0.0 are equal and hash alike. */
        override fun equals(other: Any?): Boolean =
            other is Side && reps == other.reps && seconds == other.seconds && weightKg == other.weightKg

        override fun hashCode(): Int = Objects.hash(reps, seconds, weightKg.swiftHashable())
    }

    /** The set without its sides: the left side of a split set, else one side's values. */
    val left: PlannedSet get() = PlannedSet(reps = reps, seconds = seconds, weightKg = weightKg)

    /**
     * Each side as a set of its own, left first; two alike for a set of both sides not split,
     * one for a set of an exercise without sides. Records and charts take the better side,
     * volume and total reps add both (D23).
     */
    val sides: List<PlannedSet>
        get() {
            right?.let { return listOf(left, PlannedSet(reps = it.reps, seconds = it.seconds, weightKg = it.weightKg)) }
            return if (bothSides) listOf(left, left) else listOf(this)
        }

    /** Weight × reps of both sides. */
    val volumeKg: Double get() = sides.fold(0.0) { sum, side -> sum + WorkoutVolume.of(side.weightKg, side.reps) }

    /** A set of reps in a set time (D27): both are there only for that measure. */
    val isRepsInTime: Boolean get() = reps != null && seconds != null

    /**
     * Only what an exercise records (D2): reps or seconds by its measure, the weight when it is weighted,
     * both sides and a split when it is done with both.
     */
    fun fitted(measure: Measure, weighted: Boolean, bothSides: Boolean = false): PlannedSet {
        val fittedRight = if (bothSides) {
            right?.let { side ->
                Side(
                    reps = if (measure.recordsReps) side.reps else null,
                    seconds = if (measure.recordsSeconds) side.seconds else null,
                    weightKg = if (weighted) side.weightKg else null,
                )
            }
        } else {
            null
        }
        return PlannedSet(
            reps = if (measure.recordsReps) reps else null,
            seconds = if (measure.recordsSeconds) seconds else null,
            weightKg = if (weighted) weightKg else null,
            bothSides = bothSides,
            right = fittedRight,
        )
    }

    override fun equals(other: Any?): Boolean =
        other is PlannedSet && reps == other.reps && seconds == other.seconds && weightKg == other.weightKg &&
            bothSides == other.bothSides && right == other.right

    /** Like Swift's `Hashable`, -0.0 and 0.0 hash alike: [equals] compares weights as numbers. */
    override fun hashCode(): Int = Objects.hash(reps, seconds, weightKg.swiftHashable(), bothSides, right)

    override fun toString(): String =
        "PlannedSet(reps=$reps, seconds=$seconds, weightKg=$weightKg, bothSides=$bothSides, right=$right)"

    companion object
}

/**
 * The stored form of [PlannedSet]. Templates and workouts saved by an earlier build have no `bothSides`;
 * it is always written, as Swift does.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
private class PlannedSetSurrogate(
    val reps: Int? = null,
    val seconds: Int? = null,
    val weightKg: Double? = null,
    @EncodeDefault val bothSides: Boolean = false,
    val right: PlannedSet.Side? = null,
)

internal object PlannedSetSerializer : KSerializer<PlannedSet> {
    private val surrogate = PlannedSetSurrogate.serializer()
    override val descriptor = surrogate.descriptor

    override fun serialize(encoder: Encoder, value: PlannedSet) = encoder.encodeSerializableValue(
        surrogate,
        PlannedSetSurrogate(value.reps, value.seconds, value.weightKg, value.bothSides, value.right),
    )

    /** `bothSides` missing is false, and a set with a right side is always of both sides. */
    override fun deserialize(decoder: Decoder): PlannedSet {
        val stored = decoder.decodeSerializableValue(surrogate)
        return PlannedSet(stored.reps, stored.seconds, stored.weightKg, stored.bothSides, stored.right)
    }
}

/** Two or more neighbouring exercises done in rounds (SPEC D3). */
@Serializable
data class TemplateSuperset(
    @Required @Serializable(with = UuidSerializer::class) val id: UUID = UUID.randomUUID(),
    val exercises: List<TemplateExercise>,
    /** Rest between exercises inside a round. */
    val restWithinSeconds: Int,
    /** Rest after a round. */
    val restAfterSeconds: Int,
) {
    companion object
}

/** A weight to hash: -0.0 as 0.0, since Swift's `==` and hash treat them as one value. */
private fun Double?.swiftHashable(): Double? = if (this == 0.0) 0.0 else this
