package io.github.personan1.trainingloop.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExerciseNameTest {
    @Test
    fun cleanedTrimsAndCollapsesSpaces() {
        assertEquals("Жим лёжа", ExerciseName.cleaned("  Жим   лёжа \n"))
        assertEquals(60, ExerciseName.cleaned("a".repeat(70)).graphemeCount)
    }

    @Test
    fun emptyNameIsRejected() {
        assertEquals(ExerciseName.Problem.Empty, ExerciseName.problem("   ", otherNames = emptyList()))
    }

    @Test
    fun duplicatesIgnoreCaseDiacriticsAndSpacing() {
        val others = listOf("Жим лёжа", "Pull-up")
        assertEquals(ExerciseName.Problem.Duplicate, ExerciseName.problem(" жим  лежа", otherNames = others))
        assertEquals(ExerciseName.Problem.Duplicate, ExerciseName.problem("PULL-UP", otherNames = others))
        assertNull(ExerciseName.problem("Жим стоя", otherNames = others))
    }

    /** Swift walks characters (grapheme clusters) and splits on the Unicode White_Space property only. */
    @Test
    fun cleanedSplitsCharactersOnSwiftWhitespace() {
        assertEquals("a b", ExerciseName.cleaned("a \u0301b"))
        assertEquals("x", ExerciseName.cleaned(" \u0301x"))
        assertEquals("a\u001Fb", ExerciseName.cleaned("a\u001Fb"))
        assertEquals("a\u001Cb", ExerciseName.cleaned("a\u001Cb"))
        assertEquals("a b", ExerciseName.cleaned("a\u0085b"))
        assertEquals("a b", ExerciseName.cleaned("a\u00A0b"))
        assertEquals("a\u200Bb", ExerciseName.cleaned("a\u200Bb"))
        assertEquals("a b", ExerciseName.cleaned("a\u2028b"))
        assertEquals("a\uFEFFb", ExerciseName.cleaned("a\uFEFFb"))
        assertEquals("a b", ExerciseName.cleaned("a\r\nb"))
    }

    /** Expected values from Foundation's `folding(options:locale:)` on macOS. */
    @Test
    fun keyFoldsLikeFoundation() {
        val expected = listOf(
            "Straße" to "strasse",
            "\u1E9E" to "ss",
            "\uFB01t" to "fit",
            "\uFB03" to "ffi",
            "\uFB05" to "st",
            "\uFB13" to "\u0574\u0576",
            "ΣΑΣ" to "σασ",
            "ΣΑΣ σ" to "σασ σ",
            "\u0149" to "\u02BCn",
            "\u01C5" to "\u01C6",
            "\u01CA" to "\u01CC",
            "\u0131" to "\u0131",
            "\u0130" to "i",
            "\u1FB3" to "\u03B1",
            "\u212A" to "k",
            "\u2126" to "\u03C9",
            "\u017F" to "s",
            "\u2163" to "\u2173",
            "\u338F" to "\u338F",
            "\u2460" to "\u2460",
            "é" to "e",
            "\u00C5" to "a",
            "\uFF76\uFF9E" to "\u30AB\uFF9E",
            "\uFF8A\uFF9F" to "\u30CF\uFF9F",
            "\uFF8A\uFF9F\uFF9F" to "\u30CF\uFF9F\uFF9F",
            "\uFF8A\uFF9Fa" to "\u30CF\uFF9Fa",
            "\uFF76\uFF9E\uFF76\uFF9E" to "\u30AB\uFF9E\u30AB\uFF9E",
            "\u30AB\uFF9E" to "\u30AB\uFF9E",
            "\uFF71\uFF9F" to "\u30A2\uFF9F",
            "\uFF9F" to "\u309A",
            "\uFF9E" to "\u3099",
            "\uFF9Fa" to "\u309Aa",
            "a\uFF9F" to "a",
            "a\uFF9E" to "a",
            "ab\u0301\uFF9F" to "ab",
            "\uFF76" to "\u30AB",
            "\uFF67" to "\u30A1",
            "\uFFC2" to "\u1161",
            "\uFFE0" to "\u00A2",
            "\uFF28\uFF45\uFF4C\uFF4C\uFF4F\u3000\uFF37" to "hello w",
            "\uFF21\uFF22" to "ab",
            "\uFF21\uFF9E" to "a",
            "1\uFF9E" to "1",
            "\uFFE3" to "\uFFE3",
            "\u304B\uFF9E" to "\u304B\uFF9E",
            "\u30FC\uFF9E" to "\u30FC\uFF9E",
            "\u6F22\uFF9E" to "\u6F22\uFF9E",
            "\u3131\uFF9E" to "\u3131\uFF9E",
            "\uFF70\uFF9E" to "\u30FC\uFF9E",
            "\uFF76\uFF9E\uFF9E" to "\u30AB\uFF9E\uFF9E",
            "\uFF76\u0301" to "\u30AB\u0301",
            "\u30AB\u0301" to "\u30AB",
            "\u0301\uFF9E" to "\u0301",
            "\uFF9E\u0301" to "\u3099\u0301",
        )
        for ((name, key) in expected) assertEquals(key, ExerciseName.key(name), name)
        assertEquals(ExerciseName.Problem.Duplicate, ExerciseName.problem("Strasse", otherNames = listOf("Straße")))
        assertEquals(ExerciseName.Problem.Duplicate, ExerciseName.problem("fit", otherNames = listOf("\uFB01t")))
    }

    @Test
    fun copyNameFindsAFreeNumber() {
        assertEquals("Присед (2)", ExerciseName.copyName(of = "Присед", otherNames = listOf("Присед")))
        assertEquals("Присед (3)", ExerciseName.copyName(of = "Присед", otherNames = listOf("Присед", "присед (2)")))
        val long = "x".repeat(60)
        val copy = ExerciseName.copyName(of = long, otherNames = listOf(long))
        assertEquals(60, copy.graphemeCount)
        assertTrue(copy.endsWith(" (2)"))
    }
}

class ExerciseFilterTest {
    @Test
    fun emptyFilterMatchesEverything() {
        val filter = ExerciseFilter()
        assertFalse(filter.isActive)
        assertTrue(filter.matches(primaryGroup = MuscleGroup.Back, equipment = Equipment.Barbell, isCustom = false))
    }

    @Test
    fun conditionsCombine() {
        val filter = ExerciseFilter(group = MuscleGroup.Back, equipment = Equipment.Machine, onlyCustom = true)
        assertEquals(3, filter.activeCount)
        assertTrue(filter.matches(primaryGroup = MuscleGroup.Back, equipment = Equipment.Machine, isCustom = true))
        assertFalse(filter.matches(primaryGroup = MuscleGroup.Back, equipment = Equipment.Machine, isCustom = false))
        assertFalse(filter.matches(primaryGroup = MuscleGroup.Chest, equipment = Equipment.Machine, isCustom = true))
        assertFalse(filter.matches(primaryGroup = MuscleGroup.Back, equipment = Equipment.Band, isCustom = true))
    }

    @Test
    fun muscleNarrowsItsGroup() {
        var filter = ExerciseFilter(group = MuscleGroup.Legs, muscle = Muscle.Glutes)
        assertEquals(2, filter.activeCount)
        assertTrue(
            filter.matches(
                primaryGroup = MuscleGroup.Legs, muscles = listOf(Muscle.Quads, Muscle.Glutes),
                equipment = Equipment.Barbell, isCustom = false,
            ),
        )
        assertFalse(
            filter.matches(
                primaryGroup = MuscleGroup.Legs, muscles = listOf(Muscle.Quads),
                equipment = Equipment.Barbell, isCustom = false,
            ),
        )
        assertFalse(
            filter.matches(
                primaryGroup = MuscleGroup.Back, muscles = listOf(Muscle.Glutes),
                equipment = Equipment.Barbell, isCustom = false,
            ),
        )
        filter = filter.copy(group = MuscleGroup.Back)
        assertNull(filter.muscle)
        assertNull(ExerciseFilter(group = MuscleGroup.Chest, muscle = Muscle.Glutes).muscle)
    }

    /** Swift's `muscle` takes any muscle; `group`'s `didSet` runs on every assignment, the same group included. */
    @Test
    fun assigningTheSameGroupDropsAMuscleOfAnother() {
        var filter = ExerciseFilter(group = MuscleGroup.Legs)
        filter = filter.copy(muscle = Muscle.Biceps)
        assertEquals(Muscle.Biceps, filter.muscle)
        assertEquals(2, filter.activeCount)
        filter = filter.copy(group = MuscleGroup.Legs)
        assertNull(filter.muscle)
        assertEquals(1, filter.activeCount)
        val glutes = ExerciseFilter(group = MuscleGroup.Legs, muscle = Muscle.Glutes).copy(group = MuscleGroup.Legs)
        assertEquals(Muscle.Glutes, glutes.muscle)
    }

    @Test
    fun onlyDoneKeepsExercisesWithWorkouts() {
        val filter = ExerciseFilter(onlyDone = true)
        assertEquals(1, filter.activeCount)
        assertTrue(
            filter.matches(primaryGroup = MuscleGroup.Chest, equipment = Equipment.Barbell, isCustom = false, isDone = true),
        )
        assertFalse(
            filter.matches(primaryGroup = MuscleGroup.Chest, equipment = Equipment.Barbell, isCustom = false, isDone = false),
        )
    }
}

class ExerciseSearchTest {
    @Test
    fun everyWordMustMatch() {
        assertTrue(ExerciseSearch.matches("тяга накл", names = listOf("Тяга штанги в наклоне")))
        assertFalse(ExerciseSearch.matches("тяга блок", names = listOf("Тяга штанги в наклоне")))
        assertTrue(ExerciseSearch.matches("  ", names = listOf("Anything")))
    }

    @Test
    fun matchesAnyLanguageAndIgnoresYo() {
        val names = listOf("Жим лёжа", "Bench Press")
        assertTrue(ExerciseSearch.matches("bench", names = names))
        assertTrue(ExerciseSearch.matches("лежа", names = names))
    }

    @Test
    fun matchesFullCaseFolding() {
        assertTrue(ExerciseSearch.matches("strasse", names = listOf("Straße")))
        assertTrue(ExerciseSearch.matches("STRASSE", names = listOf("straße")))
    }
}

class ExerciseSummaryTest {
    private val day1 = date(0)
    private val day2 = date(86_400)

    @Test
    fun weightedBestIsHeaviestThenMostReps() {
        val summary = ExerciseSummary(
            sets = listOf(
                PerformedSet(reps = 10, weightKg = 60.0, workoutStartedAt = day1),
                PerformedSet(reps = 5, weightKg = 80.0, workoutStartedAt = day1),
                PerformedSet(reps = 6, weightKg = 80.0, workoutStartedAt = day2),
            ),
            measure = Measure.Reps,
        )
        assertEquals(2, summary.workoutCount)
        assertEquals(ExerciseSummary.Best.Weight(kg = 80.0, reps = 6), summary.best)
    }

    @Test
    fun withoutWeightBestIsMostReps() {
        val summary = ExerciseSummary(
            sets = listOf(
                PerformedSet(reps = 20, workoutStartedAt = day1),
                PerformedSet(reps = 25, weightKg = 0.0, workoutStartedAt = day1),
            ),
            measure = Measure.Reps,
        )
        assertEquals(ExerciseSummary.Best.Reps(25), summary.best)
    }

    @Test
    fun timedBestIsLongest() {
        val summary = ExerciseSummary(
            sets = listOf(
                PerformedSet(seconds = 45, workoutStartedAt = day1),
                PerformedSet(seconds = 60, workoutStartedAt = day1),
            ),
            measure = Measure.Time,
        )
        assertEquals(ExerciseSummary.Best.Seconds(60), summary.best)
    }

    @Test
    fun noSetsMeansNotDoneYet() {
        val summary = ExerciseSummary(sets = emptyList(), measure = Measure.Reps)
        assertEquals(0, summary.workoutCount)
        assertNull(summary.best)
    }
}
