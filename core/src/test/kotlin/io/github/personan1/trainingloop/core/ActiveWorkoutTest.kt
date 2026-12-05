package io.github.personan1.trainingloop.core

import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class ActiveWorkoutTest {
    private val squat = uuid()
    private val pullUp = uuid()
    private val deadlift = uuid()
    private val start = date(1_800_000_000)

    /** Squat 4×8 ↔ pull-ups 3×6 in a superset (30 s / 90 s), then deadlift 2×10 with 120 s rest. */
    private val template: TemplateDefinition
        get() = TemplateDefinition(
            items = listOf(
                TemplateItem.Superset(
                    TemplateSuperset(
                        exercises = listOf(
                            TemplateExercise(exerciseID = squat, sets = List(4) { PlannedSet(reps = 8, weightKg = 60.0) }, restSeconds = 0),
                            TemplateExercise(exerciseID = pullUp, sets = List(3) { PlannedSet(reps = 6) }, restSeconds = 0),
                        ),
                        restWithinSeconds = 30,
                        restAfterSeconds = 90,
                    ),
                ),
                TemplateItem.Exercise(
                    TemplateExercise(exerciseID = deadlift, sets = listOf(PlannedSet(reps = 10), PlannedSet(reps = 10)), restSeconds = 120),
                ),
            ),
        )

    private fun newWorkout(previous: Map<UUID, List<PlannedSet>> = emptyMap()): ActiveWorkout =
        ActiveWorkout(template = template, name = "Legs", templateID = uuid(), startedAt = start, previous = previous)

    private fun ActiveWorkout.Position.triple() = listOf(item, exercise, set)

    @Test
    fun supersetGoesInRoundsAndLastRoundSkipsFinishedExercises() {
        val order = newWorkout().order.map { it.triple() }
        assertEquals(
            listOf(
                listOf(0, 0, 0), listOf(0, 1, 0), listOf(0, 0, 1), listOf(0, 1, 1), listOf(0, 0, 2), listOf(0, 1, 2), listOf(0, 0, 3),
                listOf(1, 0, 0), listOf(1, 0, 1),
            ),
            order,
        )
    }

    @Test
    fun restInsideAndAfterTheRound() {
        val workout = newWorkout()
        assertEquals(30, workout.restSeconds(after = ActiveWorkout.Position(item = 0, exercise = 0, set = 0)))
        assertEquals(90, workout.restSeconds(after = ActiveWorkout.Position(item = 0, exercise = 1, set = 0)))
        // The fourth round has only the squat: it ends the round.
        assertEquals(90, workout.restSeconds(after = ActiveWorkout.Position(item = 0, exercise = 0, set = 3)))
        assertEquals(120, workout.restSeconds(after = ActiveWorkout.Position(item = 1, exercise = 0, set = 0)))
    }

    @Test
    fun valuesComeFromTemplateThenLastTimeThenTyped() {
        var workout = newWorkout(previous = mapOf(pullUp to listOf(PlannedSet(reps = 7, weightKg = 10.0))))
        val first = workout.items[0].exercises[1].sets[0]
        assertEquals(PlannedSet(reps = 7, weightKg = 10.0), first.previous)
        // Template reps win; the weight the template leaves empty comes from last time.
        assertEquals(PlannedSet(reps = 6, weightKg = 10.0), first.value)
        assertNull(workout.items[0].exercises[1].sets[1].previous)
        workout = workout.updateSet(first.id) { it.copy(entered = it.entered.copy(reps = 5)) }
        assertEquals(PlannedSet(reps = 5, weightKg = 10.0), workout[workout.position(first.id)!!].value)
    }

    @Test
    fun nextSetFollowsTheTicks() {
        var workout = newWorkout()
        val first = workout[workout.nextPosition!!]
        workout = workout.updateSet(first.id) { it.copy(doneAt = start) }
        assertEquals(ActiveWorkout.Position(item = 0, exercise = 1, set = 0), workout.nextPosition)
        assertEquals(1, workout.doneSetCount)
        assertEquals(9, workout.setCount)
    }

    @Test
    fun onlyTickedSetsAreKept() {
        var workout = newWorkout()
        val squatSet = workout.items[0].exercises[0].sets[0].id
        val deadliftSet = workout.items[1].exercises[0].sets[1].id
        workout = workout.updateSet(squatSet) { it.copy(doneAt = start.plusSeconds(60)) }
        workout = workout.updateSet(deadliftSet) { it.copy(doneAt = start.plusSeconds(600)) }
        val done = workout.doneItems
        // The superset lost its pull-ups, so the squat stands alone.
        assertEquals(2, done.size)
        assertFalse(done[0].isSuperset)
        assertEquals(listOf(1, 1), done.flatMap { it.exercises }.map { it.sets.size })
        assertEquals(start.plusSeconds(600), workout.lastMarkAt)
    }

    @Test
    fun addRemoveAndCompositionChange() {
        var workout = newWorkout()
        assertFalse(workout.compositionDiffers(template))
        val deadliftID = workout.items[1].exercises[0].id
        workout = workout.addSet(deadliftID)
        assertEquals(3, workout.items[1].exercises[0].sets.size)
        assertTrue(workout.compositionDiffers(template))
        // Changed values alone don't count.
        var edited = newWorkout()
        edited = edited.updateSet(edited.items[1].exercises[0].sets[0].id) { it.copy(entered = it.entered.copy(reps = 12)) }
        assertFalse(edited.compositionDiffers(template))

        val pullUpID = workout.items[0].exercises[1].id
        workout = workout.removeExercise(pullUpID)
        val squatAlone = (workout.items[0] as? ActiveWorkout.Item.Exercise)?.exercise
            ?: fail("A superset of one should become a plain exercise")
        assertEquals(90, squatAlone.restSeconds)
    }

    @Test
    fun asTemplateKeepsPlannedValuesAndAddedSets() {
        var workout = newWorkout()
        workout = workout.copy(
            items = workout.items + ActiveWorkout.Item.Exercise(ActiveWorkout.newExercise(uuid(), restSeconds = 60, previous = emptyList())),
        )
        val added = workout.items[2].exercises[0]
        workout = workout.updateSet(added.sets[0].id) { it.copy(entered = PlannedSet(reps = 12, weightKg = 20.0)) }
        workout = workout.updateSet(workout.items[1].exercises[0].sets[0].id) { it.copy(entered = it.entered.copy(reps = 15)) }
        val definition = workout.asTemplate
        assertEquals(3, definition.items.size)
        assertEquals(PlannedSet(reps = 10), definition.exercises[2].sets[0])
        assertEquals(PlannedSet(reps = 12, weightKg = 20.0), definition.exercises[3].sets[0])
        assertEquals(1, definition.exercises[3].sets.size)
    }

    @Test
    fun movingKeepsOrLeavesTheSuperset() {
        var workout = newWorkout()
        // Deadlift dropped between squat and pull-ups joins the superset.
        workout = workout.moveExercises(source = setOf(2), destination = 1)
        assertEquals(1, workout.items.size)
        assertEquals(listOf(squat, deadlift, pullUp), workout.items[0].exercises.map { it.exerciseID })
        // Squat moved to the end stays in it.
        workout = workout.moveExercises(source = setOf(0), destination = 3)
        assertEquals(listOf(deadlift, pullUp, squat), workout.items[0].exercises.map { it.exerciseID })

        // Moved away from its superset, an exercise leaves it; a superset of one becomes plain.
        var other = newWorkout()
        other = other.moveExercises(source = setOf(2), destination = 0)
        assertEquals(listOf(false, true), other.items.map { it.isSuperset })
        other = other.moveExercises(source = setOf(1), destination = 0)
        assertEquals(listOf(false, false, false), other.items.map { it.isSuperset })
        assertEquals(listOf(squat, deadlift, pullUp), other.items.flatMap { it.exercises }.map { it.exerciseID })
        assertEquals(90, other.items[2].exercises[0].restSeconds)
    }

    @Test
    fun replaceKeepsDoneSetsWithTheOldExercise() {
        var workout = newWorkout()
        val deadliftRow = workout.items[1].exercises[0]
        workout = workout.updateSet(deadliftRow.sets[0].id) { it.copy(doneAt = start) }
        val rackPull = uuid()
        workout = workout.replaceExercise(deadliftRow.id, rackPull, previous = listOf(PlannedSet(reps = 5, weightKg = 140.0)))
        assertEquals(1, workout.doneSetCount)
        assertEquals(3, workout.items.size)
        assertEquals(deadlift, workout.items[1].exercises[0].exerciseID)
        assertEquals(1, workout.items[1].exercises[0].sets.size)
        val fresh = workout.items[2].exercises[0]
        assertEquals(rackPull, fresh.exerciseID)
        assertEquals(listOf(PlannedSet(reps = 10)), fresh.sets.map { it.planned })
        assertEquals(PlannedSet(reps = 5, weightKg = 140.0), fresh.sets[0].previous)
        assertEquals(120, fresh.restSeconds)

        // In a superset the new exercise stays in it, right after the old one.
        val squatRow = workout.items[0].exercises[0]
        workout = workout.updateSet(squatRow.sets[0].id) { it.copy(doneAt = start) }
        workout = workout.replaceExercise(squatRow.id, rackPull, previous = emptyList())
        assertEquals(listOf(squat, rackPull, pullUp), workout.items[0].exercises.map { it.exerciseID })
        assertEquals(3, workout.items[0].exercises[1].sets.size)
    }

    @Test
    fun replaceWithoutDoneSetsSwapsInPlace() {
        var workout = newWorkout()
        val deadliftRow = workout.items[1].exercises[0]
        val rackPull = uuid()
        workout = workout.replaceExercise(deadliftRow.id, rackPull, previous = emptyList())
        assertEquals(2, workout.items.size)
        assertEquals(deadliftRow.id, workout.items[1].exercises[0].id)
        assertEquals(rackPull, workout.items[1].exercises[0].exerciseID)
        assertEquals(2, workout.items[1].exercises[0].sets.size)
    }

    @Test
    fun fittingDropsWhatTheExerciseDoesNotRecord() {
        var workout = newWorkout(previous = mapOf(squat to listOf(PlannedSet(reps = 8, weightKg = 70.0))))
        val plank = uuid()
        workout = workout.replaceExercise(
            workout.items[1].exercises[0].id, plank, previous = listOf(PlannedSet(seconds = 60, weightKg = 10.0)),
        )
        workout = workout.fitSets { id ->
            when (id) {
                plank -> ActiveWorkout.Kind(measure = Measure.Time, weighted = false, bySide = false)
                squat -> ActiveWorkout.Kind(measure = Measure.Reps, weighted = false, bySide = false)
                else -> null
            }
        }
        val plankSet = workout.items[1].exercises[0].sets[0]
        assertEquals(PlannedSet(seconds = 60), plankSet.value)
        assertFalse(plankSet.canTick(Measure.Reps))
        assertTrue(plankSet.canTick(Measure.Time))
        assertEquals(PlannedSet(reps = 8), workout.items[0].exercises[0].sets[0].value)
        // Pull-ups are unknown here and keep their values.
        assertEquals(PlannedSet(reps = 6), workout.items[0].exercises[1].sets[0].value)
    }

    @Test
    fun addedSetCopiesTheShownValues() {
        var workout = newWorkout(previous = mapOf(deadlift to listOf(PlannedSet(reps = 10, weightKg = 120.0))))
        val deadliftID = workout.items[1].exercises[0].id
        workout = workout.updateSet(workout.items[1].exercises[0].sets[1].id) { it.copy(entered = it.entered.copy(reps = 9)) }
        workout = workout.addSet(deadliftID)
        val added = workout.items[1].exercises[0].sets[2]
        assertNull(added.previous)
        assertEquals(PlannedSet(reps = 9), added.value)
        workout = workout.addSet(workout.items[0].exercises[0].id)
        assertEquals(PlannedSet(reps = 8, weightKg = 60.0), workout.items[0].exercises[0].sets[4].value)
    }

    @Test
    fun survivesJSON() {
        var workout = newWorkout()
        workout = workout.copy(rest = ActiveWorkout.Rest(endsAt = start.plusSeconds(90), totalSeconds = 90))
        workout = workout.updateExercise(workout.items[0].exercises[0].id) { it.copy(note = "Felt the knee") }
        val data = CoreJson.encodeToString(ActiveWorkout.serializer(), workout)
        assertEquals(workout, CoreJson.decodeFromString(ActiveWorkout.serializer(), data))
    }

    /** A workout saved before exercise comments came (1.2) still opens, with none. */
    @Test
    fun exerciseWithoutNoteDecodes() {
        val json = """{"id":"${uuid()}","exerciseID":"${uuid()}","restSeconds":90,"sets":[]}"""
        val exercise = CoreJson.decodeFromString(ActiveWorkout.Exercise.serializer(), json)
        assertEquals("", exercise.note)
        assertEquals(90, exercise.restSeconds)
    }
}

/** Kotlin-only: the stored shape matches Swift's synthesized `Codable` (not counted as a ported test). */
class ActiveWorkoutFormatTest {
    @Test
    fun itemsUseSwiftEnumShape() {
        val exercise = ActiveWorkout.Exercise(exerciseID = uuid(), restSeconds = 60, sets = emptyList())
        val workout = ActiveWorkout(name = "W", startedAt = date(978_307_200L + 10), items = listOf(ActiveWorkout.Item.Exercise(exercise)))
        val json = CoreJson.parseToJsonElement(CoreJson.encodeToString(ActiveWorkout.serializer(), workout)).jsonObject
        val item = json.getValue("items").jsonArray[0].jsonObject
        assertEquals(setOf("exercise"), item.keys)
        assertEquals(setOf("_0"), item.getValue("exercise").jsonObject.keys)
        assertEquals(10.0, json.getValue("startedAt").jsonPrimitive.double)
        assertEquals(10.0, json.getValue("lastActivityAt").jsonPrimitive.double)
        assertFalse("rest" in json || "setTimer" in json || "templateID" in json)
    }
}
