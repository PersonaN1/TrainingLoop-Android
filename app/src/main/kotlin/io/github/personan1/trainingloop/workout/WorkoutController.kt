package io.github.personan1.trainingloop.workout

import android.content.Context
import android.util.Log
import io.github.personan1.trainingloop.core.ActiveWorkout
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.SetRanges
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.core.WorkoutRecords
import io.github.personan1.trainingloop.core.cappedNote
import io.github.personan1.trainingloop.core.records
import io.github.personan1.trainingloop.data.AppContainer
import io.github.personan1.trainingloop.data.AppSettingsValues
import io.github.personan1.trainingloop.data.ExerciseEntity
import io.github.personan1.trainingloop.data.ExerciseRepository
import io.github.personan1.trainingloop.data.HistoryRepository
import io.github.personan1.trainingloop.data.SessionEntity
import io.github.personan1.trainingloop.data.SessionRepository
import io.github.personan1.trainingloop.data.TemplateEntity
import io.github.personan1.trainingloop.data.TemplateRepository
import io.github.personan1.trainingloop.data.WorkoutRepository
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * The workout in progress (TECH T5, T6; port of iOS `WorkoutController`): one at a time, stored after every action
 * so it survives the process being killed (SPEC D19), turned into a History record on "Save".
 *
 * The end of a rest and of a set timer (D27) is signalled through [WorkoutEffects.onSignal]; the notification
 * follows [WorkoutUiState.activity]. Timers are end times, not counters: the controller sleeps until the next
 * "3-2-1" cue or the end instead of ticking.
 *
 * **Threading.** Every call must come from one thread, the main thread in the app; [scope] runs on it too.
 *
 * **Lifecycle.** One instance per process ([create]). The stored workout is read in the constructor and shown
 * at once; [restore] then fits it to its exercises as they are now and resumes its timers. It must be called
 * once at process start (the app and the service both may; it runs only once).
 *
 * **Using it from the UI.**
 * - Observe [state]. Start with [start] (a template or a calendar session), [startTemplate], [repeatWorkout]
 *   or [startFree]; while a workout runs they only open it ([WorkoutUiState.isPresented]).
 * - Edits: [toggle] (the tick), [addSet], [removeSet], [removeExercise], [setSplit], [moveExercises],
 *   [updateEntered], [setNote], [addExercises], [replaceExercise], [refit], or any [change].
 * - Rest: [startRest], [adjustRest], [toggleRestPause], [skipRest]. Set timer: [startSetTimer], [stopSetTimer],
 *   [finishSetTimer], [cancelSetTimer].
 * - Ending: [finish] → summary → [save] or [discard]; D19: [checkForgotten] on every return to the app, then
 *   [keepGoing], [finishForgotten] or [discard].
 * - Records: call [loadHistory] when the workout or summary screen shows.
 */
class WorkoutController(
    private val clock: WorkoutClock,
    private val scope: CoroutineScope,
    private val store: WorkoutSnapshotStore,
    private val settings: StateFlow<AppSettingsValues>,
    private val texts: WorkoutTexts,
    private val workoutRepository: WorkoutRepository,
    private val historyRepository: HistoryRepository,
    private val exerciseRepository: ExerciseRepository,
    private val templateRepository: TemplateRepository,
    private val sessionRepository: SessionRepository,
    private val launcher: WorkoutServiceLauncher = WorkoutServiceLauncher {},
) {
    private val mutableState = MutableStateFlow(WorkoutUiState())

    /** What the UI and the notification show; see [WorkoutUiState]. */
    val state: StateFlow<WorkoutUiState> = mutableState.asStateFlow()

    private var workout: ActiveWorkout? = store.read()
    private var isPresented = false
    private var finishingAt: Instant? = null
    private var asksIfForgotten = false

    /** Earlier workouts of the exercises in this one, for the records (D10); loaded as exercises come in. */
    private var history: Map<UUID, List<List<PlannedSet>>> = emptyMap()
    private val loadingHistory = mutableSetOf<UUID>()

    /** The workout's exercises as stored (iOS fetched them from the context on every use). */
    private var exercises: Map<UUID, ExerciseEntity> = emptyMap()

    private var restored = false
    private var restJob: Job? = null
    private var setTimerJob: Job? = null
    private var effects: WorkoutEffects? = null

    private val activityContent = WorkoutActivityContent(texts)
    private var recordsCache: Triple<List<ActiveWorkout.Item>, Map<UUID, List<List<PlannedSet>>>, WorkoutRecords>? = null
    private var notified: Notified? = null

    private data class Notified(val activity: WorkoutActivity?, val signalsUntil: Instant?)

    init {
        publish()
        // The lock screen follows a changed weight unit at once (iOS `refreshActivity` on the setting's change).
        scope.launch {
            settings.distinctUntilChangedBy { it.weightUnit }.drop(1).collect { publish() }
        }
    }

    // ---- Effects ----

    /** The service is running: it gets the current state at once, then every change and signal. */
    fun attach(effects: WorkoutEffects) {
        this.effects = effects
        notified = null
        notifyEffects(mutableState.value)
    }

    /** The service is gone; the workout runs on and is stored as before. */
    fun detach(effects: WorkoutEffects) {
        if (this.effects === effects) this.effects = null
    }

    // ---- Restoring ----

    /**
     * Brings back the stored workout after the process was killed (D19): its exercises as they are now (one
     * changed meanwhile, or by an update, records its open sets the new way), the service, and its timers.
     * A rest that ended while the app was gone is cleared without a late signal. Returns whether a workout runs.
     */
    suspend fun restore(): Boolean {
        if (restored) return workout != null
        restored = true
        val stored = workout ?: return false
        loadExercises(stored.exerciseIDs)
        // An action during the load wins: only the fit is applied to what is there now.
        workout = workout?.let(::fitted) ?: return false
        publish()
        launcher.start()
        scheduleRestEnd()
        scheduleSetTimerEnd()
        return true
    }

    // ---- Starting ----

    /** Starts a template. Outside the calendar it still counts for today's open session with the same template (D26). */
    suspend fun start(template: TemplateEntity): Boolean {
        if (presentIfRunning()) return false
        val session = sessionRepository.openSession(template.id)
        return start(template.definition, template.name, template.id, session?.id)
    }

    /** [start] by template ID; false when it is gone. */
    suspend fun startTemplate(templateId: UUID): Boolean {
        if (presentIfRunning()) return false
        val template = templateRepository.get(templateId) ?: return false
        return start(template)
    }

    /**
     * Starts a calendar session: its template, or a free workout under its name when it has none (or its
     * template is gone). Moving it to another day is confirmed by the caller (D26).
     */
    suspend fun start(session: SessionEntity): Boolean {
        if (presentIfRunning()) return false
        val template = session.templateID?.let { templateRepository.get(it) }
        if (template != null) return start(template.definition, template.name, template.id, session.id)
        return begin(ActiveWorkout(name = session.name, sessionID = session.id, startedAt = clock.now()))
    }

    /** "Repeat" from History (D16): the record's exercises and sets as the plan, its template while that exists. */
    suspend fun repeatWorkout(workoutId: UUID): Boolean {
        if (presentIfRunning()) return false
        val plan = workoutRepository.repeatPlan(workoutId) ?: return false
        return start(plan.definition, plan.name, plan.templateID, sessionID = null)
    }

    /** A free workout: empty, named "Free Workout". */
    fun startFree(): Boolean = begin(ActiveWorkout(name = texts.freeWorkoutName(), startedAt = clock.now()))

    private suspend fun start(definition: TemplateDefinition, name: String, templateID: UUID?, sessionID: UUID?): Boolean {
        if (presentIfRunning()) return false
        val previous = historyRepository.lastSets(definition.exerciseIDs)
        // As they are now: one may have been edited since an earlier workout read it (iOS reads them on every use).
        loadExercises(definition.exerciseIDs)
        val started = ActiveWorkout(definition, name, templateID, clock.now(), previous).copy(sessionID = sessionID)
        return begin(fitted(started))
    }

    private fun presentIfRunning(): Boolean {
        if (workout == null) return false
        isPresented = true
        publish()
        return true
    }

    /** False when a workout already runs: that one is opened instead. */
    private fun begin(started: ActiveWorkout): Boolean {
        if (presentIfRunning()) return false
        restored = true
        workout = started
        persist()
        isPresented = true
        publish()
        launcher.start()
        return true
    }

    // ---- Changing ----

    /** Every change by the user goes through here: it counts as activity (D19) and is stored at once. */
    fun change(edit: (ActiveWorkout) -> ActiveWorkout) = apply(isActivity = true, edit)

    /** The comment under an exercise (D7): stored on every keystroke; the notification doesn't show it. */
    fun setNote(note: String, exerciseId: UUID) {
        val current = workout ?: return
        workout = current.updateExercise(exerciseId) { it.copy(note = note.cappedNote) }.copy(lastActivityAt = clock.now())
        persist()
        publish()
    }

    /** "+ Set" (D4). */
    fun addSet(exerciseId: UUID) = change { it.addSet(exerciseId) }

    /** Deletes a set; the last set of an exercise takes the exercise with it. */
    fun removeSet(setId: UUID) = change { it.removeSet(setId) }

    fun removeExercise(exerciseId: UUID) = change { it.removeExercise(exerciseId) }

    /** "Split into L and R" / "Join L and R" (D23). */
    fun setSplit(setId: UUID, isSplit: Boolean) = change { it.setSplit(setId, isSplit) }

    /** "Change Order" (D6); offsets in the flat list of exercises. */
    fun moveExercises(source: Collection<Int>, destination: Int) = change { it.moveExercises(source, destination) }

    /** Typed values of a set (D7): [edit] gets and returns `entered`. */
    fun updateEntered(setId: UUID, edit: (PlannedSet) -> PlannedSet) =
        change { workout -> workout.updateSet(setId) { it.copy(entered = edit(it.entered)) } }

    /** Whether the running workout has the exercise: it then keeps its measure and can't be merged (D8, D24). */
    fun uses(exerciseId: UUID): Boolean =
        workout?.items?.any { item -> item.exercises.any { it.exerciseID == exerciseId } } ?: false

    /** The tick (D7): records the shown values and starts the rest when there is a set to rest for (D5). */
    fun toggle(setId: UUID) {
        val current = workout ?: return
        val position = current.position(setId) ?: return
        if (current[position].isDone) {
            change { workout -> workout.updateSet(setId) { it.copy(doneAt = null) } }
            return
        }
        val rest = current.restSeconds(position)
        val now = clock.now()
        change { workout -> workout.updateSet(setId) { it.copy(entered = it.value, doneAt = now) } }
        if (settings.value.autoStartRest && rest > 0 && workout?.nextPosition != null) startRest(rest)
    }

    /** Exercises from the picker, at the end, with last time's sets (D6, D7). */
    suspend fun addExercises(exerciseIds: List<UUID>) {
        if (workout == null) return
        val previous = historyRepository.lastSets(exerciseIds)
        loadExercises(exerciseIds)
        val restSeconds = settings.value.defaultRestSeconds
        change { current ->
            val added = exerciseIds.map { id ->
                ActiveWorkout.Item.Exercise(ActiveWorkout.newExercise(id, restSeconds, previous[id].orEmpty()))
            }
            fitted(current.copy(items = current.items + added))
        }
    }

    /** "Replace" (D6): another exercise with fresh sets; done sets stay with the old one. */
    suspend fun replaceExercise(id: UUID, exerciseId: UUID) {
        if (workout == null) return
        val previous = historyRepository.lastSets(listOf(exerciseId))[exerciseId].orEmpty()
        loadExercises(listOf(exerciseId))
        change { fitted(it.replaceExercise(id, exerciseId, previous)) }
    }

    /**
     * After an exercise was edited (its name, or how it records sets, D23): the workout reads it again and its
     * open sets follow.
     */
    suspend fun refit() {
        val current = workout ?: return
        loadExercises(current.exerciseIDs)
        change { fitted(it) }
    }

    /** A rest running out is not the user's doing, so it doesn't keep a forgotten workout going (D19). */
    private fun apply(isActivity: Boolean, edit: (ActiveWorkout) -> ActiveWorkout) {
        var changed = edit(workout ?: return)
        // The timed set was deleted, replaced or ticked by hand: its timer goes with it (D27).
        val timer = changed.setTimer
        if (timer != null && changed.position(timer.setID)?.let { changed[it].isDone } != false) {
            changed = changed.copy(setTimer = null)
            setTimerJob?.cancel()
            setTimerJob = null
        }
        if (isActivity) changed = changed.copy(lastActivityAt = clock.now())
        workout = changed
        persist()
        publish()
    }

    /** Sets with only what their exercises record (D2); an exercise not in the database is left as it is. */
    private fun fitted(workout: ActiveWorkout): ActiveWorkout = workout.fitSets { exercises[it]?.kind }

    /** Reads [ids] as they are now, even when read before (iOS fetches the exercise on every use). */
    private suspend fun loadExercises(ids: Collection<UUID>) {
        val wanted = ids.toSet()
        if (wanted.isEmpty()) return
        val loaded = wanted.mapNotNull { exerciseRepository.get(it) }
        exercises = exercises + loaded.associateBy { it.id }
    }

    // ---- Records (D10) ----

    /** Loads the History of the workout's exercises not loaded yet; with a long History it takes a while (T12). */
    suspend fun loadHistory() {
        val current = workout ?: return
        val missing = current.exerciseIDs.toSet().filter { it !in history && it !in loadingHistory }
        if (missing.isEmpty()) return
        loadingHistory += missing
        val loaded = try {
            historyRepository.recordHistory(missing)
        } finally {
            loadingHistory -= missing.toSet()
        }
        // A workout that ended meanwhile is saved by now, so its history doesn't hold that workout.
        if (workout?.id != current.id) return
        history = history + loaded
        publish()
    }

    // ---- Rest (TECH T6) ----

    fun startRest(seconds: Int) {
        val now = clock.now()
        change { it.copy(rest = ActiveWorkout.Rest(endsAt = now.plusSeconds(seconds.toLong()), totalSeconds = seconds)) }
        scheduleRestEnd()
    }

    /** "+10 / −10": moves the end; below zero the rest is over. */
    fun adjustRest(seconds: Int) {
        var rest = workout?.rest ?: return
        val now = clock.now()
        // A rest that ran out while the app was frozen is over, not ten seconds longer.
        if (!rest.isPaused && rest.endsAt <= now) return skipRest()
        val left = rest.left(now) + seconds
        if (left <= 0) return skipRest()
        rest = if (rest.isPaused) rest.copy(pausedLeft = left) else rest.copy(endsAt = now.plusFractionalSeconds(left))
        rest = rest.copy(totalSeconds = max(1, rest.totalSeconds + seconds))
        val adjusted = rest
        change { it.copy(rest = adjusted) }
        scheduleRestEnd()
    }

    /** The pause stops the countdown only; the workout time runs on (D19). */
    fun toggleRestPause() {
        val rest = workout?.rest ?: return
        val now = clock.now()
        val pausedLeft = rest.pausedLeft
        val toggled = if (pausedLeft != null) {
            rest.copy(endsAt = now.plusFractionalSeconds(pausedLeft), pausedLeft = null)
        } else {
            rest.copy(pausedLeft = rest.left(now))
        }
        change { it.copy(rest = toggled) }
        scheduleRestEnd()
    }

    fun skipRest() {
        restJob?.cancel()
        restJob = null
        signal(WorkoutSignal.Stopped)
        change { it.copy(rest = null) }
    }

    /** Plays the 3-2-1 and, at the end, clears the rest and signals it. */
    private fun scheduleRestEnd() {
        restJob?.cancel()
        restJob = null
        val rest = workout?.rest ?: return
        if (rest.isPaused) {
            signal(WorkoutSignal.Stopped)
            return
        }
        val endsAt = rest.endsAt
        // A rest that ended while the app was closed is cleared without a late signal.
        if (secondsUntil(endsAt) <= -LATE_SECONDS) {
            apply(isActivity = false) { it.copy(rest = null) }
            return
        }
        restJob = scope.launch {
            countdown(endsAt, TimerKind.Rest)
            sleepUntil(endsAt)
            val onTime = -secondsUntil(endsAt) < LATE_SECONDS
            restJob = null
            apply(isActivity = false) { it.copy(rest = null) }
            signal(if (onTime) WorkoutSignal.RestEnded else WorkoutSignal.Stopped)
        }
    }

    // ---- Set timer (SPEC D27) ----

    /** The set's measure; reps when the set or its exercise is unknown. */
    fun measure(setId: UUID): Measure {
        val current = workout ?: return Measure.Reps
        val position = current.position(setId) ?: return Measure.Reps
        return exercises[current.exercise(position).exerciseID]?.measure ?: Measure.Reps
    }

    /**
     * ▶ on a set: counts down its time (template, last time, or what was typed). A rest still running is over;
     * another set's timer is dropped. A set on time without a time counts up from zero.
     */
    fun startSetTimer(setId: UUID) {
        val current = workout ?: return
        val position = current.position(setId) ?: return
        if (current[position].isDone) return
        val measure = measure(setId)
        if (!measure.hasSetTimer) return
        val target = current[position].value.seconds ?: if (measure == Measure.RepsAndTime) DEFAULT_SET_SECONDS else 0
        if (current.rest != null) skipRest()
        val now = clock.now()
        change { workout ->
            workout.updateSet(setId) { set ->
                if (set.entered.seconds == null && set.value.seconds == null && target > 0) {
                    set.copy(entered = set.entered.copy(seconds = target))
                } else {
                    set
                }
            }.copy(setTimer = ActiveWorkout.SetTimer(setID = setId, startedAt = now, targetSeconds = target))
        }
        scheduleSetTimerEnd()
    }

    /**
     * "Stop": a set on time records the time done and ticks (the rest starts); reps in a set time keep the
     * set's time and ask for the reps (D27).
     */
    fun stopSetTimer() {
        val timer = workout?.setTimer ?: return
        setTimerJob?.cancel()
        setTimerJob = null
        signal(WorkoutSignal.Stopped)
        val now = clock.now()
        if (measure(timer.setID) == Measure.Time) {
            val seconds = max(1, timer.elapsedSeconds(now))
            change { workout ->
                workout.copy(setTimer = null).updateSet(timer.setID) { set ->
                    var entered = set.entered.copy(seconds = seconds)
                    // A split set: the timer ran for one side's time, the right side may differ later.
                    val right = entered.right
                    if (right != null && right.seconds == null) entered = entered.copy(right = right.copy(seconds = seconds))
                    set.copy(entered = entered)
                }
            }
            toggle(timer.setID)
        } else if (timer.stoppedAt == null) {
            change { it.copy(setTimer = it.setTimer?.copy(stoppedAt = now)) }
        }
    }

    /** The reps of a set in a set time, typed on the panel: the set is ticked with its set time. */
    fun finishSetTimer(reps: Int) {
        val timer = workout?.setTimer ?: return
        val clamped = min(max(reps, SetRanges.reps.first), SetRanges.reps.last)
        change { workout ->
            workout.copy(setTimer = null).updateSet(timer.setID) { set ->
                var entered = set.entered.copy(reps = clamped, seconds = timer.targetSeconds)
                val right = entered.right
                if (right != null) {
                    entered = entered.copy(right = right.copy(reps = right.reps ?: clamped, seconds = timer.targetSeconds))
                }
                set.copy(entered = entered)
            }
        }
        toggle(timer.setID)
    }

    /** The panel's ✕: the set stays open, nothing is recorded. */
    fun cancelSetTimer() {
        if (workout?.setTimer == null) return
        setTimerJob?.cancel()
        setTimerJob = null
        signal(WorkoutSignal.Stopped)
        change { it.copy(setTimer = null) }
    }

    /** The 3-2-1 and the signal at zero. Reps in a set time stop there; a set on time counts on until "Stop". */
    private fun scheduleSetTimerEnd() {
        setTimerJob?.cancel()
        setTimerJob = null
        val timer = workout?.setTimer ?: return
        if (timer.stoppedAt != null) return
        val endsAt = timer.endsAt
        val stops = measure(timer.setID) == Measure.RepsAndTime
        // Zero passed while the app was closed: no late signal.
        if (secondsUntil(endsAt) <= -LATE_SECONDS) {
            if (stops) apply(isActivity = false) { it.copy(setTimer = it.setTimer?.copy(stoppedAt = endsAt)) }
            return
        }
        setTimerJob = scope.launch {
            countdown(endsAt, TimerKind.SetTimer)
            sleepUntil(endsAt)
            if (workout?.setTimer?.setID != timer.setID) return@launch
            val onTime = -secondsUntil(endsAt) < LATE_SECONDS
            setTimerJob = null
            if (stops) apply(isActivity = false) { it.copy(setTimer = it.setTimer?.copy(stoppedAt = endsAt)) }
            signal(if (onTime) WorkoutSignal.SetTimeUp else WorkoutSignal.Stopped)
        }
    }

    /** "3-2-1" before [endsAt]; a cue already passed (a short rest, a resume near the end) is skipped. */
    private suspend fun countdown(endsAt: Instant, kind: TimerKind) {
        for (secondsLeft in 3 downTo 1) {
            val cueAt = endsAt.minusSeconds(secondsLeft.toLong())
            if (secondsUntil(cueAt) <= -CUE_GRACE_SECONDS) continue
            sleepUntil(cueAt)
            // A process woken late: a tick for a moment long gone would only puzzle.
            if (-secondsUntil(cueAt) >= 1) continue
            signal(WorkoutSignal.Countdown(secondsLeft, kind))
        }
    }

    /** A delay may end a moment early; a cue must never come before its time. */
    private suspend fun sleepUntil(time: Instant) {
        while (true) {
            val left = Duration.between(clock.now(), time)
            if (left <= Duration.ZERO) return
            delay(max(1, left.toMillis()))
        }
    }

    // ---- The notification's buttons (TECH T8) ----

    fun perform(command: WorkoutCommand) {
        when (command) {
            WorkoutCommand.CompleteSet -> {
                // Not from the summary: the workout is over and a tick would start a rest.
                val current = workout ?: return
                if (finishingAt != null) return
                val position = current.nextPosition ?: return
                val measure = exercises[current.exercise(position).exerciseID]?.measure ?: Measure.Reps
                if (!current[position].canTick(measure)) return
                toggle(current[position].id)
            }
            WorkoutCommand.AddRest -> adjustRest(10)
            WorkoutCommand.SkipRest -> if (workout?.rest != null) skipRest()
            WorkoutCommand.StartSetTimer -> {
                val current = workout ?: return
                if (finishingAt != null) return
                val position = current.nextPosition ?: return
                startSetTimer(current[position].id)
            }
            WorkoutCommand.StopSetTimer -> stopSetTimer()
        }
    }

    // ---- Presenting ----

    /** Opens or collapses the workout screen. */
    fun setPresented(presented: Boolean) {
        if (presented && workout == null) return
        isPresented = presented
        publish()
    }

    // ---- Finishing ----

    /** Asks "Is the workout still going?" when nothing was done for two hours (D19). Call on every return to the app. */
    fun checkForgotten() {
        val current = workout ?: return
        if (Duration.between(current.lastActivityAt, clock.now()) <= FORGOTTEN_AFTER) return
        asksIfForgotten = true
        publish()
    }

    /** The question was dismissed without an answer. */
    fun dismissForgotten() {
        asksIfForgotten = false
        publish()
    }

    /** "Continue": the workout counts as going from now, so the question doesn't come back at once. */
    fun keepGoing() {
        asksIfForgotten = false
        isPresented = workout != null
        change { it }
        publish()
    }

    /** "Finish" for a forgotten workout: its length runs to the last tick (D19). */
    fun finishForgotten() {
        val current = workout ?: return
        asksIfForgotten = false
        finishingAt = current.lastMarkAt
        isPresented = true
        publish()
    }

    /** "Finish": the summary, timed to now. */
    fun finish() {
        if (workout == null) return
        finishingAt = clock.now()
        publish()
    }

    /** The summary was closed without saving: back to the workout. */
    fun dismissSummary() {
        finishingAt = null
        publish()
    }

    /**
     * Writes the ticked sets as a History record (D7, D16) through [WorkoutRepository.saveActive], which also
     * removes the oldest record when History is full, updates or creates the template and recounts records.
     * [endedAt] is now, or the last tick for a forgotten workout (D19). Returns false when nothing was ticked:
     * the workout stays open. If the store fails, the exception comes through and the workout stays to try again.
     */
    suspend fun save(
        name: String,
        note: String,
        endedAt: Instant,
        updateTemplate: Boolean = false,
        saveAsTemplate: Boolean = false,
    ): Boolean {
        val active = workout ?: return false
        if (active.doneSetCount <= 0) return false
        workoutRepository.saveActive(active, name, note, endedAt, updateTemplate, saveAsTemplate) ?: return false
        // Saved meanwhile by another call: nothing more to end.
        if (workout?.id != active.id) return true
        end(finished = true)
        return true
    }

    /** "Don't save": the workout is gone. */
    fun discard() {
        if (workout == null) {
            asksIfForgotten = false
            publish()
            return
        }
        end(finished = false)
    }

    private fun end(finished: Boolean) {
        restJob?.cancel()
        restJob = null
        setTimerJob?.cancel()
        setTimerJob = null
        signal(WorkoutSignal.Stopped)
        workout = null
        history = emptyMap()
        loadingHistory.clear()
        // The next workout reads its exercises as they are then, not as this one found them.
        exercises = emptyMap()
        finishingAt = null
        isPresented = false
        asksIfForgotten = false
        store.clear()
        publish()
        if (finished) signal(WorkoutSignal.Finished)
        effects?.onWorkoutEnded()
    }

    // ---- State ----

    /** After a change in Settings: the notification shows the current state. */
    fun refreshActivity() = publish()

    private fun persist() {
        val current = workout ?: return
        try {
            store.write(current)
        } catch (error: RuntimeException) {
            Log.e(TAG, "Storing the workout in progress failed", error)
        }
    }

    private fun publish() {
        val current = workout
        val state = WorkoutUiState(
            workout = current,
            isPresented = isPresented && current != null,
            finishingAt = finishingAt,
            asksIfForgotten = asksIfForgotten && current != null,
            records = records(current),
            exercises = if (current == null) emptyMap() else exercises,
            activity = current?.let { activityContent.activity(it, exercises, settings.value.weightUnit) },
            signalsUntil = current?.let(::signalsUntil),
        )
        mutableState.value = state
        notifyEffects(state)
    }

    private fun notifyEffects(state: WorkoutUiState) {
        val effects = effects ?: return
        if (state.workout == null) return
        val now = Notified(state.activity, state.signalsUntil)
        if (now == notified) return
        notified = now
        effects.onStateChanged(state)
    }

    private fun signalsUntil(workout: ActiveWorkout): Instant? {
        val restEnd = workout.rest?.takeIf { !it.isPaused }?.endsAt
        val timerEnd = workout.setTimer?.takeIf { it.stoppedAt == null }?.endsAt
        return listOfNotNull(restEnd, timerEnd).maxOrNull()
    }

    /** Recounted only when the sets or the history changed. */
    private fun records(workout: ActiveWorkout?): WorkoutRecords {
        workout ?: return WorkoutRecords()
        recordsCache?.let { (items, cachedHistory, records) ->
            if (items == workout.items && cachedHistory === history) return records
        }
        return workout.records(history).also { recordsCache = Triple(workout.items, history, it) }
    }

    private fun signal(signal: WorkoutSignal) {
        effects?.onSignal(signal)
    }

    private fun secondsUntil(time: Instant): Double = Duration.between(clock.now(), time).toFractionalSeconds()

    companion object {
        /** A workout untouched for this long asks whether it is still going (D19). */
        val FORGOTTEN_AFTER: Duration = Duration.ofHours(2)

        /** A timer end this late (seconds) is cleared without a signal. */
        const val LATE_SECONDS = 2.0

        /** A "3-2-1" cue this late (seconds) is skipped. */
        private const val CUE_GRACE_SECONDS = 0.5

        /** The set time of reps in a set time when neither the template nor last time has one (D27). */
        const val DEFAULT_SET_SECONDS = 60

        private const val TAG = "WorkoutController"

        /**
         * The process-wide controller over [container], on the main thread. [launcher] starts the foreground
         * service. Call [restore] once after creating it.
         */
        fun create(
            context: Context,
            container: AppContainer,
            launcher: WorkoutServiceLauncher,
            settings: StateFlow<AppSettingsValues> = container.workoutSettings,
        ): WorkoutController {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            return WorkoutController(
                clock = SystemWorkoutClock,
                scope = scope,
                store = PreferencesWorkoutSnapshotStore(context),
                settings = settings,
                texts = ResourceWorkoutTexts(context),
                workoutRepository = container.workouts,
                historyRepository = container.history,
                exerciseRepository = container.exercises,
                templateRepository = container.templates,
                sessionRepository = container.sessions,
                launcher = launcher,
            )
        }
    }
}

/** Every exercise ID of the workout, in order, with repeats. */
private val ActiveWorkout.exerciseIDs: List<UUID> get() = items.flatMap { item -> item.exercises.map { it.exerciseID } }

private fun Duration.toFractionalSeconds(): Double = seconds + nano / 1_000_000_000.0

private fun Instant.plusFractionalSeconds(seconds: Double): Instant = plusNanos((seconds * 1_000_000_000).toLong())
