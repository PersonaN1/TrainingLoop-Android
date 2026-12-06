package io.github.personan1.trainingloop.workout

import io.github.personan1.trainingloop.core.ActiveWorkout
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.MuscleGroup
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.core.TemplateExercise
import io.github.personan1.trainingloop.core.TemplateItem
import io.github.personan1.trainingloop.core.TemplateSuperset
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.data.AppSettingsValues
import io.github.personan1.trainingloop.data.ExerciseEntity
import io.github.personan1.trainingloop.data.ExerciseRepository
import io.github.personan1.trainingloop.data.HistoryRepository
import io.github.personan1.trainingloop.data.RecordRecount
import io.github.personan1.trainingloop.data.SessionRepository
import io.github.personan1.trainingloop.data.TemplateEntity
import io.github.personan1.trainingloop.data.TemplateRepository
import io.github.personan1.trainingloop.data.TrainingLoopDatabase
import io.github.personan1.trainingloop.data.WorkoutRepository
import io.github.personan1.trainingloop.data.day
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope

/** 5 October 2026, 10:00 UTC: the test clock's zero. */
val BASE: Instant = day(5, hour = 10)

class MemoryStore : WorkoutSnapshotStore {
    var workout: ActiveWorkout? = null
    var writes = 0

    override fun read() = workout

    override fun write(workout: ActiveWorkout) {
        this.workout = workout
        writes++
    }

    override fun clear() {
        workout = null
    }
}

class RecordingEffects(private val clock: WorkoutClock) : WorkoutEffects {
    /** Milliseconds since [BASE] and the signal. */
    val signals = mutableListOf<Pair<Long, WorkoutSignal>>()
    val states = mutableListOf<WorkoutUiState>()
    var ended = 0

    override fun onStateChanged(state: WorkoutUiState) {
        states += state
    }

    override fun onSignal(signal: WorkoutSignal) {
        signals += (clock.now().toEpochMilli() - BASE.toEpochMilli()) to signal
    }

    override fun onWorkoutEnded() {
        ended++
    }

    fun countdowns(): List<Pair<Long, Int>> =
        signals.mapNotNull { (time, signal) -> (signal as? WorkoutSignal.Countdown)?.let { time to it.secondsLeft } }

    fun clear() = signals.clear()
}

/** English texts without resources, numbers in the US format, non-breaking spaces as in the resources. */
object FakeTexts : WorkoutTexts {
    override fun freeWorkoutName() = "Free Workout"

    override fun unknownExercise() = "Exercise"

    override fun supersetNext(exerciseName: String) = "Superset · next $exerciseName"

    override fun splitPlan(left: String, right: String) = "L\u00A0$left · R\u00A0$right"

    override fun seconds(seconds: Int) = "$seconds\u00A0s"

    override fun weight(kilograms: Double, unit: WeightUnit): String =
        formatWeightNumber(unit.fromKilograms(kilograms), Locale.US) + if (unit == WeightUnit.Kg) "\u00A0kg" else "\u00A0lb"
}

/**
 * The repositories over [db] and a controller whose clock is the test scheduler's virtual time plus [offsetMillis]
 * (a later process). [kill] cancels its coroutines, as the process dying does.
 */
class Fixture(
    private val testScope: TestScope,
    val db: TrainingLoopDatabase,
    val store: MemoryStore = MemoryStore(),
    val settings: MutableStateFlow<AppSettingsValues> = MutableStateFlow(AppSettingsValues()),
    var offsetMillis: Long = 0,
) {
    val clock = WorkoutClock { BASE.plusMillis(testScope.testScheduler.currentTime + offsetMillis) }
    val effects = RecordingEffects(clock)
    var launches = 0
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val recount = RecordRecount(db, ioScope)
    val workouts = WorkoutRepository(db, recount, now = clock::now)
    val history = HistoryRepository(db)
    val exercises = ExerciseRepository(db, recount)
    val templates = TemplateRepository(db)
    val sessions = SessionRepository(db, calendar = { CoreCalendar(ZoneOffset.UTC) }, now = clock::now)
    private val job = Job(testScope.backgroundScope.coroutineContext[Job])
    val controller = WorkoutController(
        clock = clock,
        scope = CoroutineScope(testScope.backgroundScope.coroutineContext + job),
        store = store,
        settings = settings,
        texts = FakeTexts,
        workoutRepository = workouts,
        historyRepository = history,
        exerciseRepository = exercises,
        templateRepository = templates,
        sessionRepository = sessions,
        launcher = { launches++ },
    ).also { it.attach(effects) }

    val state: WorkoutUiState get() = controller.state.value
    val workout: ActiveWorkout get() = checkNotNull(state.workout)

    /** Seconds since [BASE] on this clock. */
    fun at(seconds: Long): Instant = BASE.plusSeconds(seconds)

    fun kill() {
        job.cancel()
    }

    suspend fun exercise(
        name: String,
        measure: Measure = Measure.Reps,
        weighted: Boolean = true,
        bySide: Boolean = false,
    ): ExerciseEntity {
        val exercise = ExerciseEntity.custom(name, measure, weighted, MuscleGroup.Legs, Equipment.Barbell).copy(bySide = bySide)
        db.exerciseDao().insert(exercise)
        return exercise
    }

    suspend fun template(definition: TemplateDefinition, name: String = "Legs"): TemplateEntity {
        val template = TemplateEntity.create(name, definition, sortIndex = 0)
        db.templateDao().insert(template)
        return template
    }

    /** The sets of exercise [exercise] of item [item]. */
    fun sets(item: Int = 0, exercise: Int = 0): List<ActiveWorkout.SetRow> = workout.items[item].exercises[exercise].sets
}

fun single(exerciseID: UUID, vararg sets: PlannedSet, restSeconds: Int = 90): TemplateItem =
    TemplateItem.Exercise(TemplateExercise(exerciseID = exerciseID, sets = sets.toList(), restSeconds = restSeconds))

fun definition(vararg items: TemplateItem) = TemplateDefinition(items = items.toList())

fun superset(a: UUID, b: UUID, rounds: Int = 2, within: Int = 30, after: Int = 120): TemplateItem =
    TemplateItem.Superset(
        TemplateSuperset(
            exercises = listOf(
                TemplateExercise(exerciseID = a, sets = List(rounds) { PlannedSet(reps = 10, weightKg = 20.0) }, restSeconds = 60),
                TemplateExercise(exerciseID = b, sets = List(rounds) { PlannedSet(reps = 8) }, restSeconds = 60),
            ),
            restWithinSeconds = within,
            restAfterSeconds = after,
        ),
    )
