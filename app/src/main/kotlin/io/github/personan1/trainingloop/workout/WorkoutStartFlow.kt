package io.github.personan1.trainingloop.workout

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.content.getSystemService
import io.github.personan1.trainingloop.data.SessionRepository
import java.io.Serializable
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the user asked to start. Serializable so an unfinished start survives recreation of the activity. */
sealed interface StartRequest : Serializable {
    /** A template from the Workouts tab (D26: counts for today's open session with it). */
    data class Template(val templateId: UUID) : StartRequest

    /** A planned session from the calendar (D26). */
    data class Session(val sessionId: UUID) : StartRequest

    /** "Repeat" on a workout in history. */
    data class Repeat(val workoutId: UUID) : StartRequest

    /** "Empty workout". */
    data object Free : StartRequest {
        private fun readResolve(): Any = Free
    }
}

/**
 * Starts [request] on the controller. False when the source is gone, or when a workout already runs (the
 * controller then presents that one instead).
 */
suspend fun WorkoutController.start(request: StartRequest, sessions: SessionRepository): Boolean = when (request) {
    is StartRequest.Template -> startTemplate(request.templateId)
    is StartRequest.Session -> sessions.get(request.sessionId)?.let { start(it) } ?: false
    is StartRequest.Repeat -> repeatWorkout(request.workoutId)
    StartRequest.Free -> startFree()
}

/** What the start flow asks about the device. A fake in tests. */
interface StartEnvironment {
    /** Android 13+, permission not granted and not asked before. */
    fun needsNotificationPermission(): Boolean

    /** Called right before the system dialog is shown, so the permission is requested only once. */
    fun markNotificationPermissionRequested()

    /** The user set the app's battery use to "Restricted": Android may stop the service with the screen off. */
    fun isBackgroundRestricted(): Boolean
}

class AndroidStartEnvironment(context: Context) : StartEnvironment {
    private val context = context.applicationContext
    private val preferences = this.context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    override fun needsNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !preferences.getBoolean(KEY_ASKED, false) &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED

    override fun markNotificationPermissionRequested() = preferences.edit { putBoolean(KEY_ASKED, true) }

    override fun isBackgroundRestricted(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            context.getSystemService<ActivityManager>()?.isBackgroundRestricted == true

    internal companion object {
        /** Excluded from backup (res/xml backup rules): the answer belongs to this device. */
        const val PREFERENCES = "start_flow"
        const val KEY_ASKED = "notificationPermissionAsked"
    }
}

/** Where an unfinished start waits for the user. Survives recreation of the activity (`rememberSaveable`). */
data class StartProgress(val request: StartRequest, val stage: Stage) : Serializable {
    enum class Stage { AwaitingPermission, BackgroundWarning }
}

/** What to do next on the way to a started workout. */
internal sealed interface StartDecision {
    data object RequestPermission : StartDecision

    data object WarnBackgroundRestricted : StartDecision

    data object Start : StartDecision
}

internal fun decideStart(
    needsPermission: Boolean,
    backgroundRestricted: Boolean,
    permissionHandled: Boolean,
    warningHandled: Boolean,
): StartDecision = when {
    needsPermission && !permissionHandled -> StartDecision.RequestPermission
    backgroundRestricted && !warningHandled -> StartDecision.WarnBackgroundRestricted
    else -> StartDecision.Start
}

/**
 * The steps between a tap on Start and the workout (copied from SetLoop-Android): the notification permission
 * (asked once; the workout starts even if denied, only its notification with the current set, the rest and
 * "Done" is hidden), then a warning when the system restricts the app in the background (the rest signals may
 * not come with the screen off). UI-free: the Compose holder forwards the permission result, shows the warning
 * dialog while [progress] is at [StartProgress.Stage.BackgroundWarning] (strings `workout_start_restricted_*`)
 * and calls [confirmBackgroundWarning] or [cancel].
 *
 * A workout already running skips both steps: [launch] then only presents it (the controller refuses a second).
 */
class WorkoutStartFlow(
    private val environment: StartEnvironment,
    /** Usually `{ controller.start(it, container.sessionRepository) }`. */
    private val launch: suspend (StartRequest) -> Unit,
    private val requestNotificationPermission: () -> Unit,
    private val isWorkoutRunning: () -> Boolean = { false },
    initial: StartProgress? = null,
) {
    private val mutableProgress = MutableStateFlow(initial)

    /** Null while nothing waits for the user. */
    val progress: StateFlow<StartProgress?> = mutableProgress

    suspend fun begin(request: StartRequest) {
        if (isWorkoutRunning()) {
            mutableProgress.value = null
            launch(request)
            return
        }
        advance(request, permissionHandled = false, warningHandled = false)
    }

    /** The result of the system dialog. A denial changes nothing: the workout runs, only its notification is hidden. */
    suspend fun onNotificationPermissionResult() {
        val waiting = mutableProgress.value ?: return
        if (waiting.stage != StartProgress.Stage.AwaitingPermission) return
        advance(waiting.request, permissionHandled = true, warningHandled = false)
    }

    suspend fun confirmBackgroundWarning() {
        val waiting = mutableProgress.value ?: return
        if (waiting.stage != StartProgress.Stage.BackgroundWarning) return
        advance(waiting.request, permissionHandled = true, warningHandled = true)
    }

    fun cancel() {
        mutableProgress.value = null
    }

    private suspend fun advance(request: StartRequest, permissionHandled: Boolean, warningHandled: Boolean) {
        val decision = decideStart(
            needsPermission = environment.needsNotificationPermission(),
            backgroundRestricted = environment.isBackgroundRestricted(),
            permissionHandled = permissionHandled,
            warningHandled = warningHandled,
        )
        when (decision) {
            StartDecision.RequestPermission -> {
                mutableProgress.value = StartProgress(request, StartProgress.Stage.AwaitingPermission)
                environment.markNotificationPermissionRequested()
                requestNotificationPermission()
            }
            StartDecision.WarnBackgroundRestricted ->
                mutableProgress.value = StartProgress(request, StartProgress.Stage.BackgroundWarning)
            StartDecision.Start -> {
                mutableProgress.value = null
                launch(request)
            }
        }
    }
}
