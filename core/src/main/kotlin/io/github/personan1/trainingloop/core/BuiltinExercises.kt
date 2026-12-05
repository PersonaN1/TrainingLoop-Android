package io.github.personan1.trainingloop.core

import io.github.personan1.trainingloop.core.generated.ExerciseStrings
import java.util.Locale
import java.util.UUID

/**
 * An exercise shipped with the app (SPEC D8, D17). Name, group, measure and weighting are fixed;
 * the stored `Exercise` row refers to it by [key]. Names live in the `Exercises` String Catalog
 * under the same key, translated like any other interface text (TECH T10); on Android that is the
 * generated [ExerciseStrings] table.
 */
data class BuiltinExercise(
    /** Stable identifier; never changes once shipped, even if a name does. */
    val key: String,
    val primaryGroup: MuscleGroup,
    /** Target muscles a new row starts with; the user may change them (SPEC D9). */
    val muscles: List<Muscle>,
    val equipment: Equipment,
    val measure: Measure,
    val weighted: Boolean,
    /** Left and right are recorded separately (SPEC D23); the user may change it. */
    val bySide: Boolean = false,
) {
    val id: String get() = key

    /**
     * `Exercise.id` of the stored row: derived from the key, so templates and synced devices
     * refer to the same built-in exercise by the same ID.
     */
    val exerciseID: UUID get() = stableUuid(key, BuiltinExercises.namespace)

    /** The name in the current interface language. */
    val name: String get() = ExerciseStrings.text(key, CoreLanguage.fromLocale(Locale.getDefault()))

    /**
     * The name in the given language; the development language (English) for one without a translation.
     * As Swift's `<code>.lproj` lookup, only an exact "en" or "ru" matches: "ru-RU" falls back to English.
     */
    fun name(languageCode: String): String =
        ExerciseStrings.text(key, CoreLanguage.entries.firstOrNull { it.code == languageCode } ?: CoreLanguage.En)
}

/**
 * The built-in catalog, as approved in docs/EXERCISES.md. Missing rows are created at launch,
 * so new built-in exercises arrive with app updates (TECH T2).
 */
object BuiltinExercises {
    /** Never change: every built-in exercise ID derives from it. */
    val namespace: UUID = UUID.fromString("E033B3B6-6439-49E8-88E7-5CBA7DB2C482")

    /** String Catalog with the names: Exercises.xcstrings ([ExerciseStrings]). */
    internal const val table = "Exercises"

    fun exercise(key: String): BuiltinExercise? = byKey[key]

    val all: List<BuiltinExercise> = listOf(
        BuiltinExercise("barbell_back_squat", MuscleGroup.Legs, listOf(Muscle.Quads, Muscle.Glutes), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("front_squat", MuscleGroup.Legs, listOf(Muscle.Quads), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("leg_press", MuscleGroup.Legs, listOf(Muscle.Quads, Muscle.Glutes), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("dumbbell_lunge", MuscleGroup.Legs, listOf(Muscle.Quads, Muscle.Glutes), Equipment.Dumbbell, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("bulgarian_split_squat", MuscleGroup.Legs, listOf(Muscle.Quads, Muscle.Glutes), Equipment.Dumbbell, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("leg_extension", MuscleGroup.Legs, listOf(Muscle.Quads), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("smith_machine_squat", MuscleGroup.Legs, listOf(Muscle.Quads, Muscle.Glutes), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("hack_squat", MuscleGroup.Legs, listOf(Muscle.Quads), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("goblet_squat", MuscleGroup.Legs, listOf(Muscle.Quads, Muscle.Glutes), Equipment.Dumbbell, Measure.Reps, weighted = true),
        BuiltinExercise("air_squat", MuscleGroup.Legs, listOf(Muscle.Quads, Muscle.Glutes), Equipment.Bodyweight, Measure.Reps, weighted = false),
        BuiltinExercise("romanian_deadlift", MuscleGroup.Legs, listOf(Muscle.Hamstrings, Muscle.Glutes), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("leg_curl", MuscleGroup.Legs, listOf(Muscle.Hamstrings), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("barbell_hip_thrust", MuscleGroup.Legs, listOf(Muscle.Glutes), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("standing_calf_raise", MuscleGroup.Legs, listOf(Muscle.Calves), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("seated_calf_raise", MuscleGroup.Legs, listOf(Muscle.Calves), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("pendulum_squat", MuscleGroup.Legs, listOf(Muscle.Quads, Muscle.Glutes), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("belt_squat", MuscleGroup.Legs, listOf(Muscle.Quads, Muscle.Glutes), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("smith_machine_lunge", MuscleGroup.Legs, listOf(Muscle.Quads, Muscle.Glutes), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("barbell_lunge", MuscleGroup.Legs, listOf(Muscle.Quads, Muscle.Glutes), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("walking_lunge", MuscleGroup.Legs, listOf(Muscle.Quads, Muscle.Glutes), Equipment.Dumbbell, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("reverse_lunge", MuscleGroup.Legs, listOf(Muscle.Glutes, Muscle.Quads), Equipment.Dumbbell, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("step_up", MuscleGroup.Legs, listOf(Muscle.Quads, Muscle.Glutes), Equipment.Dumbbell, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("dumbbell_sumo_squat", MuscleGroup.Legs, listOf(Muscle.Adductors, Muscle.Glutes, Muscle.Quads), Equipment.Dumbbell, Measure.Reps, weighted = true),
        BuiltinExercise("sissy_squat", MuscleGroup.Legs, listOf(Muscle.Quads), Equipment.Bodyweight, Measure.Reps, weighted = true),
        BuiltinExercise("pistol_squat", MuscleGroup.Legs, listOf(Muscle.Quads, Muscle.Glutes), Equipment.Bodyweight, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("jump_squat", MuscleGroup.Legs, listOf(Muscle.Quads, Muscle.Glutes), Equipment.Bodyweight, Measure.Reps, weighted = false),
        BuiltinExercise("wall_sit", MuscleGroup.Legs, listOf(Muscle.Quads), Equipment.Bodyweight, Measure.Time, weighted = true),
        BuiltinExercise("dumbbell_romanian_deadlift", MuscleGroup.Legs, listOf(Muscle.Hamstrings, Muscle.Glutes), Equipment.Dumbbell, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("good_morning", MuscleGroup.Legs, listOf(Muscle.Hamstrings, Muscle.LowerBack), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("seated_leg_curl", MuscleGroup.Legs, listOf(Muscle.Hamstrings), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("nordic_curl", MuscleGroup.Legs, listOf(Muscle.Hamstrings), Equipment.Bodyweight, Measure.Reps, weighted = false),
        BuiltinExercise("glute_bridge", MuscleGroup.Legs, listOf(Muscle.Glutes), Equipment.Bodyweight, Measure.Reps, weighted = true),
        BuiltinExercise("cable_glute_kickback", MuscleGroup.Legs, listOf(Muscle.Glutes), Equipment.Machine, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("hip_abduction", MuscleGroup.Legs, listOf(Muscle.Glutes), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("hip_adduction", MuscleGroup.Legs, listOf(Muscle.Adductors), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("leg_press_calf_raise", MuscleGroup.Legs, listOf(Muscle.Calves), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("deadlift", MuscleGroup.Back, listOf(Muscle.LowerBack, Muscle.Glutes, Muscle.Hamstrings), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("pull_up", MuscleGroup.Back, listOf(Muscle.Lats, Muscle.Biceps), Equipment.Bodyweight, Measure.Reps, weighted = true),
        BuiltinExercise("barbell_row", MuscleGroup.Back, listOf(Muscle.MidBack, Muscle.Lats), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("one_arm_dumbbell_row", MuscleGroup.Back, listOf(Muscle.Lats, Muscle.MidBack), Equipment.Dumbbell, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("lat_pulldown", MuscleGroup.Back, listOf(Muscle.Lats), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("seated_cable_row", MuscleGroup.Back, listOf(Muscle.MidBack, Muscle.Lats), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("back_extension", MuscleGroup.Back, listOf(Muscle.LowerBack, Muscle.Glutes), Equipment.Bodyweight, Measure.Reps, weighted = true),
        BuiltinExercise("chin_up", MuscleGroup.Back, listOf(Muscle.Lats, Muscle.Biceps), Equipment.Bodyweight, Measure.Reps, weighted = true),
        BuiltinExercise("t_bar_row", MuscleGroup.Back, listOf(Muscle.MidBack, Muscle.Lats), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("sumo_deadlift", MuscleGroup.Back, listOf(Muscle.LowerBack, Muscle.Glutes, Muscle.Adductors), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("trap_bar_deadlift", MuscleGroup.Back, listOf(Muscle.LowerBack, Muscle.Quads, Muscle.Glutes), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("rack_pull", MuscleGroup.Back, listOf(Muscle.LowerBack, Muscle.Traps), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("wide_grip_pull_up", MuscleGroup.Back, listOf(Muscle.Lats), Equipment.Bodyweight, Measure.Reps, weighted = true),
        BuiltinExercise("inverted_row", MuscleGroup.Back, listOf(Muscle.MidBack, Muscle.Lats), Equipment.Bodyweight, Measure.Reps, weighted = true),
        BuiltinExercise("close_grip_lat_pulldown", MuscleGroup.Back, listOf(Muscle.Lats, Muscle.MidBack), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("straight_arm_pulldown", MuscleGroup.Back, listOf(Muscle.Lats), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("machine_row", MuscleGroup.Back, listOf(Muscle.MidBack, Muscle.Lats), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("chest_supported_dumbbell_row", MuscleGroup.Back, listOf(Muscle.MidBack, Muscle.RearDelts), Equipment.Dumbbell, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("dumbbell_shrug", MuscleGroup.Back, listOf(Muscle.Traps), Equipment.Dumbbell, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("barbell_shrug", MuscleGroup.Back, listOf(Muscle.Traps), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("barbell_bench_press", MuscleGroup.Chest, listOf(Muscle.MidChest, Muscle.Triceps, Muscle.FrontDelts), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("incline_bench_press", MuscleGroup.Chest, listOf(Muscle.UpperChest, Muscle.FrontDelts), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("dumbbell_bench_press", MuscleGroup.Chest, listOf(Muscle.MidChest), Equipment.Dumbbell, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("dumbbell_fly", MuscleGroup.Chest, listOf(Muscle.MidChest), Equipment.Dumbbell, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("cable_crossover", MuscleGroup.Chest, listOf(Muscle.LowerChest, Muscle.MidChest), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("push_up", MuscleGroup.Chest, listOf(Muscle.MidChest, Muscle.Triceps), Equipment.Bodyweight, Measure.Reps, weighted = true),
        BuiltinExercise("incline_dumbbell_press", MuscleGroup.Chest, listOf(Muscle.UpperChest, Muscle.FrontDelts), Equipment.Dumbbell, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("decline_bench_press", MuscleGroup.Chest, listOf(Muscle.LowerChest, Muscle.Triceps), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("smith_machine_bench_press", MuscleGroup.Chest, listOf(Muscle.MidChest, Muscle.Triceps), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("smith_machine_incline_press", MuscleGroup.Chest, listOf(Muscle.UpperChest, Muscle.FrontDelts), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("machine_chest_press", MuscleGroup.Chest, listOf(Muscle.MidChest), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("pec_deck", MuscleGroup.Chest, listOf(Muscle.MidChest), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("incline_dumbbell_fly", MuscleGroup.Chest, listOf(Muscle.UpperChest), Equipment.Dumbbell, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("dumbbell_pullover", MuscleGroup.Chest, listOf(Muscle.MidChest, Muscle.Lats), Equipment.Dumbbell, Measure.Reps, weighted = true),
        BuiltinExercise("overhead_press", MuscleGroup.Shoulders, listOf(Muscle.FrontDelts, Muscle.Triceps), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("seated_dumbbell_press", MuscleGroup.Shoulders, listOf(Muscle.FrontDelts, Muscle.SideDelts), Equipment.Dumbbell, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("lateral_raise", MuscleGroup.Shoulders, listOf(Muscle.SideDelts), Equipment.Dumbbell, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("rear_delt_fly", MuscleGroup.Shoulders, listOf(Muscle.RearDelts), Equipment.Dumbbell, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("behind_the_neck_press", MuscleGroup.Shoulders, listOf(Muscle.FrontDelts, Muscle.SideDelts), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("push_press", MuscleGroup.Shoulders, listOf(Muscle.FrontDelts, Muscle.Triceps, Muscle.Quads), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("arnold_press", MuscleGroup.Shoulders, listOf(Muscle.FrontDelts, Muscle.SideDelts), Equipment.Dumbbell, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("machine_shoulder_press", MuscleGroup.Shoulders, listOf(Muscle.FrontDelts), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("smith_machine_shoulder_press", MuscleGroup.Shoulders, listOf(Muscle.FrontDelts), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("cable_lateral_raise", MuscleGroup.Shoulders, listOf(Muscle.SideDelts), Equipment.Machine, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("front_raise", MuscleGroup.Shoulders, listOf(Muscle.FrontDelts), Equipment.Dumbbell, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("upright_row", MuscleGroup.Shoulders, listOf(Muscle.SideDelts, Muscle.Traps), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("reverse_pec_deck", MuscleGroup.Shoulders, listOf(Muscle.RearDelts), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("face_pull", MuscleGroup.Shoulders, listOf(Muscle.RearDelts, Muscle.MidBack), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("band_pull_apart", MuscleGroup.Shoulders, listOf(Muscle.RearDelts, Muscle.MidBack), Equipment.Band, Measure.Reps, weighted = false),
        BuiltinExercise("barbell_curl", MuscleGroup.Arms, listOf(Muscle.Biceps), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("hammer_curl", MuscleGroup.Arms, listOf(Muscle.Biceps, Muscle.Forearms), Equipment.Dumbbell, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("dumbbell_curl", MuscleGroup.Arms, listOf(Muscle.Biceps), Equipment.Dumbbell, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("ez_bar_curl", MuscleGroup.Arms, listOf(Muscle.Biceps), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("preacher_curl", MuscleGroup.Arms, listOf(Muscle.Biceps), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("incline_dumbbell_curl", MuscleGroup.Arms, listOf(Muscle.Biceps), Equipment.Dumbbell, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("concentration_curl", MuscleGroup.Arms, listOf(Muscle.Biceps), Equipment.Dumbbell, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("cable_curl", MuscleGroup.Arms, listOf(Muscle.Biceps), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("machine_preacher_curl", MuscleGroup.Arms, listOf(Muscle.Biceps), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("dip", MuscleGroup.Arms, listOf(Muscle.Triceps, Muscle.LowerChest), Equipment.Bodyweight, Measure.Reps, weighted = true),
        BuiltinExercise("skull_crusher", MuscleGroup.Arms, listOf(Muscle.Triceps), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("triceps_pushdown", MuscleGroup.Arms, listOf(Muscle.Triceps), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("close_grip_bench_press", MuscleGroup.Arms, listOf(Muscle.Triceps, Muscle.MidChest), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("dumbbell_skull_crusher", MuscleGroup.Arms, listOf(Muscle.Triceps), Equipment.Dumbbell, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("seated_french_press", MuscleGroup.Arms, listOf(Muscle.Triceps), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("dumbbell_overhead_extension", MuscleGroup.Arms, listOf(Muscle.Triceps), Equipment.Dumbbell, Measure.Reps, weighted = true),
        BuiltinExercise("cable_overhead_extension", MuscleGroup.Arms, listOf(Muscle.Triceps), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("rope_pushdown", MuscleGroup.Arms, listOf(Muscle.Triceps), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("triceps_kickback", MuscleGroup.Arms, listOf(Muscle.Triceps), Equipment.Dumbbell, Measure.Reps, weighted = true, bySide = true),
        BuiltinExercise("bench_dip", MuscleGroup.Arms, listOf(Muscle.Triceps), Equipment.Bodyweight, Measure.Reps, weighted = true),
        BuiltinExercise("diamond_push_up", MuscleGroup.Arms, listOf(Muscle.Triceps, Muscle.MidChest), Equipment.Bodyweight, Measure.Reps, weighted = true),
        BuiltinExercise("crunch", MuscleGroup.Abs, listOf(Muscle.RectusAbs), Equipment.Bodyweight, Measure.Reps, weighted = true),
        BuiltinExercise("hanging_leg_raise", MuscleGroup.Abs, listOf(Muscle.RectusAbs), Equipment.Bodyweight, Measure.Reps, weighted = true),
        BuiltinExercise("plank", MuscleGroup.Abs, listOf(Muscle.RectusAbs, Muscle.Obliques), Equipment.Bodyweight, Measure.Time, weighted = true),
        BuiltinExercise("side_plank", MuscleGroup.Abs, listOf(Muscle.Obliques), Equipment.Bodyweight, Measure.Time, weighted = true, bySide = true),
        BuiltinExercise("ab_wheel_rollout", MuscleGroup.Abs, listOf(Muscle.RectusAbs), Equipment.Other, Measure.Reps, weighted = false),
        BuiltinExercise("cable_crunch", MuscleGroup.Abs, listOf(Muscle.RectusAbs), Equipment.Machine, Measure.Reps, weighted = true),
        BuiltinExercise("decline_crunch", MuscleGroup.Abs, listOf(Muscle.RectusAbs), Equipment.Bodyweight, Measure.Reps, weighted = true),
        BuiltinExercise("lying_leg_raise", MuscleGroup.Abs, listOf(Muscle.RectusAbs), Equipment.Bodyweight, Measure.Reps, weighted = false),
        BuiltinExercise("hanging_knee_raise", MuscleGroup.Abs, listOf(Muscle.RectusAbs), Equipment.Bodyweight, Measure.Reps, weighted = false),
        BuiltinExercise("russian_twist", MuscleGroup.Abs, listOf(Muscle.Obliques), Equipment.Bodyweight, Measure.Reps, weighted = true),
        BuiltinExercise("dead_hang", MuscleGroup.Arms, listOf(Muscle.Forearms), Equipment.Bodyweight, Measure.Time, weighted = true),
        BuiltinExercise("wrist_curl", MuscleGroup.Arms, listOf(Muscle.Forearms), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("reverse_curl", MuscleGroup.Arms, listOf(Muscle.Forearms, Muscle.Biceps), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("weighted_neck_flexion", MuscleGroup.Neck, listOf(), Equipment.Other, Measure.Reps, weighted = true),
        BuiltinExercise("kettlebell_swing", MuscleGroup.FullBody, listOf(Muscle.Glutes, Muscle.Hamstrings), Equipment.Kettlebell, Measure.Reps, weighted = true),
        BuiltinExercise("burpee", MuscleGroup.FullBody, listOf(), Equipment.Bodyweight, Measure.Reps, weighted = false),
        BuiltinExercise("farmers_walk", MuscleGroup.FullBody, listOf(Muscle.Forearms, Muscle.Traps), Equipment.Dumbbell, Measure.Time, weighted = true, bySide = true),
        BuiltinExercise("power_clean", MuscleGroup.FullBody, listOf(Muscle.Glutes, Muscle.Traps, Muscle.Quads), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("thruster", MuscleGroup.FullBody, listOf(Muscle.Quads, Muscle.FrontDelts), Equipment.Barbell, Measure.Reps, weighted = true),
        BuiltinExercise("jump_rope", MuscleGroup.FullBody, listOf(Muscle.Calves), Equipment.Other, Measure.Time, weighted = false),
    )

    private val byKey: Map<String, BuiltinExercise> = all.associateBy { it.key }
}
