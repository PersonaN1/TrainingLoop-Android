package io.github.personan1.trainingloop.ui.common

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.Muscle
import io.github.personan1.trainingloop.core.MuscleGroup

// iOS Components/ExerciseTitles.swift: display names of the catalog enums. Exercise names themselves come from
// core (`ExerciseEntity.name`, `BuiltinExercise.name`), never from resources.

@get:StringRes
val MuscleGroup.titleRes: Int
    get() = when (this) {
        MuscleGroup.Chest -> R.string.group_chest
        MuscleGroup.Back -> R.string.group_back
        MuscleGroup.Shoulders -> R.string.group_shoulders
        MuscleGroup.Arms -> R.string.group_arms
        MuscleGroup.Legs -> R.string.group_legs
        MuscleGroup.Abs -> R.string.group_abs
        MuscleGroup.Neck -> R.string.group_neck
        MuscleGroup.FullBody -> R.string.group_full_body
        MuscleGroup.Other -> R.string.group_other
    }

@get:StringRes
val Muscle.titleRes: Int
    get() = when (this) {
        Muscle.UpperChest -> R.string.muscle_upper_chest
        Muscle.MidChest -> R.string.muscle_mid_chest
        Muscle.LowerChest -> R.string.muscle_lower_chest
        Muscle.Lats -> R.string.muscle_lats
        Muscle.MidBack -> R.string.muscle_mid_back
        Muscle.Traps -> R.string.muscle_traps
        Muscle.LowerBack -> R.string.muscle_lower_back
        Muscle.FrontDelts -> R.string.muscle_front_delts
        Muscle.SideDelts -> R.string.muscle_side_delts
        Muscle.RearDelts -> R.string.muscle_rear_delts
        Muscle.Biceps -> R.string.muscle_biceps
        Muscle.Triceps -> R.string.muscle_triceps
        Muscle.Forearms -> R.string.muscle_forearms
        Muscle.Quads -> R.string.muscle_quads
        Muscle.Hamstrings -> R.string.muscle_hamstrings
        Muscle.Glutes -> R.string.muscle_glutes
        Muscle.Adductors -> R.string.muscle_adductors
        Muscle.Calves -> R.string.muscle_calves
        Muscle.RectusAbs -> R.string.muscle_rectus_abs
        Muscle.Obliques -> R.string.muscle_obliques
    }

@get:StringRes
val Equipment.titleRes: Int
    get() = when (this) {
        Equipment.Bodyweight -> R.string.equipment_bodyweight
        Equipment.Barbell -> R.string.equipment_barbell
        Equipment.Dumbbell -> R.string.equipment_dumbbell
        Equipment.Kettlebell -> R.string.equipment_kettlebell
        Equipment.Machine -> R.string.equipment_machine
        Equipment.Band -> R.string.equipment_band
        Equipment.Other -> R.string.equipment_other
    }

/** "Exercise type" in the form (DESIGN V10): users never see the word "measure". */
@get:StringRes
val Measure.titleRes: Int
    get() = when (this) {
        Measure.Reps -> R.string.measure_reps
        Measure.Time -> R.string.measure_time
        Measure.RepsAndTime -> R.string.measure_reps_and_time
    }

@Composable
fun MuscleGroup.title(): String = stringResource(titleRes)

@Composable
fun Muscle.title(): String = stringResource(titleRes)

@Composable
fun Equipment.title(): String = stringResource(titleRes)

@Composable
fun Measure.title(): String = stringResource(titleRes)

fun MuscleGroup.title(resources: Resources): String = resources.getString(titleRes)

fun Muscle.title(resources: Resources): String = resources.getString(titleRes)

fun Equipment.title(resources: Resources): String = resources.getString(titleRes)

fun Measure.title(resources: Resources): String = resources.getString(titleRes)

/** "Quads, Glutes" (iOS `[Muscle].titles`). */
fun List<Muscle>.titles(resources: Resources): String = joinToString(", ") { it.title(resources) }

/** "Quads, Glutes" (iOS `[Muscle].titles`). */
@Composable
fun List<Muscle>.titles(): String = titles(uiResources())
