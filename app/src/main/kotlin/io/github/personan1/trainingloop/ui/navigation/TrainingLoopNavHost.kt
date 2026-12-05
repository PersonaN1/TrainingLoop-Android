package io.github.personan1.trainingloop.ui.navigation

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.compose.ui.res.stringResource
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.ui.components.PlaceholderScreen

/** Root scaffold: bottom navigation on the five tabs, hidden on the screens opened from them. */
@Composable
fun TrainingLoopNavHost(modifier: Modifier = Modifier) {
    val navController = rememberNavController()
    val navigator = remember(navController) { AppNavigator(navController) }
    val entry by navController.currentBackStackEntryAsState()
    val currentTab = TopLevelTab.entries.firstOrNull { it.isCurrent(entry?.destination) }
    val bottomBarVisibility = remember { BottomBarVisibility() }

    CompositionLocalProvider(LocalBottomBarVisibility provides bottomBarVisibility) {
        Scaffold(
            modifier = modifier,
            // Screens apply the insets themselves: each has its own top bar.
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (currentTab != null && !bottomBarVisibility.hidden) TrainingLoopNavigationBar(currentTab, navigator::openTab)
            },
        ) { padding: PaddingValues ->
            NavHost(
                navController = navController,
                startDestination = Route.Workouts,
                modifier = Modifier.padding(padding).consumeWindowInsets(padding),
            ) {
                composable<Route.Workouts> { PlaceholderScreen(stringResource(R.string.tab_workouts)) }
                composable<Route.Calendar> { PlaceholderScreen(stringResource(R.string.tab_calendar)) }
                composable<Route.History> { PlaceholderScreen(stringResource(R.string.tab_history)) }
                composable<Route.Exercises> { PlaceholderScreen(stringResource(R.string.tab_exercises)) }
                composable<Route.Settings> { PlaceholderScreen(stringResource(R.string.tab_settings)) }
            }
        }
    }
}
