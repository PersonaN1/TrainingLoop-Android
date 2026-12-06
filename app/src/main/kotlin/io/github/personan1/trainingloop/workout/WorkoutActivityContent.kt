package io.github.personan1.trainingloop.workout

import io.github.personan1.trainingloop.core.ActiveWorkout
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.core.WorkoutActivityAttributes
import io.github.personan1.trainingloop.data.ExerciseEntity
import java.util.UUID

/** The lock-screen content of a workout (iOS `WorkoutController.activityState`, `planText`, `sideText`). */
internal class WorkoutActivityContent(private val texts: WorkoutTexts) {
    fun activity(workout: ActiveWorkout, exercises: Map<UUID, ExerciseEntity>, unit: WeightUnit): WorkoutActivity =
        WorkoutActivity(
            attributes = WorkoutActivityAttributes(workoutName = workout.name, startedAt = workout.startedAt),
            content = state(workout, exercises, unit),
        )

    fun state(
        workout: ActiveWorkout,
        exercises: Map<UUID, ExerciseEntity>,
        unit: WeightUnit,
    ): WorkoutActivityAttributes.ContentState {
        val rest = workout.rest?.let { rest ->
            WorkoutActivityAttributes.ContentState.Rest(
                start = rest.endsAt.minusSeconds(rest.totalSeconds.toLong()),
                end = rest.endsAt,
                pausedLeft = rest.pausedLeft,
            )
        }
        fun measure(exerciseID: UUID): Measure = exercises[exerciseID]?.measure ?: Measure.Reps
        // The timed set shows while its timer runs, even when it isn't the next one.
        val timer = workout.setTimer
        val timedPosition = timer?.let { workout.position(it.setID) }
        val work = timer?.let {
            val position = workout.position(it.setID)
            WorkoutActivityAttributes.ContentState.Work(
                start = it.startedAt,
                end = it.endsAt,
                countsOn = position != null && measure(workout.exercise(position).exerciseID) == Measure.Time,
                isStopped = it.stoppedAt != null,
            )
        }
        val position = timedPosition ?: workout.nextPosition
            ?: return WorkoutActivityAttributes.ContentState(
                rest = rest,
                exerciseName = null,
                setNumber = 0,
                setCount = 0,
                plan = "",
                supersetNext = null,
                canComplete = false,
            )
        val exercise = workout.exercise(position)
        val model = exercises[exercise.exerciseID]
        val set = workout[position]
        // In a superset the set after this one is the next exercise of the round.
        var supersetNext: String? = null
        if (workout.items[position.item].isSuperset) {
            val order = workout.order
            val later = order.drop(order.indexOf(position) + 1)
            val next = later.firstOrNull { it.item == position.item && !workout[it].isDone }
            if (next != null && next.exercise != position.exercise) {
                supersetNext = texts.supersetNext(exercises[workout.exercise(next).exerciseID]?.name.orEmpty())
            }
        }
        val modelMeasure = model?.measure ?: Measure.Reps
        return WorkoutActivityAttributes.ContentState(
            rest = rest,
            work = work,
            exerciseName = model?.name ?: texts.unknownExercise(),
            setNumber = position.set + 1,
            setCount = exercise.sets.size,
            plan = planText(set.value, weighted = model?.weighted ?: true, unit = unit),
            supersetNext = supersetNext,
            canComplete = set.canTick(modelMeasure),
            canStartTimer = model?.measure?.hasSetTimer ?: false,
        )
    }

    /**
     * "62.5 kg × 8", "× 12", "45 s"; "L 14 kg × 10 · R 12 kg × 9" for a split set (D23). The spaces inside a side
     * are non-breaking (here and in [WorkoutTexts]' strings).
     */
    fun planText(value: PlannedSet, weighted: Boolean, unit: WeightUnit): String {
        val sides = value.sides
        if (!value.isSplit) return sideText(value.left, weighted, unit)
        return texts.splitPlan(sideText(sides[0], weighted, unit), sideText(sides[1], weighted, unit))
    }

    private fun sideText(value: PlannedSet, weighted: Boolean, unit: WeightUnit): String {
        val weight = value.weightKg
        value.seconds?.let { seconds ->
            // Reps in a set time: the time is the plan, the reps come after it (D27).
            val time = texts.seconds(seconds)
            return if (weighted && weight != null) "${texts.weight(weight, unit)} · $time" else time
        }
        val reps = value.reps ?: return weight?.let { texts.weight(it, unit) } ?: ""
        // Non-breaking: the notification wraps a long "Next: …" line at " · ", never inside "82,5 kg × 8".
        return if (weighted && weight != null) "${texts.weight(weight, unit)}$NBSP×$NBSP$reps" else "×$NBSP$reps"
    }

    private companion object {
        const val NBSP = '\u00A0'
    }
}
