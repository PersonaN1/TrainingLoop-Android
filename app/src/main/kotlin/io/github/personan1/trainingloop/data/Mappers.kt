package io.github.personan1.trainingloop.data

import io.github.personan1.trainingloop.core.Muscle
import io.github.personan1.trainingloop.core.MuscleGroup
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.core.TemplateExercise
import io.github.personan1.trainingloop.core.TemplateItem
import io.github.personan1.trainingloop.core.TemplateSuperset
import io.github.personan1.trainingloop.core.WorkoutFacts
import java.time.Instant
import java.util.UUID

/*
 * Entity <-> :core mapping. Ports of the iOS `Workout` / `WorkoutSet` extensions in WorkoutHistory.swift that
 * only shape rows; the rules themselves (records, stats, summary, schedule) stay in :core.
 */

// ---- Workout tree ----

/** iOS `orderedEntries`. */
val WorkoutWithEntries.orderedEntries: List<EntryWithSets> get() = entries.sortedBy { it.entry.order }

/** Entries in order, a superset's entries together (DESIGN V4); iOS `entryGroups`. */
val WorkoutWithEntries.entryGroups: List<List<EntryWithSets>> get() = entryGroups(orderedEntries)

fun entryGroups(ordered: List<EntryWithSets>): List<List<EntryWithSets>> {
    val groups = mutableListOf<MutableList<EntryWithSets>>()
    for (item in ordered) {
        val group = item.entry.supersetGroup
        val last = groups.lastOrNull()?.lastOrNull()
        if (group != null && last != null && last.entry.supersetGroup == group) {
            groups.last().add(item)
        } else {
            groups.add(mutableListOf(item))
        }
    }
    return groups
}

/** "🏆 N" in the history list (DESIGN V9). */
val WorkoutWithEntries.recordCount: Int get() = entries.sumOf { it.entry.recordCount }

/** The exercises and sets as a template: what the record editor changes and "Repeat" starts from (D16). */
val WorkoutWithEntries.definition: TemplateDefinition
    get() = TemplateDefinition(
        items = entryGroups.map { group ->
            val exercises = group.map { item ->
                TemplateExercise(
                    exerciseID = item.entry.exerciseID,
                    sets = item.orderedSets.map { it.planned },
                    restSeconds = item.entry.restSeconds,
                )
            }
            val first = group.first().entry
            if (exercises.size > 1) {
                TemplateItem.Superset(
                    TemplateSuperset(
                        exercises = exercises,
                        restWithinSeconds = first.restWithinSeconds ?: 0,
                        restAfterSeconds = first.restAfterSeconds ?: first.restSeconds,
                    ),
                )
            } else {
                TemplateItem.Exercise(exercises[0])
            }
        },
    )

/** Cached totals of a workout (iOS `updateTotals`). */
data class WorkoutTotals(val volumeKg: Double, val sets: Int, val exercises: Int)

fun workoutTotals(entryCount: Int, sets: List<WorkoutSetEntity>): WorkoutTotals =
    WorkoutTotals(volumeKg = sets.fold(0.0) { sum, set -> sum + set.planned.volumeKg }, sets = sets.size, exercises = entryCount)

val WorkoutWithEntries.totals: WorkoutTotals
    get() = workoutTotals(entries.size, orderedEntries.flatMap { it.orderedSets })

fun WorkoutEntity.withTotals(totals: WorkoutTotals): WorkoutEntity =
    copy(totalVolumeKg = totals.volumeKg, totalSets = totals.sets, totalExercises = totals.exercises)

/** Rows of one workout's contents, ready for [WorkoutDao.insertWorkout] / [WorkoutDao.replaceContents]. */
data class WorkoutRows(val entries: List<WorkoutEntryEntity>, val sets: List<WorkoutSetEntity>) {
    val totals: WorkoutTotals get() = workoutTotals(entries.size, sets)
}

/**
 * iOS `Workout.setContents`: entries and sets for [definition]. Each superset's members share a
 * `supersetGroup` (the item's index) and its rests. [previousNotes] are the old entries' comments in order
 * (the editor knows nothing of them): each goes back to the same exercise, in order. Every set gets
 * [completedAt] (iOS: `endedAt ?? startedAt`) and repeats [startedAt].
 */
fun workoutRows(
    workoutId: UUID,
    definition: TemplateDefinition,
    startedAt: Instant,
    completedAt: Instant,
    previousNotes: List<Pair<UUID, String>> = emptyList(),
): WorkoutRows {
    val notes = previousNotes.groupBy({ it.first }, { it.second }).mapValues { ArrayDeque(it.value) }
    val entries = mutableListOf<WorkoutEntryEntity>()
    val sets = mutableListOf<WorkoutSetEntity>()
    var order = 0
    definition.items.forEachIndexed { group, item ->
        val superset = (item as? TemplateItem.Superset)?.superset
        val exercises = when (item) {
            is TemplateItem.Exercise -> listOf(item.exercise)
            is TemplateItem.Superset -> item.superset.exercises
        }
        for (exercise in exercises) {
            val entry = WorkoutEntryEntity(
                workoutId = workoutId,
                exerciseID = exercise.exerciseID,
                order = order,
                supersetGroup = if (superset == null) null else group,
                restSeconds = exercise.restSeconds,
                restWithinSeconds = superset?.restWithinSeconds,
                restAfterSeconds = superset?.restAfterSeconds,
                note = notes[exercise.exerciseID]?.removeFirstOrNull() ?: "",
            )
            entries += entry
            exercise.sets.forEachIndexed { index, set ->
                sets += WorkoutSetEntity.from(
                    set = set,
                    entryId = entry.id,
                    order = index,
                    exerciseID = exercise.exerciseID,
                    workoutStartedAt = startedAt,
                    completedAt = completedAt,
                )
            }
            order += 1
        }
    }
    return WorkoutRows(entries, sets)
}

/** The old entries' comments for [workoutRows], in entry order. */
val WorkoutWithEntries.entryNotes: List<Pair<UUID, String>>
    get() = orderedEntries.map { it.entry.exerciseID to it.entry.note }

// ---- History summary ----

/** An exercise's primary group and target muscles, for sets by group and by muscle (SPEC D9). */
data class ExerciseMuscles(val group: MuscleGroup, val muscles: List<Muscle>)

val ExerciseEntity.groupAndMuscles: ExerciseMuscles get() = ExerciseMuscles(primaryGroup, muscles)

/**
 * iOS `Workout.facts(muscles:)`. Without [muscles] the sets aren't counted; with them, [entrySetCounts] are this
 * workout's rows of [WorkoutDao.entrySetCountsBetween].
 */
fun WorkoutEntity.facts(
    muscles: Map<UUID, ExerciseMuscles>?,
    entrySetCounts: List<EntrySetCountRow> = emptyList(),
): WorkoutFacts {
    val byGroup = mutableMapOf<MuscleGroup, Int>()
    val byMuscle = mutableMapOf<Muscle, Int>()
    if (muscles != null) {
        for (row in entrySetCounts) {
            if (row.workoutId != id) continue
            val exercise = muscles[row.exerciseID] ?: continue
            byGroup[exercise.group] = (byGroup[exercise.group] ?: 0) + row.setCount
            for (muscle in exercise.muscles) byMuscle[muscle] = (byMuscle[muscle] ?: 0) + row.setCount
        }
    }
    return WorkoutFacts(
        startedAt = startedAt,
        durationSeconds = durationSeconds,
        volumeKg = totalVolumeKg,
        setsByGroup = byGroup,
        setsByMuscle = byMuscle,
    )
}

// ---- Exercise history ----

/** iOS `WorkoutSet.planned` for the catalog-line projection. */
val SetValuesRow.planned: PlannedSet
    get() = WorkoutSetEntity(
        entryId = UUID(0, 0),
        reps = reps,
        seconds = seconds,
        weightKg = weightKg,
        bySide = bySide,
        rightReps = rightReps,
        rightSeconds = rightSeconds,
        rightWeightKg = rightWeightKg,
        exerciseID = exerciseID,
        workoutStartedAt = workoutStartedAt,
    ).planned

/** One finished workout of an exercise: its entries of it in order and their sets (iOS `exerciseWorkouts`). */
data class ExerciseWorkout(
    val workoutId: UUID,
    val name: String,
    val startedAt: Instant,
    val entries: List<WorkoutEntryEntity>,
    val sets: List<PlannedSet>,
)

/**
 * Groups [WorkoutDao.finishedEntriesOf] and [WorkoutDao.finishedSetsOfExercise] (both of one exercise) into
 * its workouts, oldest first.
 */
fun exerciseWorkouts(entries: List<FinishedEntryRow>, sets: List<WorkoutSetEntity>): List<ExerciseWorkout> {
    val setsByEntry = sets.groupBy { it.entryId }
    return entries.groupBy { it.entry.workoutId }.values
        .map { rows ->
            val ordered = rows.map { it.entry }.sortedBy { it.order }
            ExerciseWorkout(
                workoutId = rows.first().entry.workoutId,
                name = rows.first().workoutName,
                startedAt = rows.first().workoutStartedAt,
                entries = ordered,
                sets = ordered.flatMap { entry -> setsByEntry[entry.id].orEmpty().sortedBy { it.order }.map { it.planned } },
            )
        }
        .sortedBy { it.startedAt }
}
