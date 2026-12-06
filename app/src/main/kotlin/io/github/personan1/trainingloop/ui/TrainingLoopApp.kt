package io.github.personan1.trainingloop.ui

import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.personan1.trainingloop.data.AppContainer
import io.github.personan1.trainingloop.data.AppSettingsValues
import io.github.personan1.trainingloop.ui.navigation.TrainingLoopNavHost
import io.github.personan1.trainingloop.ui.theme.TrainingLoopTheme
import io.github.personan1.trainingloop.ui.theme.isDarkTheme
import io.github.personan1.trainingloop.ui.workout.WorkoutHost

/** Repositories and settings for screens: `LocalAppContainer.current`. */
val LocalAppContainer = staticCompositionLocalOf<AppContainer> { error("LocalAppContainer is not provided") }

/**
 * The stored settings, already read: a screen that only shows or hides something by a setting takes it from here,
 * so its first frame is right (a flow collected with a default would insert the item a frame later and, in a lazy
 * list, push it above the viewport).
 */
val LocalAppSettings = compositionLocalOf<AppSettingsValues> { error("LocalAppSettings is not provided") }

/** The whole UI: theme from Settings, the navigation graph and the workout overlay over it. */
@Composable
fun TrainingLoopApp(container: AppContainer) {
    // Nothing is drawn until the stored settings are read, so a chosen theme never flashes the other one.
    val settings by container.settings.values.collectAsStateWithLifecycle(initialValue = null)
    val loaded = settings ?: return
    CompositionLocalProvider(LocalAppContainer provides container, LocalAppSettings provides loaded) {
        TrainingLoopTheme(loaded.theme) {
            SystemBars(lightIcons = isDarkTheme(loaded.theme))
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                // iOS RootView: the workout covers the tabs (fullScreenCover) and collapses to a bar above them.
                WorkoutHost { TrainingLoopNavHost() }
            }
        }
    }
}

/** Edge-to-edge with transparent bars whose icons follow the app's theme, not the device's. */
@Composable
private fun SystemBars(lightIcons: Boolean) {
    val activity = LocalActivity.current as? ComponentActivity ?: return
    DisposableEffect(activity, lightIcons) {
        val style = if (lightIcons) {
            SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        } else {
            SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        }
        activity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        onDispose {}
    }
}
