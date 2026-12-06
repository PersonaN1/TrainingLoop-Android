package io.github.personan1.trainingloop.workout

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import io.github.personan1.trainingloop.MainActivity
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.WorkoutActivityAttributes
import java.time.Instant
import java.util.Locale
import kotlin.math.ceil

/**
 * The one ongoing notification of the running workout: the Android form of the iOS Live Activity (TECH T8,
 * DESIGN V11; iOS `WorkoutLiveActivity` lock-screen view), built from core [WorkoutActivityAttributes].
 *
 * - **Rest card** (green): "Rest" with a system chronometer counting down to the rest's end ("Rest · Paused · 1:05"
 *   while paused), "Next: Squat, set 2 · 60 kg × 8", buttons "+10" and "Skip".
 * - **Set timer** (sea blue, SPEC D27): "Squat · set 2 of 4", the chronometer counting down to zero, "Stop". A set
 *   on time counts on past zero: from zero on it counts up from the timer's end without a sign (iOS
 *   `Text(end, style: .timer)`), and a set without a time counts up from its start; reps in a set time at zero:
 *   "Enter the reps in TrainingLoop", no buttons.
 * - **Set card** (sea blue): "Squat · set 2 of 4", the plan, "Superset · next …", "Start" when the set has a set
 *   timer, otherwise "Done" when it has values to tick; the chronometer shows the workout's time, as the
 *   header of the iOS card does. "All sets are done" when nothing is left.
 *
 * The countdowns run system-side, so the notification is rebuilt only when [WorkoutActivity] changes (iOS
 * `LiveActivityManager.update` skips an unchanged state) and once more when a set on time passes zero
 * ([isPastZero]; the service re-renders at the zero signal). Not promoted as an Android 16 Live Update: those must
 * not be colorized, and the rest/set colour is the point (as SetLoop).
 */
class WorkoutNotification(private val context: Context) {
    /** Low importance: no sound of its own (the service plays the signals), no heads-up. */
    fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.workout_notif_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.workout_notif_channel_description)
            setShowBadge(false)
        }
        // "Rest is over" (RestOverNotice): it must be heard, so the default sound and a heads-up; the ringer mode
        // and Do Not Disturb decide whether it sounds or vibrates.
        val restOver = NotificationChannel(
            REST_OVER_CHANNEL_ID,
            context.getString(R.string.workout_rest_over_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.workout_rest_over_channel_description)
            setShowBadge(false)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(channel, restOver))
    }

    /**
     * "Rest is over" / "Time is up" with [next] as its text ([RestOverNotice]); [silent] when all the signals are
     * off (iOS: no sound then). A tap opens the workout.
     */
    fun buildRestOver(kind: RestOverNotice.Kind, next: String?, silent: Boolean): Notification {
        val title = when (kind) {
            RestOverNotice.Kind.RestOver -> R.string.workout_audio_rest_over
            RestOverNotice.Kind.TimeUp -> R.string.workout_audio_time_up
        }
        val builder = Notification.Builder(context, REST_OVER_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_workout)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentTitle(context.getString(title))
            .setColor(REST_COLOR)
            .setAutoCancel(true)
            .setLocalOnly(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(openAppIntent())
        if (next != null) builder.setContentText(next)
        // A child of a group that alerts only for its summary: shown, but without sound or vibration (what
        // NotificationCompat's setSilent does on every API).
        if (silent) builder.setGroup(SILENT_GROUP).setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
        return builder.build()
    }

    /**
     * The notification for [activity]. With [showOnLockScreen] off (Settings "Show on lock screen", iOS: no Live
     * Activity at all) it is hidden on the lock screen; a foreground service can't do without one. [now] decides
     * whether a set on time is past zero ([isPastZero]).
     */
    fun build(activity: WorkoutActivity, showOnLockScreen: Boolean, now: Instant = Instant.now()): Notification {
        val state = activity.content
        val rest = state.rest
        val work = state.work
        val builder = baseBuilder(showOnLockScreen)
            .setSubText(activity.attributes.workoutName)
            .setColor(if (rest != null) REST_COLOR else SET_COLOR)
            .setColorized(true)
        val details: List<String>
        when {
            rest != null -> {
                val pausedLeft = rest.pausedLeft
                if (pausedLeft != null) {
                    builder.setContentTitle(context.getString(R.string.workout_notif_rest_paused, clockText(pausedLeft)))
                    builder.setShowWhen(false)
                } else {
                    builder.setContentTitle(context.getString(R.string.workout_notif_rest))
                    builder.countDownTo(rest.end.toEpochMilli())
                }
                details = listOf(nextText(state))
            }
            work != null -> {
                builder.setContentTitle(positionText(state))
                if (work.isStopped) {
                    builder.setShowWhen(false)
                    details = listOf(context.getString(R.string.workout_notif_enter_reps))
                } else {
                    // Past zero Android's chronometer would count down into "-0:05": count up from zero instead.
                    if (isPastZero(state, now)) builder.countUpFrom(work.end.toEpochMilli()) else builder.countDownTo(work.end.toEpochMilli())
                    details = listOf(state.plan)
                }
            }
            state.exerciseName != null -> {
                builder.setContentTitle(positionText(state))
                builder.countUpFrom(activity.attributes.startedAt.toEpochMilli())
                details = listOf(state.plan, state.supersetNext.orEmpty())
            }
            else -> {
                builder.setContentTitle(context.getString(R.string.workout_notif_all_done))
                builder.countUpFrom(activity.attributes.startedAt.toEpochMilli())
                details = listOf(context.getString(R.string.workout_notif_open_to_finish))
            }
        }
        val lines = details.filter { it.isNotEmpty() }
        builder.setContentText(lines.firstOrNull())
        if (lines.size > 1) builder.setStyle(Notification.BigTextStyle().bigText(lines.joinToString("\n")))
        for (button in buttons(state)) builder.addAction(action(button))
        return builder.build()
    }

    /**
     * Shown only for the moment a service started without a workout needs before it stops (a foreground service
     * must post a notification after `startForegroundService`).
     */
    fun placeholder(): Notification = baseBuilder(showOnLockScreen = false)
        .setContentTitle(context.getString(R.string.workout_notif_placeholder))
        .setShowWhen(false)
        .build()

    private fun baseBuilder(showOnLockScreen: Boolean): Notification.Builder {
        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_workout)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setLocalOnly(true)
            .setVisibility(if (showOnLockScreen) Notification.VISIBILITY_PUBLIC else Notification.VISIBILITY_SECRET)
            .setContentIntent(openAppIntent())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        return builder
    }

    private fun Notification.Builder.countDownTo(epochMillis: Long) {
        setWhen(epochMillis)
        setShowWhen(true)
        setUsesChronometer(true)
        setChronometerCountDown(true)
    }

    private fun Notification.Builder.countUpFrom(epochMillis: Long) {
        setWhen(epochMillis)
        setShowWhen(true)
        setUsesChronometer(true)
        setChronometerCountDown(false)
    }

    /** "Squat · set 2 of 4". */
    private fun positionText(state: WorkoutActivityAttributes.ContentState): String {
        val name = state.exerciseName ?: return context.getString(R.string.workout_notif_all_done)
        return context.getString(R.string.workout_notif_position, name, state.setNumber, state.setCount)
    }

    /** "Next: Squat, set 2 · 60 kg × 8"; "All sets are done" when none is left. */
    fun nextText(state: WorkoutActivityAttributes.ContentState): String {
        val name = state.exerciseName ?: return context.getString(R.string.workout_notif_all_done)
        val next = context.getString(R.string.workout_notif_next, name, state.setNumber)
        return if (state.plan.isEmpty()) next else "$next · ${state.plan}"
    }

    private fun action(button: Button): Notification.Action {
        val pending = PendingIntent.getService(
            context,
            button.requestCode,
            Intent(context, WorkoutService::class.java).setAction(button.intentAction),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val icon = Icon.createWithResource(context, R.drawable.ic_stat_workout)
        return Notification.Action.Builder(icon, context.getString(button.title), pending).build()
    }

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .putExtra(EXTRA_OPEN_WORKOUT, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** The notification's buttons, each sent to [WorkoutService] as [intentAction]. */
    enum class Button(val intentAction: String, val title: Int, val command: WorkoutCommand, val requestCode: Int) {
        AddRest(WorkoutService.ACTION_ADD_REST, R.string.workout_notif_action_add_rest, WorkoutCommand.AddRest, 1),
        SkipRest(WorkoutService.ACTION_SKIP_REST, R.string.workout_notif_action_skip_rest, WorkoutCommand.SkipRest, 2),
        StopSetTimer(WorkoutService.ACTION_STOP_SET_TIMER, R.string.workout_notif_action_stop, WorkoutCommand.StopSetTimer, 3),
        StartSetTimer(WorkoutService.ACTION_START_SET_TIMER, R.string.workout_notif_action_start, WorkoutCommand.StartSetTimer, 4),
        CompleteSet(WorkoutService.ACTION_COMPLETE_SET, R.string.workout_notif_action_done, WorkoutCommand.CompleteSet, 5),
        ;

        companion object {
            fun forAction(intentAction: String?): Button? = entries.firstOrNull { it.intentAction == intentAction }
        }
    }

    companion object {
        const val CHANNEL_ID = "workout"
        const val NOTIFICATION_ID = 1

        /** The channel and the id of "Rest is over" ([RestOverNotice], [buildRestOver]). */
        const val REST_OVER_CHANNEL_ID = "rest_over"
        const val REST_OVER_NOTIFICATION_ID = 2
        private const val SILENT_GROUP = "rest_over_silent"

        /** Takes "Rest is over" away: the app is in front again (iOS `clearDelivered`). */
        fun cancelRestOver(context: Context) {
            context.getSystemService(NotificationManager::class.java)?.cancel(REST_OVER_NOTIFICATION_ID)
        }

        /** Boolean extra of the tap on the notification: the app opens the workout screen (`setPresented(true)`). */
        const val EXTRA_OPEN_WORKOUT = "io.github.personan1.trainingloop.extra.OPEN_WORKOUT"

        /** Rest green and set sea blue (DESIGN V1, V11). */
        const val REST_COLOR: Int = 0xFF1E8E52.toInt()
        const val SET_COLOR: Int = 0xFF0E7C9E.toInt()

        /**
         * The buttons of [state] (iOS `ActivityButtons`): "+10" and "Skip" during a rest; "Stop" while the set timer
         * runs (none once it stopped); "Start" on a set with a set timer; "Done" on a set with values to tick.
         */
        fun buttons(state: WorkoutActivityAttributes.ContentState): List<Button> {
            val work = state.work
            return when {
                state.rest != null -> listOf(Button.AddRest, Button.SkipRest)
                work != null -> if (work.isStopped) emptyList() else listOf(Button.StopSetTimer)
                state.canStartTimer == true -> listOf(Button.StartSetTimer)
                state.canComplete -> listOf(Button.CompleteSet)
                else -> emptyList()
            }
        }

        /**
         * A running set on time whose timer is at or past zero (a set without a time from its start, D27): it
         * counts up from then on. The notification for it differs from the one before zero.
         */
        fun isPastZero(state: WorkoutActivityAttributes.ContentState, now: Instant): Boolean {
            val work = state.work ?: return false
            return state.rest == null && work.countsOn && !work.isStopped && work.end <= now
        }

        /** "1:05": a paused rest's time left, rounded up (iOS `CountdownText`). */
        internal fun clockText(seconds: Double): String {
            val whole = ceil(seconds).toInt().coerceAtLeast(0)
            return String.format(Locale.ROOT, "%d:%02d", whole / 60, whole % 60)
        }
    }
}
