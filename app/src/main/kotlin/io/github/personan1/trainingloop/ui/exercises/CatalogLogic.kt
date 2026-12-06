package io.github.personan1.trainingloop.ui.exercises

import androidx.compose.runtime.Immutable
import io.github.personan1.trainingloop.core.ExerciseFilter
import io.github.personan1.trainingloop.core.ExerciseSearch
import io.github.personan1.trainingloop.core.Muscle
import io.github.personan1.trainingloop.core.MuscleGroup
import io.github.personan1.trainingloop.data.ExerciseEntity
import java.text.Collator
import java.util.Locale
import java.util.UUID

/** One group of the catalog list (iOS `CatalogSection`): the exercises of a primary muscle group. */
@Immutable
data class CatalogSection(val group: MuscleGroup, val exercises: List<ExerciseEntity>)

/**
 * Exercises that pass the filter and the search, grouped by primary group in catalog order, sorted by name inside
 * a group (iOS `CatalogSection.make`). [done]: exercises with a finished workout, for "Only Done".
 */
fun catalogSections(
    exercises: List<ExerciseEntity>,
    filter: ExerciseFilter,
    search: String,
    done: Set<UUID> = emptySet(),
    locale: Locale = Locale.getDefault(),
): List<CatalogSection> {
    val visible = exercises.filter { exercise ->
        filter.matches(
            primaryGroup = exercise.primaryGroup,
            muscles = exercise.muscles,
            equipment = exercise.equipment,
            isCustom = exercise.isCustom,
            isDone = exercise.id in done,
        ) && ExerciseSearch.matches(search, exercise.allNames)
    }
    val byGroup = visible.groupBy { it.primaryGroup }
    val names = nameComparator(locale)
    return MuscleGroup.entries.mapNotNull { group ->
        val members = byGroup[group] ?: return@mapNotNull null
        CatalogSection(group, members.sortedWith(compareBy(names) { it.name }))
    }
}

/**
 * Swift `localizedStandardCompare`: case- and accent-insensitive in the interface language, numbers by value
 * ("Row 2" before "Row 10").
 */
internal fun nameComparator(locale: Locale): Comparator<String> {
    val collator = Collator.getInstance(locale).apply { strength = Collator.SECONDARY }
    return Comparator { a, b ->
        val left = chunks(a)
        val right = chunks(b)
        for (i in 0 until minOf(left.size, right.size)) {
            val x = left[i]
            val y = right[i]
            val result = if (x.first().isDigit() && y.first().isDigit()) {
                x.toBigInteger().compareTo(y.toBigInteger()).takeIf { it != 0 } ?: x.length.compareTo(y.length)
            } else {
                collator.compare(x, y)
            }
            if (result != 0) return@Comparator result
        }
        left.size.compareTo(right.size).takeIf { it != 0 } ?: a.compareTo(b)
    }
}

private fun chunks(text: String): List<String> {
    if (text.isEmpty()) return emptyList()
    val result = mutableListOf<String>()
    val current = StringBuilder()
    var digits = text.first().isDigit()
    for (char in text) {
        if (char.isDigit() != digits) {
            result += current.toString()
            current.clear()
            digits = char.isDigit()
        }
        current.append(char)
    }
    result += current.toString()
    return result
}

/** The filter with the group set as the menu does it: a muscle of another group goes (Swift `didSet`). */
fun ExerciseFilter.withGroup(group: MuscleGroup?): ExerciseFilter = copy(group = group)

fun ExerciseFilter.withMuscle(muscle: Muscle?): ExerciseFilter = copy(muscle = muscle)
