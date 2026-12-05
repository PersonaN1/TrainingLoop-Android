package io.github.personan1.trainingloop.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable

/** Brand theme without dynamic color: light or dark. The theme setting arrives with the settings screen. */
@Composable
fun TrainingLoopTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) DarkColorScheme else LightColorScheme,
        typography = TrainingLoopTypography,
        content = content,
    )
}
