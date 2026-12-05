package io.github.personan1.trainingloop.ui.workout

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.ActiveWorkout
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.SetRanges
import io.github.personan1.trainingloop.ui.common.repsInTimeText
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.components.WithMaxFontScale
import io.github.personan1.trainingloop.ui.templates.tabular
import io.github.personan1.trainingloop.ui.theme.TimerTextStyles
import io.github.personan1.trainingloop.workout.WorkoutController

private val PanelDigits = TimerTextStyles.workoutDigits.copy(fontSize = 40.sp, lineHeight = 46.sp, fontWeight = FontWeight.SemiBold)
private val WhiteOverlay = Color.White.copy(alpha = 0.18f)

/**
 * The rest at the bottom of the workout (DESIGN V3): time left, −10 / +10 / Skip, a green bar, the next set.
 * A tap on the time opens it over the whole screen.
 */
@Composable
fun RestPanel(rest: ActiveWorkout.Rest, next: String?, controller: WorkoutController, onExpand: () -> Unit) {
    val now by rememberNow()
    val left = rest.left(now)
    val title = stringResource(if (rest.isPaused) R.string.workout_rest_paused else R.string.workout_rest)
    val hint = stringResource(R.string.workout_rest_expand_hint)
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 3.dp) {
        Column(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(role = Role.Button, onClickLabel = hint, onClick = onExpand),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = WorkoutColors.Rest)
                        Icon(Icons.Filled.OpenInFull, contentDescription = null, tint = WorkoutColors.Rest, modifier = Modifier.size(14.dp))
                    }
                    WithMaxFontScale(1.3f) {
                        Text(WorkoutFormat.restTime(left), style = PanelDigits, maxLines = 1)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PanelButton(stringResource(R.string.workout_minus_10), stringResource(R.string.workout_minus_10_spoken)) {
                        controller.adjustRest(-10)
                    }
                    PanelButton(stringResource(R.string.workout_plus_10), stringResource(R.string.workout_plus_10_spoken)) {
                        controller.adjustRest(10)
                    }
                    PanelButton(stringResource(R.string.workout_skip), null, controller::skipRest)
                }
            }
            LinearProgressIndicator(
                progress = { ((rest.totalSeconds - left) / rest.totalSeconds.coerceAtLeast(1)).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = WorkoutColors.Rest,
                drawStopIndicator = {},
            )
            if (next != null) {
                Text(
                    next,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PanelButton(text: String, spoken: String?, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        modifier = if (spoken != null) Modifier.semantics { contentDescription = spoken } else Modifier,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge.tabular())
    }
}

/**
 * The set timer at the bottom (DESIGN V17), sea blue like the set card: the time counting down, "Stop".
 * Reps in a set time ask "How many reps?" at zero; a set on time counts on past zero until "Stop" (D27).
 * [last] is last time's set: its reps start the stepper.
 */
@Composable
fun SetTimerPanel(timer: ActiveWorkout.SetTimer, title: String, last: PlannedSet?, controller: WorkoutController) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 3.dp) {
        Column(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = WorkoutColors.Work,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = controller::cancelSetTimer) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(R.string.action_cancel),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Box(Modifier.padding(end = 12.dp)) {
                if (timer.stoppedAt != null) {
                    RepsInput(timer, last?.reps, controller)
                } else {
                    TimerClock(timer, controller)
                }
            }
        }
    }
}

@Composable
private fun TimerClock(timer: ActiveWorkout.SetTimer, controller: WorkoutController) {
    val now by rememberNow()
    val left = timer.left(now)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WithMaxFontScale(1.3f) {
                Text(
                    WorkoutFormat.setTimerTime(left),
                    style = PanelDigits,
                    color = if (left >= 0) MaterialTheme.colorScheme.onSurface else WorkoutColors.Work,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
            }
            Button(
                onClick = controller::stopSetTimer,
                colors = ButtonDefaults.buttonColors(containerColor = WorkoutColors.Work, contentColor = Color.White),
                modifier = Modifier.heightIn(min = 52.dp),
                contentPadding = PaddingValues(horizontal = 28.dp),
            ) {
                Text(stringResource(R.string.workout_stop), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
        }
        if (timer.targetSeconds > 0) {
            val target = timer.targetSeconds.toDouble()
            LinearProgressIndicator(
                progress = { (minOf(target, target - maxOf(0.0, left)) / target).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = WorkoutColors.Work,
                drawStopIndicator = {},
            )
        }
    }
}

/** "How many reps?": a stepper from last time's reps and Done, which ticks the set with its set time. */
@Composable
private fun RepsInput(timer: ActiveWorkout.SetTimer, lastReps: Int?, controller: WorkoutController) {
    val resources = uiResources()
    var reps by rememberSaveable(timer.setID) { mutableIntStateOf(lastReps ?: 0) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.workout_how_many_reps), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                resources.repsInTimeText(reps.toString(), timer.targetSeconds),
                style = MaterialTheme.typography.bodyMedium.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val repsLabel = stringResource(R.string.workout_field_reps)
        IconButton(
            onClick = { reps = (reps - 1).coerceAtLeast(0) },
            enabled = reps > SetRanges.reps.first,
            modifier = Modifier.semantics { contentDescription = "$repsLabel −1" },
        ) { Text(stringResource(R.string.workout_fewer_reps), style = MaterialTheme.typography.headlineSmall) }
        Text(
            reps.toString(),
            style = TimerTextStyles.metric.copy(fontSize = 28.sp, lineHeight = 34.sp),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        IconButton(
            onClick = { reps = (reps + 1).coerceAtMost(SetRanges.reps.last) },
            enabled = reps < SetRanges.reps.last,
            modifier = Modifier.semantics { contentDescription = "$repsLabel +1" },
        ) { Text(stringResource(R.string.workout_more_reps), style = MaterialTheme.typography.headlineSmall) }
        Button(
            onClick = { controller.finishSetTimer(reps) },
            enabled = reps >= 1,
            colors = ButtonDefaults.buttonColors(containerColor = WorkoutColors.Work, contentColor = Color.White),
        ) { Text(stringResource(R.string.workout_done), fontWeight = FontWeight.SemiBold) }
    }
}

/**
 * The rest over the whole screen, green like SetLoop's workout screen (DESIGN V3): a ring with large digits,
 * −10 / pause / +10, Skip and the next set. Side by side when the screen is wider than high.
 */
@Composable
fun RestScreen(rest: ActiveWorkout.Rest, next: String?, controller: WorkoutController, onCollapse: () -> Unit) {
    BackHandler(onBack = onCollapse)
    LightSystemBarIcons()
    val now by rememberNow()
    val left = rest.left(now)
    val title = stringResource(if (rest.isPaused) R.string.workout_rest_paused else R.string.workout_rest)
    Surface(modifier = Modifier.fillMaxSize(), color = WorkoutColors.Rest, contentColor = Color.White) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val width = maxWidth
            val height = maxHeight
            val landscape = width > height
            if (landscape) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(32.dp),
                ) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        RestRing(rest, left, minOf(height - 32.dp, 220.dp).coerceAtLeast(120.dp))
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        RestInfo(title, next)
                        RestControls(rest, controller)
                        SkipButton(controller)
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(28.dp),
                ) {
                    Spacer(Modifier.weight(1f))
                    RestInfo(title, next)
                    RestRing(rest, left, minOf(width - 48.dp, 280.dp, height * 0.42f).coerceAtLeast(140.dp))
                    RestControls(rest, controller)
                    Spacer(Modifier.weight(1f))
                    SkipButton(controller)
                }
            }
            IconButton(onClick = onCollapse, modifier = Modifier.align(Alignment.TopStart).padding(4.dp)) {
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(R.string.workout_collapse), tint = Color.White)
            }
        }
    }
}

@Composable
private fun RestInfo(title: String, next: String?) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = TimerTextStyles.workoutTitle, color = Color.White, textAlign = TextAlign.Center)
        // Keeps its height when empty, so nothing below jumps.
        Text(
            next ?: " ",
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RestRing(rest: ActiveWorkout.Rest, left: Double, size: Dp) {
    val resources = uiResources()
    val progress = if (rest.totalSeconds > 0) (left / rest.totalSeconds).toFloat().coerceIn(0f, 1f) else 0f
    val spoken = WorkoutFormat.spokenDuration(resources, left)
    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 12.dp.toPx()
            val inset = stroke / 2
            val arc = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(Color.White.copy(alpha = 0.25f), 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
            drawArc(Color.White, -90f, 360f * progress, false, Offset(inset, inset), arc, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        WithMaxFontScale(1.15f) {
            Text(
                WorkoutFormat.restTime(left),
                style = TimerTextStyles.workoutDigits.copy(fontSize = (size.value * 0.28f).sp, lineHeight = (size.value * 0.32f).sp),
                color = Color.White,
                maxLines = 1,
                modifier = Modifier.clearAndSetSemantics { contentDescription = spoken },
            )
        }
    }
}

/** The row never changes layout, so a button never moves under the finger. */
@Composable
private fun RestControls(rest: ActiveWorkout.Rest, controller: WorkoutController) {
    Row(horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundControl(64.dp, stringResource(R.string.workout_minus_10_spoken), { controller.adjustRest(-10) }) {
            Text(stringResource(R.string.workout_minus_10), style = TimerTextStyles.metric, color = Color.White)
        }
        RoundControl(
            88.dp,
            stringResource(if (rest.isPaused) R.string.workout_resume else R.string.workout_pause),
            controller::toggleRestPause,
        ) {
            Icon(if (rest.isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause, contentDescription = null, tint = Color.White, modifier = Modifier.size(36.dp))
        }
        RoundControl(64.dp, stringResource(R.string.workout_plus_10_spoken), { controller.adjustRest(10) }) {
            Text(stringResource(R.string.workout_plus_10), style = TimerTextStyles.metric, color = Color.White)
        }
    }
}

@Composable
private fun RoundControl(size: Dp, description: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(size).clearAndSetSemantics {
            contentDescription = description
            onClick { onClick(); true }
        },
        shape = CircleShape,
        color = WhiteOverlay,
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

@Composable
private fun SkipButton(controller: WorkoutController) {
    TextButton(
        onClick = controller::skipRest,
        shape = CircleShape,
        colors = ButtonDefaults.textButtonColors(containerColor = WhiteOverlay, contentColor = Color.White),
        modifier = Modifier.heightIn(min = 56.dp),
        contentPadding = PaddingValues(horizontal = 36.dp),
    ) {
        Text(stringResource(R.string.workout_skip), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

/** White status and navigation bar icons over the green, back to what they were when it closes. */
@Composable
private fun LightSystemBarIcons() {
    val view = LocalView.current
    if (view.isInEditMode) return
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window ?: return@DisposableEffect onDispose {}
        val controller = WindowCompat.getInsetsController(window, view)
        val status = controller.isAppearanceLightStatusBars
        val navigation = controller.isAppearanceLightNavigationBars
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
        onDispose {
            controller.isAppearanceLightStatusBars = status
            controller.isAppearanceLightNavigationBars = navigation
        }
    }
}
