package io.github.personan1.trainingloop.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BuiltinExercisesTest {
    private val all = BuiltinExercises.all

    @Test
    fun matchesApprovedList() {
        assertEquals(126, all.size)
    }

    @Test
    fun keysAreUniqueSnakeCase() {
        assertEquals(all.size, all.map { it.key }.toSet().size)
        for (exercise in all) {
            assertTrue(exercise.key.all { it.isLowerCase() || it.isDigit() || it == '_' }, exercise.key)
        }
    }

    /** Exercise names are unique (SPEC D8) in every language. */
    @Test
    fun namesAreUniquePerLanguage() {
        for (language in listOf("en", "ru")) {
            val names = all.map { it.name(language) }
            assertEquals(all.size, names.toSet().size, language)
        }
    }

    /** Built-in names don't clash with each other under the uniqueness rule either (case, ё/е, spacing). */
    @Test
    fun namesDifferAfterFolding() {
        for (language in listOf("en", "ru")) {
            val keys = all.map { ExerciseName.key(it.name(language)) }
            assertEquals(all.size, keys.toSet().size, language)
        }
    }

    /** Every key has a name in every language; a missing one would show the raw key. */
    @Test
    fun everyNameIsTranslated() {
        for (exercise in all) {
            for (language in listOf("en", "ru")) {
                val name = exercise.name(language)
                assertTrue(name.isNotEmpty() && name != exercise.key, "${exercise.key} in $language")
            }
        }
    }

    @Test
    fun timedExercises() {
        val timed = all.filter { it.measure == Measure.Time }.map { it.key }
        assertEquals(listOf("wall_sit", "plank", "side_plank", "dead_hang", "farmers_walk", "jump_rope"), timed)
    }

    @Test
    fun unweightedExercises() {
        val unweighted = all.filter { !it.weighted }.map { it.key }
        assertEquals(
            listOf(
                "air_squat", "jump_squat", "nordic_curl", "band_pull_apart", "ab_wheel_rollout",
                "lying_leg_raise", "hanging_knee_raise", "burpee", "jump_rope",
            ),
            unweighted,
        )
    }

    @Test
    fun looksUpByKeyAndLanguage() {
        val pullUp = assertNotNull(BuiltinExercises.exercise("pull_up"))
        assertEquals(MuscleGroup.Back, pullUp.primaryGroup)
        assertEquals(Equipment.Bodyweight, pullUp.equipment)
        assertEquals("Подтягивания", pullUp.name("ru"))
        assertEquals("Pull-up", pullUp.name("en"))
        assertEquals("Pull-up", pullUp.name("de"))
        assertEquals("Фермерская прогулка", BuiltinExercises.exercise("farmers_walk")?.name("ru"))
        assertNull(BuiltinExercises.exercise("missing"))
    }

    /** Swift looks the name up in "<code>.lproj": only an exact "ru" or "en" matches, anything else is English. */
    @Test
    fun languageCodeMatchesExactly() {
        val squat = assertNotNull(BuiltinExercises.exercise("barbell_back_squat"))
        assertEquals("Barbell Back Squat", squat.name("en"))
        assertEquals("Barbell Back Squat", squat.name("ru-RU"))
        assertEquals("Barbell Back Squat", squat.name("ru_RU"))
        assertEquals("Barbell Back Squat", squat.name("RU"))
        assertEquals(squat.name("ru"), BuiltinExercises.exercise("barbell_back_squat")?.name("ru"))
        assertTrue(squat.name("ru") != squat.name("en"))
    }

    /** "Other" is for the user's own exercises that fit no group. */
    @Test
    fun everyMuscleGroupIsCovered() {
        assertEquals(MuscleGroup.entries.toSet() - MuscleGroup.Other, all.map { it.primaryGroup }.toSet())
    }

    @Test
    fun oldGroupsReadAsTheirNewGroup() {
        for (raw in listOf("quads", "hamstrings", "glutes", "calves")) {
            assertEquals(MuscleGroup.Legs, MuscleGroup.fromStoredRawValue(raw))
            assertEquals(MuscleGroup.Legs, Muscle.fromRawValue(raw)?.group)
        }
        assertEquals(MuscleGroup.Back, MuscleGroup.fromStoredRawValue("traps"))
        for (raw in listOf("biceps", "triceps", "forearms")) {
            assertEquals(MuscleGroup.Arms, MuscleGroup.fromStoredRawValue(raw))
            assertEquals(MuscleGroup.Arms, Muscle.fromRawValue(raw)?.group)
        }
        assertEquals(MuscleGroup.Chest, MuscleGroup.fromStoredRawValue("chest"))
        assertNull(MuscleGroup.fromStoredRawValue("unknown"))
    }

    /** Every divided group has built-in exercises aimed at each of its muscles. */
    @Test
    fun everyMuscleIsTargeted() {
        assertEquals(Muscle.entries.toSet(), all.flatMap { it.muscles }.toSet())
        for (exercise in all) {
            assertEquals(exercise.muscles.size, exercise.muscles.toSet().size, exercise.key)
        }
    }

    /** The muscles of an exercise's own group come first: they are what it aims at. */
    @Test
    fun ownGroupMusclesFirst() {
        for (exercise in all.filter { it.muscles.isNotEmpty() && it.primaryGroup.muscles.isNotEmpty() }) {
            assertEquals(exercise.primaryGroup, exercise.muscles[0].group, exercise.key)
        }
    }

    /** One arm at a time or a dumbbell in each hand; one dumbbell in both hands is not (D23). */
    @Test
    fun eachSideExercisesHaveBothSides() {
        assertTrue(assertNotNull(BuiltinExercises.exercise("one_arm_dumbbell_row")).bySide)
        assertTrue(assertNotNull(BuiltinExercises.exercise("concentration_curl")).bySide)
        assertTrue(assertNotNull(BuiltinExercises.exercise("dumbbell_curl")).bySide)
        assertTrue(assertNotNull(BuiltinExercises.exercise("dumbbell_bench_press")).bySide)
        assertFalse(assertNotNull(BuiltinExercises.exercise("goblet_squat")).bySide)
        assertFalse(assertNotNull(BuiltinExercises.exercise("barbell_curl")).bySide)
    }

    @Test
    fun cableReadsAsMachine() {
        assertEquals(Equipment.Machine, Equipment.fromStoredRawValue("cable"))
        assertEquals(Equipment.Band, Equipment.fromStoredRawValue("band"))
        assertFalse(all.any { it.equipment.rawValue == "cable" })
    }
}
