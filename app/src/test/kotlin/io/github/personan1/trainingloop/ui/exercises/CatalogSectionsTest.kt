package io.github.personan1.trainingloop.ui.exercises

import io.github.personan1.trainingloop.core.BuiltinExercises
import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.ExerciseFilter
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.Muscle
import io.github.personan1.trainingloop.core.MuscleGroup
import io.github.personan1.trainingloop.data.ExerciseEntity
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

/** iOS `CatalogSection.make`: filter, search, grouping and order of the catalog (DESIGN V10). */
class CatalogSectionsTest {
    private fun custom(
        name: String,
        group: MuscleGroup = MuscleGroup.Legs,
        equipment: Equipment = Equipment.Barbell,
        muscles: List<Muscle> = emptyList(),
    ) = ExerciseEntity.custom(name, Measure.Reps, weighted = true, primaryGroup = group, equipment = equipment)
        .withMuscles(muscles)

    private val squat = ExerciseEntity.builtin(BuiltinExercises.exercise("barbell_back_squat")!!)

    private fun names(sections: List<CatalogSection>) = sections.map { section -> section.group to section.exercises.map { it.name } }

    @Test
    fun groupsInCatalogOrderAndNamesSortedInside() {
        val list = listOf(
            custom("row 10", MuscleGroup.Back),
            custom("Lunge"),
            custom("Row 2", MuscleGroup.Back),
            custom("Bench", MuscleGroup.Chest),
            custom("curl", MuscleGroup.Arms),
            custom("Calf Raise"),
        )
        val sections = catalogSections(list, ExerciseFilter(), "", locale = Locale.ENGLISH)
        assertEquals(
            listOf(
                MuscleGroup.Chest to listOf("Bench"),
                MuscleGroup.Back to listOf("Row 2", "row 10"),
                MuscleGroup.Arms to listOf("curl"),
                MuscleGroup.Legs to listOf("Calf Raise", "Lunge"),
            ),
            names(sections),
        )
    }

    @Test
    fun filterByGroupMuscleEquipmentCustomAndDone() {
        val quads = custom("Quad Thing", muscles = listOf(Muscle.Quads), equipment = Equipment.Machine)
        val glutes = custom("Glute Thing", muscles = listOf(Muscle.Glutes))
        val bench = custom("Bench", MuscleGroup.Chest)
        val list = listOf(quads, glutes, bench, squat)

        fun visible(filter: ExerciseFilter, done: Set<java.util.UUID> = emptySet()) =
            catalogSections(list, filter, "", done, Locale.ENGLISH).flatMap { it.exercises }.map { it.name }.toSet()

        assertEquals(setOf("Bench"), visible(ExerciseFilter(group = MuscleGroup.Chest)))
        assertEquals(setOf("Quad Thing", squat.name), visible(ExerciseFilter(group = MuscleGroup.Legs, muscle = Muscle.Quads)))
        assertEquals(setOf("Quad Thing"), visible(ExerciseFilter(equipment = Equipment.Machine)))
        assertEquals(setOf("Quad Thing", "Glute Thing", "Bench"), visible(ExerciseFilter(onlyCustom = true)))
        assertEquals(setOf(squat.name), visible(ExerciseFilter(onlyDone = true), done = setOf(squat.id)))
    }

    @Test
    fun searchMatchesEveryWordAndBuiltinNamesInBothLanguages() {
        val list = listOf(squat, custom("Front Box Jump"))
        fun found(query: String) = catalogSections(list, ExerciseFilter(), query, locale = Locale.ENGLISH)
            .flatMap { it.exercises }.map { it.id }

        assertEquals(listOf(squat.id), found("присед"))
        assertEquals(listOf(squat.id), found("back  SQUAT"))
        assertEquals(1, found("box front").size)
        assertEquals(emptyList(), found("deadlift"))
        assertEquals(2, found("   ").size)
    }

    @Test
    fun choosingAnotherGroupDropsItsMuscle() {
        val filter = ExerciseFilter(group = MuscleGroup.Legs, muscle = Muscle.Quads)
        assertEquals(null, filter.withGroup(MuscleGroup.Chest).muscle)
        assertEquals(Muscle.Quads, filter.withGroup(MuscleGroup.Legs).muscle)
        assertEquals(null, filter.withGroup(null).muscle)
    }
}
