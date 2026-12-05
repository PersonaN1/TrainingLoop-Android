package io.github.personan1.trainingloop.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import io.github.personan1.trainingloop.R

/** Tabs of the bottom navigation bar (SPEC D13, D26): Workouts · Calendar · History · Exercises · Settings. */
enum class TopLevelTab(val route: Route, @StringRes val label: Int, val icon: ImageVector) {
    Workouts(Route.Workouts, R.string.tab_workouts, Icons.Outlined.FitnessCenter),
    Calendar(Route.Calendar, R.string.tab_calendar, Icons.Outlined.CalendarMonth),
    History(Route.History, R.string.tab_history, Icons.Outlined.History),
    Exercises(Route.Exercises, R.string.tab_exercises, Icons.AutoMirrored.Outlined.List),
    Settings(Route.Settings, R.string.tab_settings, Icons.Outlined.Settings),
    ;

    fun isCurrent(destination: NavDestination?): Boolean = when (this) {
        Workouts -> destination?.hasRoute<Route.Workouts>()
        Calendar -> destination?.hasRoute<Route.Calendar>()
        History -> destination?.hasRoute<Route.History>()
        Exercises -> destination?.hasRoute<Route.Exercises>()
        Settings -> destination?.hasRoute<Route.Settings>()
    } == true
}
