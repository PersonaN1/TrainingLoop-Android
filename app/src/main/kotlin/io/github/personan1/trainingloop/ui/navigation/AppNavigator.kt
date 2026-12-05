package io.github.personan1.trainingloop.ui.navigation

import androidx.compose.runtime.Stable
import androidx.navigation.NavController

/**
 * What screens may do to navigation. Screens take an [AppNavigator] instead of a `NavController`, so the
 * graph in `TrainingLoopNavHost` does not change when a screen's content does.
 */
@Stable
class AppNavigator(private val navController: NavController) {
    fun back() {
        navController.popBackStack()
    }

    /** Opens a bottom navigation tab, keeping the back stack of each tab. */
    fun openTab(tab: TopLevelTab) {
        navController.navigate(tab.route) {
            popUpTo(navController.graph.startDestinationId) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
}
