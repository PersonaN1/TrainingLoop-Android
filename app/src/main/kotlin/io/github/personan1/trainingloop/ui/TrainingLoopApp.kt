package io.github.personan1.trainingloop.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import io.github.personan1.trainingloop.data.AppContainer
import io.github.personan1.trainingloop.ui.navigation.TrainingLoopNavHost
import io.github.personan1.trainingloop.ui.theme.TrainingLoopTheme

/** Repositories and settings for screens: `LocalAppContainer.current`. */
val LocalAppContainer = staticCompositionLocalOf<AppContainer> { error("LocalAppContainer is not provided") }

/** The whole UI: theme and the navigation graph. The workout overlay comes with the workout runtime. */
@Composable
fun TrainingLoopApp(container: AppContainer) {
    CompositionLocalProvider(LocalAppContainer provides container) {
        TrainingLoopTheme {
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                TrainingLoopNavHost()
            }
        }
    }
}
