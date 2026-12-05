package io.github.personan1.trainingloop.ui.common

import android.content.Context
import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.ExerciseSummary
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.Muscle
import io.github.personan1.trainingloop.core.MuscleGroup
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.data.TEST_SDK
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class UiFormatTest {
    private val resources: Resources get() = ApplicationProvider.getApplicationContext<Context>().resources

    @Test
    fun everyEnumHasATitle() {
        MuscleGroup.entries.forEach { assert(it.title(resources).isNotBlank()) }
        Muscle.entries.forEach { assert(it.title(resources).isNotBlank()) }
        Equipment.entries.forEach { assert(it.title(resources).isNotBlank()) }
        Measure.entries.forEach { assert(it.title(resources).isNotBlank()) }
        assertEquals("Full Body", MuscleGroup.FullBody.title(resources))
        assertEquals("Dumbbells", Equipment.Dumbbell.title(resources))
        assertEquals("Reps and Time", Measure.RepsAndTime.title(resources))
        assertEquals("Quads, Glutes", listOf(Muscle.Quads, Muscle.Glutes).titles(resources))
    }

    @Test
    @Config(qualifiers = "ru")
    fun russianTitles() {
        assertEquals("Всё тело", MuscleGroup.FullBody.title(resources))
        assertEquals("Бицепс бедра", Muscle.Hamstrings.title(resources))
        assertEquals("Повторы и время", Measure.RepsAndTime.title(resources))
    }

    @Test
    fun weightFollowsTheUnit() {
        assertEquals("62.5 kg", resources.weightText(62.5, WeightUnit.Kg))
        assertEquals("100 kg", resources.weightText(100.0, WeightUnit.Kg))
        assertEquals("137.79 lb", resources.weightText(62.5, WeightUnit.Lb))
    }

    @Test
    @Config(qualifiers = "ru")
    fun russianWeight() {
        assertEquals("62,5 кг", resources.weightText(62.5, WeightUnit.Kg))
        assertEquals("137,79 фнт", resources.weightText(62.5, WeightUnit.Lb))
    }

    @Test
    fun secondsAndRepsInTime() {
        assertEquals("0:45", minuteSecondText(45))
        assertEquals("75:00", minuteSecondText(4500))
        assertEquals("60 s", resources.secondsText(60))
        assertEquals("89 s", resources.secondsText(89))
        assertEquals("1:30", resources.secondsText(90))
        assertEquals("25 in 60 s", resources.repsInTimeText("25", 60))
    }

    @Test
    fun templateFormat() {
        assertEquals("1 rep", TemplateFormat.reps(resources, 1..1))
        assertEquals("8 reps", TemplateFormat.reps(resources, 8..8))
        assertEquals("8–12 reps", TemplateFormat.reps(resources, 8..12))
        assertEquals("1 set", TemplateFormat.sets(resources, 1))
        assertEquals("3 exercises", TemplateFormat.exercises(resources, 3))
        assertEquals("~25 min", TemplateFormat.minutes(resources, 25))
    }

    @Test
    @Config(qualifiers = "ru")
    fun russianPlurals() {
        assertEquals("1 подход", TemplateFormat.sets(resources, 1))
        assertEquals("3 подхода", TemplateFormat.sets(resources, 3))
        assertEquals("5 подходов", TemplateFormat.sets(resources, 5))
        assertEquals("21 подход", TemplateFormat.sets(resources, 21))
        assertEquals("8–12 повт", TemplateFormat.reps(resources, 8..12))
        assertEquals("5 упр.", TemplateFormat.exercises(resources, 5))
    }

    @Test
    fun setTexts() {
        val kg = WeightUnit.Kg
        assertEquals("80 kg × 5", StatsFormat.set(resources, PlannedSet(reps = 5, weightKg = 80.0), Equipment.Barbell, kg))
        assertEquals("+10 kg × 8", StatsFormat.set(resources, PlannedSet(reps = 8, weightKg = 10.0), Equipment.Bodyweight, kg))
        assertEquals("15 reps", StatsFormat.set(resources, PlannedSet(reps = 15), Equipment.Bodyweight, kg))
        assertEquals("1:30", StatsFormat.set(resources, PlannedSet(seconds = 90), Equipment.Bodyweight, kg))
        assertEquals(
            "16 kg × 25 in 60 s",
            StatsFormat.set(resources, PlannedSet(reps = 25, seconds = 60, weightKg = 16.0), Equipment.Kettlebell, kg),
        )
        val split = PlannedSet(reps = 10, weightKg = 14.0, right = PlannedSet.Side(reps = 9, weightKg = 12.0))
        assertEquals("L 14 kg × 10 / R 12 kg × 9", StatsFormat.set(resources, split, Equipment.Dumbbell, kg))
        assertEquals(
            "60 kg × 10 · 70 kg × 5",
            StatsFormat.sets(
                resources,
                listOf(PlannedSet(reps = 10, weightKg = 60.0), PlannedSet(reps = 5, weightKg = 70.0)),
                Equipment.Barbell,
                kg,
            ),
        )
    }

    @Test
    fun dateShowsTheYearOnlyWhenItIsNotThisOne() {
        val now = LocalDate.of(2026, 12, 5).atStartOfDay().toInstant(ZoneOffset.UTC)
        val sameYear = LocalDate.of(2026, 9, 27).atStartOfDay().toInstant(ZoneOffset.UTC)
        val lastYear = LocalDate.of(2025, 9, 27).atStartOfDay().toInstant(ZoneOffset.UTC)
        // en-US order, as iOS in that region ("27 Sep" in en-GB).
        assertEquals("Sep 27", StatsFormat.date(resources, sameYear, now, ZoneOffset.UTC))
        assert(StatsFormat.date(resources, lastYear, now, ZoneOffset.UTC).contains("2025"))
    }

    @Test
    fun catalogSummaryLine() {
        val kg = WeightUnit.Kg
        assertEquals("Barbell · not done yet", resources.summaryLine(ExerciseSummary(0, null), Equipment.Barbell, kg))
        assertEquals(
            "Barbell · 14 workouts · 80 kg × 6",
            resources.summaryLine(ExerciseSummary(14, ExerciseSummary.Best.Weight(80.0, 6)), Equipment.Barbell, kg),
        )
        assertEquals(
            "Bodyweight · 1 workout · +10 kg × 6",
            resources.summaryLine(ExerciseSummary(1, ExerciseSummary.Best.Weight(10.0, 6)), Equipment.Bodyweight, kg),
        )
        assertEquals("1:30", resources.bestText(ExerciseSummary.Best.Seconds(90), Equipment.Other, kg))
        assertEquals("25 in 60 s", resources.bestText(ExerciseSummary.Best.RepsIn(25, 60, null), Equipment.Other, kg))
        assertEquals(
            "16 kg × 25 in 60 s",
            resources.bestText(ExerciseSummary.Best.RepsIn(25, 60, 16.0), Equipment.Kettlebell, kg),
        )
    }

    @Test
    @Config(qualifiers = "ru")
    fun russianSummaryLine() {
        assertEquals(
            "Штанга · 14 трен. · 80 кг × 6",
            resources.summaryLine(ExerciseSummary(14, ExerciseSummary.Best.Weight(80.0, 6)), Equipment.Barbell, WeightUnit.Kg),
        )
        assertEquals("Штанга · ещё не делали", resources.summaryLine(ExerciseSummary(0, null), Equipment.Barbell, WeightUnit.Kg))
    }
}
