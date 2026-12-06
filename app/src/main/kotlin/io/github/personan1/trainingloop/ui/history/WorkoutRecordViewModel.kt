package io.github.personan1.trainingloop.ui.history

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.data.AppSettingsValues
import io.github.personan1.trainingloop.data.ExerciseRepository
import io.github.personan1.trainingloop.data.SessionEntity
import io.github.personan1.trainingloop.data.SessionRepository
import io.github.personan1.trainingloop.data.WorkoutRepository
import io.github.personan1.trainingloop.data.WorkoutWithEntries
import io.github.personan1.trainingloop.data.device
import io.github.personan1.trainingloop.ui.common.ExerciseLookup
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The record screen's workout: loading, shown, or gone (deleted here or elsewhere). */
sealed interface RecordLoad {
    data object Loading : RecordLoad

    data object Missing : RecordLoad

    data class Loaded(val record: WorkoutWithEntries) : RecordLoad
}

/** "Session · from Coach · moved from Fri, 4 Dec" (iOS `SessionLinkSection`, SPEC D26). */
@Immutable
data class SessionLink(
    val session: SessionEntity,
    /** The template's current name, or the session's own. */
    val title: String,
    /** The session is on another day than the workout. */
    val moved: Boolean,
)

/** The session line under the totals: linked, can be linked, or nothing to offer. */
@Immutable
data class SessionLinkState(val linked: SessionLink? = null, val canLink: Boolean = false)

/** A session "Count for a Session" offers. */
@Immutable
data class SessionCandidate(val session: SessionEntity, val title: String)

/**
 * A finished workout (iOS `WorkoutRecordView`, SPEC D16, D26, DESIGN V9): totals, note, exercises with their sets
 * and comments, "Repeat Workout" (off while a workout runs), Share, Delete, and counting it for a calendar session.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutRecordViewModel(
    val workoutId: UUID,
    private val workouts: WorkoutRepository,
    private val sessions: SessionRepository,
    exercises: ExerciseRepository,
    settings: Flow<AppSettingsValues>,
    /** A workout is running: "Repeat" is off then (the controller refuses a second one). */
    workoutRunning: Flow<Boolean>,
    private val calendar: () -> CoreCalendar = { CoreCalendar.device() },
) : ViewModel() {
    /** Set once Delete is confirmed: the screen leaves and must not read the record again. */
    var deleted: Boolean = false
        private set

    val record: StateFlow<RecordLoad> = workouts.observeWithEntries(workoutId)
        .map { record -> if (record == null || record.workout.isActive) RecordLoad.Missing else RecordLoad.Loaded(record) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, RecordLoad.Loading)

    val lookup: StateFlow<ExerciseLookup> =
        exercises.observeAll().map(::ExerciseLookup).stateIn(viewModelScope, SharingStarted.Eagerly, ExerciseLookup.Empty)

    val unit: StateFlow<WeightUnit> =
        settings.map { it.weightUnit }.stateIn(viewModelScope, SharingStarted.Eagerly, WeightUnit.Kg)

    val canRepeat: StateFlow<Boolean> =
        workoutRunning.map { !it }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val linkRevision = MutableStateFlow(0)

    val sessionLink: StateFlow<SessionLinkState> = combine(record, linkRevision) { load, _ -> load }
        .mapLatest { load ->
            val workout = (load as? RecordLoad.Loaded)?.record?.workout ?: return@mapLatest SessionLinkState()
            val linked = workout.sessionID?.let { sessions.get(it) }
            if (linked != null) {
                val day = CalendarDay(workout.startedAt, calendar())
                SessionLinkState(linked = SessionLink(linked, sessions.title(linked), moved = linked.day != day))
            } else {
                SessionLinkState(canLink = sessions.linkCandidates(workout).isNotEmpty())
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SessionLinkState())

    private val _candidates = MutableStateFlow<List<SessionCandidate>?>(null)

    /** "Count for a Session" is open with these; null while it is closed. */
    val candidates: StateFlow<List<SessionCandidate>?> = _candidates.asStateFlow()

    fun openCandidates() {
        val workout = (record.value as? RecordLoad.Loaded)?.record?.workout ?: return
        viewModelScope.launch {
            _candidates.value = sessions.linkCandidates(workout).map { SessionCandidate(it, sessions.title(it)) }
        }
    }

    fun closeCandidates() {
        _candidates.value = null
    }

    /** Counts the workout for [sessionId]; null is "Don't Count". */
    fun link(sessionId: UUID?) {
        _candidates.value = null
        viewModelScope.launch {
            sessions.link(workoutId, sessionId)
            linkRevision.update { it + 1 }
        }
    }

    /** Delete confirmed: the screen leaves first, then the workout goes (iOS removes it from the path first). */
    fun delete() {
        if (deleted) return
        deleted = true
        // The write finishes even when the view model is cleared as the screen leaves.
        viewModelScope.launch { withContext(NonCancellable) { workouts.deleteWorkouts(listOf(workoutId)) } }
    }

    companion object {
        /** Not needed while no workout runtime is around (tests). */
        val NoWorkout: Flow<Boolean> = flowOf(false)
    }
}
