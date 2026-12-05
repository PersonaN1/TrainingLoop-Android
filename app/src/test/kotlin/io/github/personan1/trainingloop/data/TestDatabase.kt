package io.github.personan1.trainingloop.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.MuscleGroup
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.core.TemplateExercise
import io.github.personan1.trainingloop.core.TemplateItem
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.UUID

/** Robolectric SDK for data tests: `@Config(sdk = [TEST_SDK])`. */
const val TEST_SDK = 37

/** An in-memory database with the app's schema (iOS `TestStore`). Close it in `@AfterTest`. */
fun inMemoryDatabase(): TrainingLoopDatabase = Room
    .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TrainingLoopDatabase::class.java)
    .allowMainThreadQueries()
    .build()

/** Day N of October 2026 at 18:00 UTC (iOS `TestStore.date`). */
fun day(n: Int, hour: Int = 18): Instant = ZonedDateTime.of(2026, 10, n, hour, 0, 0, 0, ZoneOffset.UTC).toInstant()

/** A weighted reps exercise (iOS `TestStore.exercise`), not inserted. */
fun customExercise(name: String = "Squat"): ExerciseEntity =
    ExerciseEntity.custom(name, Measure.Reps, weighted = true, primaryGroup = MuscleGroup.Legs, equipment = Equipment.Barbell)

/** One exercise with [sets] equal sets (iOS `TestStore.contents`). */
fun contents(exerciseID: UUID, weightKg: Double, reps: Int = 5, sets: Int = 1, restSeconds: Int = 90): TemplateDefinition =
    TemplateDefinition(
        items = listOf(
            TemplateItem.Exercise(
                TemplateExercise(
                    exerciseID = exerciseID,
                    sets = List(sets) { PlannedSet(reps = reps, weightKg = weightKg) },
                    restSeconds = restSeconds,
                ),
            ),
        ),
    )

/**
 * Inserts a finished workout with [definition]'s rows and totals, straight through the DAO (no records or
 * "last done": that is the repositories' job). Returns the stored workout.
 */
suspend fun TrainingLoopDatabase.insertFinishedWorkout(
    startedAt: Instant,
    definition: TemplateDefinition,
    name: String = "Workout",
    durationSeconds: Long = 3600,
    templateID: UUID? = null,
    sessionID: UUID? = null,
    isActive: Boolean = false,
    id: UUID = UUID.randomUUID(),
): WorkoutEntity {
    val endedAt = startedAt.plusSeconds(durationSeconds)
    val rows = workoutRows(id, definition, startedAt, completedAt = endedAt)
    val workout = WorkoutEntity(
        id = id,
        name = name,
        startedAt = startedAt,
        endedAt = if (isActive) null else endedAt,
        lastActivityAt = endedAt,
        isActive = isActive,
        templateID = templateID,
        sessionID = sessionID,
    ).withTotals(rows.totals)
    workoutDao().insertWorkout(workout, rows)
    return workout
}
