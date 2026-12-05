package io.github.personan1.trainingloop.data

import android.content.Intent
import android.util.Log
import androidx.room.withTransaction
import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.Limits
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.MuscleGroup
import io.github.personan1.trainingloop.core.PersonalBests
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.Schedule
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.core.TemplateExercise
import io.github.personan1.trainingloop.core.TemplateItem
import io.github.personan1.trainingloop.core.estimatedSeconds
import java.time.Instant
import java.util.UUID
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Debug builds only: sample data for working on History and the Calendar and for store screenshots. Port of
 * iOS SampleHistory.swift and SampleSchedule.swift; the iOS launch arguments become boolean intent extras:
 *
 * ```
 * adb shell am start -n io.github.personan1.trainingloop/.MainActivity --ez sampleHistory true --ez sampleSchedule true
 * ```
 *
 * - `sampleHistory`: ten weeks of workouts from the templates (iOS `-SampleHistory YES`).
 * - `fullHistory`: History filled to [Limits.maxWorkouts] (3000 workouts, about 60k sets) for the speed check (TECH T12).
 * - `timedHistory`: half a year of reps in a set time (SPEC D27).
 * - `sampleSchedule`: sessions around today in every state (after `sampleHistory`).
 * - `hideTips` / `showAllTips`: placeholders for the iOS `-hideTips` / `-showAllTips`; the app has no tips yet.
 *
 * Each history seed does nothing once History has workouts, the schedule seed once there are sessions, so a
 * relaunch with the same extras changes nothing. Only one history seed runs: full, else timed, else sample.
 * The release build has a no-op [apply] with the same signature (app/src/release).
 */
object DebugSeeds {
    const val SAMPLE_HISTORY = "sampleHistory"
    const val FULL_HISTORY = "fullHistory"
    const val TIMED_HISTORY = "timedHistory"
    const val SAMPLE_SCHEDULE = "sampleSchedule"
    const val HIDE_TIPS = "hideTips"
    const val SHOW_ALL_TIPS = "showAllTips"

    private const val TAG = "DebugSeeds"

    /** The seeds asked for by the launch intent. */
    data class Requests(
        val sampleHistory: Boolean = false,
        val fullHistory: Boolean = false,
        val timedHistory: Boolean = false,
        val sampleSchedule: Boolean = false,
        val hideTips: Boolean = false,
        val showAllTips: Boolean = false,
    ) {
        val any: Boolean
            get() = sampleHistory || fullHistory || timedHistory || sampleSchedule || hideTips || showAllTips

        companion object {
            fun from(intent: Intent?): Requests {
                fun flag(name: String) = intent?.getBooleanExtra(name, false) == true
                return Requests(
                    sampleHistory = flag(SAMPLE_HISTORY),
                    fullHistory = flag(FULL_HISTORY),
                    timedHistory = flag(TIMED_HISTORY),
                    sampleSchedule = flag(SAMPLE_SCHEDULE),
                    hideTips = flag(HIDE_TIPS),
                    showAllTips = flag(SHOW_ALL_TIPS),
                )
            }
        }
    }

    /**
     * Runs the seeds [intent] asks for on the application scope, off the main thread, once the launch seeding
     * ([AppContainer.initialization]) is done: the sample history is built from the example templates.
     * Returns the job, or null when nothing was asked for.
     */
    fun apply(container: AppContainer, intent: Intent?): Job? {
        val requests = Requests.from(intent)
        if (!requests.any) return null
        return container.scope.launch(Dispatchers.IO) {
            try {
                container.initialization.await()
                run(container.database, requests, refreshRecords = container.recordRecount::refresh)
            } catch (e: Exception) {
                Log.e(TAG, "Seeding sample data failed", e)
            }
        }
    }

    /**
     * The seeds of [requests], in the iOS order: one history seed, then the schedule. [refreshRecords] recounts
     * the record badges of the given exercises (iOS `refreshRecords(of:)` / `RecordRecount`).
     */
    suspend fun run(
        database: TrainingLoopDatabase,
        requests: Requests,
        calendar: CoreCalendar = CoreCalendar.current(),
        now: Instant = Instant.now(),
        refreshRecords: suspend (Collection<UUID>) -> Unit = { recountRecords(database, it) },
    ) {
        val workouts = database.workoutDao()
        when {
            requests.fullHistory && workouts.finishedCount() == 0 -> {
                val weighted = database.exerciseDao().getAll()
                    .filter { it.weighted && it.measure == Measure.Reps }
                    .sortedBy { it.name }
                insertFullHistory(database, weighted.take(20).map { it.id }, calendar, now)
                refreshRecords(weighted.map { it.id })
            }
            requests.timedHistory && workouts.finishedCount() == 0 ->
                refreshRecords(insertTimedHistory(database, calendar, now))
            requests.sampleHistory && workouts.finishedCount() == 0 ->
                insertSampleHistory(database, calendar, now)?.let { refreshRecords(it) }
        }
        if (requests.sampleSchedule) insertSampleSchedule(database, calendar, now)
        if (requests.hideTips || requests.showAllTips) {
            Log.i(TAG, "hideTips / showAllTips: no tips in this build yet")
        }
    }

    // ---- Sample history (iOS SampleHistory) ----

    /**
     * Ten weeks of workouts from the templates, three a week at 18:00-18:25, the weights growing. Does nothing
     * without templates. Returns the IDs of all exercises for the record recount, or null when nothing was added.
     */
    suspend fun insertSampleHistory(
        database: TrainingLoopDatabase,
        calendar: CoreCalendar = CoreCalendar.current(),
        now: Instant = Instant.now(),
    ): List<UUID>? {
        val templates = database.templateDao().getAll().sortedBy { it.sortIndex }
        if (templates.isEmpty()) return null
        val exercises = database.exerciseDao().getAll()
        val byId = exercises.associateBy { it.id }
        val today = calendar.localDate(now)
        val lastPerformed = mutableMapOf<UUID, Instant>()
        var number = 0
        database.withTransaction {
            for (daysAgo in 70 downTo 0) {
                if (daysAgo % 7 != 1 && daysAgo % 7 != 3 && daysAgo % 7 != 5) continue
                val start = today.minusDays(daysAgo.toLong()).atTime(18, 5 * (number % 6))
                    .atZone(calendar.zone).toInstant()
                val template = templates[number % templates.size]
                insertSampleWorkout(
                    database, template, start,
                    progress = (70 - daysAgo) / 70.0,
                    lightDay = number % 7 == 4,
                    exercises = byId,
                )
                val last = maxOf(lastPerformed[template.id] ?: template.lastPerformedAt ?: Instant.MIN, start)
                lastPerformed[template.id] = last
                number += 1
            }
            for ((id, at) in lastPerformed) database.templateDao().setLastPerformedAt(id, at)
        }
        return exercises.map { it.id }
    }

    private suspend fun insertSampleWorkout(
        database: TrainingLoopDatabase,
        template: TemplateEntity,
        startedAt: Instant,
        progress: Double,
        lightDay: Boolean,
        exercises: Map<UUID, ExerciseEntity>,
    ) {
        val definition = template.definition
        fun performed(exercise: TemplateExercise): TemplateExercise {
            val weight = exercises[exercise.exerciseID]?.builtinKey
                ?.let { weightKg(it, progress) }
                ?.let { if (lightDay) it - 5 else it }
            return exercise.copy(
                sets = exercise.sets.map { set ->
                    PlannedSet(
                        reps = set.reps?.let { if (weight == null) grown(it, progress) else it },
                        seconds = set.seconds?.let { grown(it, progress) },
                        weightKg = weight,
                    )
                },
            )
        }
        val done = TemplateDefinition(
            items = definition.items.map { item ->
                when (item) {
                    is TemplateItem.Exercise -> TemplateItem.Exercise(performed(item.exercise))
                    is TemplateItem.Superset ->
                        TemplateItem.Superset(item.superset.copy(exercises = item.superset.exercises.map(::performed)))
                }
            },
        )
        val id = UUID.randomUUID()
        val endedAt = startedAt.plusSeconds(definition.estimatedSeconds.toLong())
        val rows = workoutRows(id, done, startedAt, completedAt = endedAt)
        val workout = WorkoutEntity(
            id = id,
            name = template.name,
            startedAt = startedAt,
            endedAt = endedAt,
            lastActivityAt = startedAt,
            isActive = false,
            templateID = template.id,
        ).withTotals(rows.totals)
        database.workoutDao().insertWorkout(workout, rows)
    }

    /** Barbell work grows by its own range over the ten weeks, in 2.5 kg steps; bodyweight work has no weight. */
    private val weightRanges: Map<String, Pair<Double, Double>> = mapOf(
        "barbell_back_squat" to (60.0 to 85.0),
        "barbell_bench_press" to (45.0 to 62.5),
        "barbell_row" to (40.0 to 55.0),
        "overhead_press" to (27.5 to 37.5),
        "romanian_deadlift" to (50.0 to 72.5),
    )

    private fun weightKg(key: String, progress: Double): Double? {
        val (from, to) = weightRanges[key] ?: return null
        return floor((from + (to - from) * progress) / 2.5) * 2.5
    }

    /** Bodyweight reps of 10 and more and plank time grow by about a third over the ten weeks. */
    private fun grown(planned: Int, progress: Double): Int =
        if (planned >= 10) Math.round(planned * (1 + progress / 3)).toInt() else planned

    // ---- Full history (iOS SampleHistory.insertFull) ----

    /**
     * [count] workouts (about 60k sets for 3000), one a day back from yesterday: five of the exercises in turn,
     * four sets each, weights rising and falling. Record counts are left to the caller.
     */
    suspend fun insertFullHistory(
        database: TrainingLoopDatabase,
        exerciseIds: List<UUID>,
        calendar: CoreCalendar = CoreCalendar.current(),
        now: Instant = Instant.now(),
        count: Int = Limits.maxWorkouts,
    ) {
        if (exerciseIds.isEmpty()) return
        val perWorkout = minOf(5, exerciseIds.size)
        val today = calendar.startOfDay(now)
        val dao = database.workoutDao()
        for (batch in (0 until count).chunked(250)) {
            database.withTransaction {
                for (number in batch) {
                    val daysAgo = (count - number).toLong()
                    val start = today.plusSeconds(-daysAgo * 86_400 + 18 * 3600)
                    val weight = 40 + (number % 400) / 10.0
                    val entries = (0 until perWorkout).map { order ->
                        PerformedEntry(
                            exerciseID = exerciseIds[(number + order * 4) % exerciseIds.size],
                            order = order,
                            restSeconds = 90,
                            sets = (0 until 4).map { index -> PlannedSet(reps = 8 - index, weightKg = weight) },
                        )
                    }
                    insertPerformed(dao, "Workout ${number % 3 + 1}", start, start.plusSeconds(3600), entries)
                }
            }
        }
    }

    // ---- Timed history (iOS SampleHistory.insertTimed) ----

    /**
     * Half a year of reps in a set time (SPEC D27): push-ups mostly in a minute, kettlebell swings over six
     * times with the weight rising, a wall sit on time. Returns the three new exercises' IDs.
     */
    suspend fun insertTimedHistory(
        database: TrainingLoopDatabase,
        calendar: CoreCalendar = CoreCalendar.current(),
        now: Instant = Instant.now(),
    ): List<UUID> {
        val pushUps = ExerciseEntity.custom("Тест отжимания", Measure.RepsAndTime, false, MuscleGroup.Chest, Equipment.Bodyweight, now = now)
        val swings = ExerciseEntity.custom("Тест махи", Measure.RepsAndTime, true, MuscleGroup.FullBody, Equipment.Kettlebell, now = now)
        val wallSit = ExerciseEntity.custom("Тест стульчик", Measure.Time, false, MuscleGroup.Legs, Equipment.Bodyweight, now = now)
        val today = calendar.startOfDay(now)
        val pushUpTimes = listOf(60, 60, 60, 45, 30, 60, 45)
        val swingTimes = listOf(60, 45, 60, 30, 90, 60, 45, 120, 20)
        val dao = database.workoutDao()
        database.withTransaction {
            listOf(pushUps, swings, wallSit).forEach { database.exerciseDao().insert(it) }
            for (number in 0 until 90) {
                val start = today.plusSeconds(-(180L - number * 2) * 86_400 + 18 * 3600)
                val progress = number / 90.0
                val entries = mutableListOf<PerformedEntry>()
                val pushSeconds = pushUpTimes[number % pushUpTimes.size]
                val pushReps = (pushSeconds * (0.35 + 0.15 * progress)).toInt() + number % 3
                entries += PerformedEntry(
                    pushUps.id, 0, 60,
                    (0 until 3).map { PlannedSet(reps = pushReps - it * 2, seconds = pushSeconds) },
                )
                if (number % 2 == 0) {
                    val swingSeconds = swingTimes[(number / 2) % swingTimes.size]
                    val kg: Double? = if (number % 10 == 4) null else 12 + (progress * 4).toInt() * 4.0
                    val swingReps = (swingSeconds * 0.4).toInt() + if (kg == null) 6 else 0
                    entries += PerformedEntry(
                        swings.id, 1, 60,
                        (0 until 2).map { PlannedSet(reps = swingReps - it, seconds = swingSeconds, weightKg = kg) },
                    )
                }
                if (number % 3 == 0) {
                    entries += PerformedEntry(
                        wallSit.id, 2, 60,
                        listOf(PlannedSet(seconds = 45 + number), PlannedSet(seconds = 40 + number)),
                    )
                }
                insertPerformed(dao, "Conditioning", start, start.plusSeconds(1800), entries)
            }
        }
        return listOf(pushUps.id, swings.id, wallSit.id)
    }

    /** One exercise of a seeded workout, with the iOS entry order kept as given (it may skip numbers). */
    private class PerformedEntry(val exerciseID: UUID, val order: Int, val restSeconds: Int, val sets: List<PlannedSet>)

    private suspend fun insertPerformed(
        dao: WorkoutDao,
        name: String,
        startedAt: Instant,
        endedAt: Instant,
        performed: List<PerformedEntry>,
    ) {
        val workoutId = UUID.randomUUID()
        val entries = mutableListOf<WorkoutEntryEntity>()
        val sets = mutableListOf<WorkoutSetEntity>()
        for (item in performed) {
            val entry = WorkoutEntryEntity(
                workoutId = workoutId,
                exerciseID = item.exerciseID,
                order = item.order,
                restSeconds = item.restSeconds,
            )
            entries += entry
            item.sets.forEachIndexed { index, set ->
                sets += WorkoutSetEntity.from(set, entry.id, index, item.exerciseID, startedAt, completedAt = endedAt)
            }
        }
        val workout = WorkoutEntity(
            id = workoutId,
            name = name,
            startedAt = startedAt,
            endedAt = endedAt,
            lastActivityAt = startedAt,
            isActive = false,
        ).withTotals(workoutTotals(entries.size, sets))
        dao.insertWorkout(workout, entries, sets)
    }

    // ---- Sample schedule (iOS SampleSchedule) ----

    /**
     * Sessions around today in every state: three weeks back with the workouts counting for them (every fourth
     * workout on its own, a gap every week as a missed session), one moved, today's two, two weeks of
     * Mon/Wed/Fri ahead and a session without a template. Does nothing once there are sessions or without
     * templates. Returns the number of sessions added.
     */
    suspend fun insertSampleSchedule(
        database: TrainingLoopDatabase,
        calendar: CoreCalendar = CoreCalendar.current(),
        now: Instant = Instant.now(),
    ): Int {
        val sessionDao = database.sessionDao()
        val workoutDao = database.workoutDao()
        if (sessionDao.count() != 0) return 0
        val templates = database.templateDao().getAll().sortedBy { it.sortIndex }
        if (templates.isEmpty()) return 0
        val today = CalendarDay(now, calendar)
        val byDay = workoutDao.finished().sortedBy { it.startedAt }.groupBy { CalendarDay(it.startedAt, calendar) }
        val sessions = mutableListOf<SessionEntity>()
        // workout ID -> session ID, written at the end; read back for "moved" like the iOS objects.
        val links = mutableMapOf<UUID, UUID>()

        fun add(
            offset: Int,
            template: TemplateEntity?,
            name: String = "",
            minute: Int? = null,
            coach: String? = null,
            day: CalendarDay = today.adding(offset, calendar),
        ): SessionEntity {
            // Added one after another, as the iOS `Date.now` of each init: the order within a day.
            val session = SessionEntity.create(
                day = day,
                name = template?.name ?: name,
                minuteOfDay = minute,
                templateID = template?.id,
                coachName = coach,
                now = now.plusMillis(sessions.size.toLong()),
            )
            sessions += session
            return session
        }

        // The past three weeks: workouts count for their sessions; a gap is a missed session.
        for (offset in -21..-1) {
            val day = today.adding(offset, calendar)
            val template = templates[(offset + 21) % templates.size]
            val workout = byDay[day]?.firstOrNull()
            if (workout != null) {
                // Every fourth one was started on its own, so it shows as a workout without a session.
                if ((offset + 21) % 4 != 0) {
                    links[workout.id] = add(offset, template, coach = if (offset < -10) "Anna" else null).id
                }
            } else if (offset % 7 == 0) {
                add(offset, template)
            }
        }
        // Moved: planned for yesterday, done the day before.
        val earlier = byDay[today.adding(-2, calendar)]?.firstOrNull()
        if (earlier != null && earlier.sessionID == null && earlier.id !in links) {
            links[earlier.id] = add(-1, templates[0]).id
        }
        // Today: one done later, one with a time, one without a template.
        add(0, templates[0], coach = "Anna")
        add(0, if (templates.size > 1) templates[1] else templates[0], minute = 18 * 60 + 30)
        // Ahead: two weeks of Mon / Wed / Fri.
        for (day in Schedule.repeatDays(today.adding(1, calendar), setOf(2, 4, 6), 2, calendar)) {
            add(0, templates[day.key % templates.size], coach = "Anna", day = day)
        }
        add(3, null, name = "Swimming", minute = 7 * 60)
        database.withTransaction {
            sessionDao.insertAll(sessions)
            for ((workoutId, sessionId) in links) workoutDao.setSession(workoutId, sessionId)
        }
        return sessions.size
    }

    // ---- Records ----

    /**
     * iOS `refreshRecords(of:)`: each finished workout's record count on its first entry of the exercise, 0 on
     * the others. A stand-in until the app's record recount is wired; pass that as `refreshRecords` to [run].
     */
    suspend fun recountRecords(database: TrainingLoopDatabase, exerciseIds: Collection<UUID>) {
        val dao = database.workoutDao()
        val changes = mutableMapOf<UUID, Int>()
        for (id in exerciseIds.toSet()) {
            val workouts = exerciseWorkouts(dao.finishedEntriesOf(id), dao.finishedSetsOfExercise(id))
            val records = PersonalBests.records(workouts.map { it.sets })
            for ((workout, record) in workouts.zip(records)) {
                workout.entries.forEachIndexed { index, entry ->
                    val count = if (index == 0) record.lines.size else 0
                    if (entry.recordCount != count) changes[entry.id] = count
                }
            }
        }
        if (changes.isNotEmpty()) dao.applyRecordCounts(changes)
    }
}
