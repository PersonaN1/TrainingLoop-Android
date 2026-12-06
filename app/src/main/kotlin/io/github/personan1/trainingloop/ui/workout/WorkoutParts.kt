package io.github.personan1.trainingloop.ui.workout

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import io.github.personan1.trainingloop.ui.theme.TrainingLoopCoral
import io.github.personan1.trainingloop.ui.theme.TrainingLoopRecordText
import java.time.Instant
import kotlinx.coroutines.delay

/** The workout's colors (iOS `Color.rest`, `.work`, `.record`; DESIGN V1, V7, V17). */
object WorkoutColors {
    /** Rest is green in both apps. */
    val Rest = Color(0xFF1E8E52)

    /** The set timer is sea blue, as the set card of the notification. */
    val Work = Color(0xFF0E7C9E)

    /** Coral means a record: icons and 🏆. */
    val Record = TrainingLoopCoral
}

/** Record text: dark coral on a light background, the bright one on a dark background (iOS `recordText`). */
@Composable
fun recordTextColor(): Color =
    if (MaterialTheme.colorScheme.background.luminance() < 0.5f) TrainingLoopCoral else TrainingLoopRecordText

/** The wall clock, ticking every [periodMillis] while in the composition (iOS `TimelineView(.periodic)`). */
@Composable
fun rememberNow(periodMillis: Long = 250): State<Instant> = produceState(Instant.now(), periodMillis) {
    while (true) {
        value = Instant.now()
        delay(periodMillis - System.currentTimeMillis() % periodMillis)
    }
}

/** "Keep Screen On" while a workout runs (D20). */
@Composable
fun KeepScreenOn(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, enabled) {
        view.keepScreenOn = enabled
        onDispose { view.keepScreenOn = false }
    }
}
