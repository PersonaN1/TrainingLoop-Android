package io.github.personan1.trainingloop.ui.workout

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.ui.LocalAppContainer
import io.github.personan1.trainingloop.ui.templates.tabular
import io.github.personan1.trainingloop.workout.WorkoutController

/**
 * The running workout over the app (iOS `RootView`): [content] is the tabs; while the workout is open it covers
 * them full screen (iOS `fullScreenCover`), and "Is the workout still going?" (D19) shows over either.
 * Collapsed, the workout is a [RunningWorkoutBar] above the navigation bar, which the root scaffold places.
 * Also holds the screen on while a workout runs, when Keep Screen On is set (D20).
 */
@Composable
fun WorkoutHost(content: @Composable () -> Unit) {
    val container = LocalAppContainer.current
    val controller = container.workout
    val state by controller.state.collectAsStateWithLifecycle()
    val settings by container.workoutSettings.collectAsStateWithLifecycle()
    KeepScreenOn(state.isRunning && settings.keepScreenOn)

    Box(Modifier.fillMaxSize()) {
        // Covered: TalkBack must not reach the tabs under the workout.
        Box(if (state.isPresented) Modifier.fillMaxSize().clearAndSetSemantics {} else Modifier.fillMaxSize()) { content() }
        AnimatedVisibility(
            visible = state.isPresented,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            WorkoutScreen()
        }
    }
    if (state.asksIfForgotten) ForgottenWorkoutDialog(controller, canFinish = (state.workout?.doneSetCount ?: 0) > 0)
}

/** "Is the workout still going?" (D19): Continue, or Finish to the last tick; nothing ticked offers Discard. */
@Composable
private fun ForgottenWorkoutDialog(controller: WorkoutController, canFinish: Boolean) {
    AlertDialog(
        onDismissRequest = controller::dismissForgotten,
        title = { Text(stringResource(R.string.workout_forgotten_title)) },
        text = { Text(stringResource(R.string.workout_forgotten_message)) },
        confirmButton = {
            TextButton(onClick = controller::keepGoing) { Text(stringResource(R.string.workout_continue)) }
        },
        dismissButton = {
            if (canFinish) {
                TextButton(onClick = controller::finishForgotten) { Text(stringResource(R.string.workout_finish)) }
            } else {
                // Nothing to save, so no summary.
                TextButton(onClick = controller::discard) {
                    Text(stringResource(R.string.workout_discard), color = MaterialTheme.colorScheme.error)
                }
            }
        },
    )
}

/**
 * The collapsed workout (iOS `RunningWorkoutBar`): name, time and the rest; a tap opens it. Shows nothing while
 * no workout runs or the workout is open. Place it right above the navigation bar.
 */
@Composable
fun RunningWorkoutBar(modifier: Modifier = Modifier) {
    val controller = LocalAppContainer.current.workout
    val state by controller.state.collectAsStateWithLifecycle()
    val workout = state.workout
    if (workout == null || state.isPresented) return
    val now by rememberNow()
    val rest = state.rest
    Surface(
        onClick = { controller.setPresented(true) },
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 3.dp,
    ) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        workout.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        WorkoutFormat.elapsed(workout.startedAt, now),
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (rest != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(
                            if (rest.isPaused) Icons.Filled.Pause else Icons.Filled.Timer,
                            contentDescription = stringResource(if (rest.isPaused) R.string.workout_rest_paused else R.string.workout_rest),
                            tint = WorkoutColors.Rest,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            WorkoutFormat.restTime(rest.left(now)),
                            style = MaterialTheme.typography.titleSmall.tabular(),
                            fontWeight = FontWeight.SemiBold,
                            color = WorkoutColors.Rest,
                        )
                    }
                }
                Icon(
                    Icons.Filled.KeyboardArrowUp,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
