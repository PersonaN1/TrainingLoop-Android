package io.github.personan1.trainingloop.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** How a set of an exercise is recorded (CONTEXT: Measure). Can't change after the first record in history. */
@Serializable
enum class Measure(val rawValue: String) {
    @SerialName("reps") Reps("reps"),
    @SerialName("time") Time("time"),

    /** Reps in a set time (SPEC D27): the time is the condition, the reps the result. */
    @SerialName("repsAndTime") RepsAndTime("repsAndTime"),
    ;

    /** A set records reps. */
    val recordsReps: Boolean get() = this != Time

    /** A set records seconds. */
    val recordsSeconds: Boolean get() = this != Reps

    /** The set timer counts down its time (D27). */
    val hasSetTimer: Boolean get() = recordsSeconds

    companion object {
        fun fromRawValue(rawValue: String): Measure? = entries.firstOrNull { it.rawValue == rawValue }
    }
}

/** Descriptive catalog label (SPEC D2); doesn't affect recording. */
@Serializable
enum class Equipment(val rawValue: String) {
    @SerialName("bodyweight") Bodyweight("bodyweight"),
    @SerialName("barbell") Barbell("barbell"),
    @SerialName("dumbbell") Dumbbell("dumbbell"),
    @SerialName("kettlebell") Kettlebell("kettlebell"),
    @SerialName("machine") Machine("machine"),
    @SerialName("band") Band("band"),
    @SerialName("other") Other("other"),
    ;

    companion object {
        fun fromRawValue(rawValue: String): Equipment? = entries.firstOrNull { it.rawValue == rawValue }

        /** A stored raw value, including those of earlier builds: cable is now machine. */
        fun fromStoredRawValue(storedRawValue: String): Equipment? =
            if (storedRawValue == "cable") Machine else fromRawValue(storedRawValue)
    }
}

/**
 * The fixed list of 9 groups (SPEC D9). Statistics by group use the primary group only.
 * A group is coarse on purpose; what an exercise works inside it is given by its target muscles.
 */
@Serializable
enum class MuscleGroup(val rawValue: String) {
    @SerialName("chest") Chest("chest"),
    @SerialName("back") Back("back"),
    @SerialName("shoulders") Shoulders("shoulders"),
    @SerialName("arms") Arms("arms"),
    @SerialName("legs") Legs("legs"),
    @SerialName("abs") Abs("abs"),
    @SerialName("neck") Neck("neck"),
    @SerialName("fullBody") FullBody("fullBody"),
    @SerialName("other") Other("other"),
    ;

    /** Its target muscles, in display order; empty for a group that isn't divided. */
    val muscles: List<Muscle> get() = Muscle.entries.filter { it.group == this }

    companion object {
        fun fromRawValue(rawValue: String): MuscleGroup? = entries.firstOrNull { it.rawValue == rawValue }

        /**
         * A stored raw value, including those of earlier builds: the leg groups are now legs,
         * traps are back, biceps, triceps and forearms are arms.
         */
        fun fromStoredRawValue(storedRawValue: String): MuscleGroup? = when (storedRawValue) {
            "quads", "hamstrings", "glutes", "calves" -> Legs
            "traps" -> Back
            "biceps", "triceps", "forearms" -> Arms
            else -> fromRawValue(storedRawValue)
        }
    }
}

/**
 * A target muscle inside a group (SPEC D9): one exercise of a group may stress different ones,
 * depending on the variation.
 */
@Serializable
enum class Muscle(val rawValue: String) {
    @SerialName("upperChest") UpperChest("upperChest"),
    @SerialName("midChest") MidChest("midChest"),
    @SerialName("lowerChest") LowerChest("lowerChest"),
    @SerialName("lats") Lats("lats"),
    @SerialName("midBack") MidBack("midBack"),
    @SerialName("traps") Traps("traps"),
    @SerialName("lowerBack") LowerBack("lowerBack"),
    @SerialName("frontDelts") FrontDelts("frontDelts"),
    @SerialName("sideDelts") SideDelts("sideDelts"),
    @SerialName("rearDelts") RearDelts("rearDelts"),
    @SerialName("biceps") Biceps("biceps"),
    @SerialName("triceps") Triceps("triceps"),
    @SerialName("forearms") Forearms("forearms"),
    @SerialName("quads") Quads("quads"),
    @SerialName("hamstrings") Hamstrings("hamstrings"),
    @SerialName("glutes") Glutes("glutes"),
    @SerialName("adductors") Adductors("adductors"),
    @SerialName("calves") Calves("calves"),
    @SerialName("rectusAbs") RectusAbs("rectusAbs"),
    @SerialName("obliques") Obliques("obliques"),
    ;

    val group: MuscleGroup
        get() = when (this) {
            UpperChest, MidChest, LowerChest -> MuscleGroup.Chest
            Lats, MidBack, Traps, LowerBack -> MuscleGroup.Back
            FrontDelts, SideDelts, RearDelts -> MuscleGroup.Shoulders
            Biceps, Triceps, Forearms -> MuscleGroup.Arms
            Quads, Hamstrings, Glutes, Adductors, Calves -> MuscleGroup.Legs
            RectusAbs, Obliques -> MuscleGroup.Abs
        }

    companion object {
        fun fromRawValue(rawValue: String): Muscle? = entries.firstOrNull { it.rawValue == rawValue }

        /** [muscles] without repeats: those of the primary group first, then the rest, each in catalog order. */
        fun ordered(muscles: Collection<Muscle>, primary: MuscleGroup): List<Muscle> {
            val chosen = muscles.toSet()
            val all = entries.filter { it in chosen }
            return all.filter { it.group == primary } + all.filter { it.group != primary }
        }
    }
}
