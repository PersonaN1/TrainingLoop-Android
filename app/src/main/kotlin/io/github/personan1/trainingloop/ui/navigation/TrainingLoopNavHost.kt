package io.github.personan1.trainingloop.ui.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.navigation.toRoute
import androidx.compose.ui.res.stringResource
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.ui.components.PlaceholderScreen
import io.github.personan1.trainingloop.ui.exercisedetail.ExerciseDetailScreen
import io.github.personan1.trainingloop.ui.exercises.BuiltinExerciseEditorScreen
import io.github.personan1.trainingloop.ui.exercises.ExerciseEditorScreen
import io.github.personan1.trainingloop.ui.exercises.ExercisePickerScreen
import io.github.personan1.trainingloop.ui.exercises.ExercisesScreen
import io.github.personan1.trainingloop.ui.history.HistoryScreen
import io.github.personan1.trainingloop.ui.history.RecordEditorScreen
import io.github.personan1.trainingloop.ui.history.WorkoutRecordScreen
import io.github.personan1.trainingloop.ui.templates.TemplateEditorScreen
import io.github.personan1.trainingloop.ui.templates.TemplateListScreen
import io.github.personan1.trainingloop.ui.templates.TemplatePreviewScreen
import io.github.personan1.trainingloop.ui.workout.RunningWorkoutBar
import java.util.UUID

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
                Column {
                    val tabBar = currentTab != null && !bottomBarVisibility.hidden
                    // The collapsed running workout sits above the tab bar (iOS tabViewBottomAccessory).
                    RunningWorkoutBar(if (tabBar) Modifier else Modifier.navigationBarsPadding())
                    if (tabBar && currentTab != null) TrainingLoopNavigationBar(currentTab, navigator::openTab)
                }
            },
        ) { padding: PaddingValues ->
            NavHost(
                navController = navController,
                startDestination = Route.Workouts,
                modifier = Modifier.padding(padding).consumeWindowInsets(padding),
            ) {
                composable<Route.Workouts> { TemplateListScreen(navigator) }
                composable<Route.Calendar> { PlaceholderScreen(stringResource(R.string.tab_calendar)) }
                composable<Route.History> { HistoryScreen(navigator, onAddRecord = navigator::addWorkoutRecord) }
                composable<Route.Exercises> { ExercisesScreen(navigator) }
                composable<Route.Settings> { PlaceholderScreen(stringResource(R.string.tab_settings)) }

                // Templates
                composable<Route.TemplatePreview> {
                    TemplatePreviewScreen(it.toRoute<Route.TemplatePreview>().templateId.toUuid(), navigator)
                }
                composable<Route.TemplateEditor> {
                    TemplateEditorScreen(it.toRoute<Route.TemplateEditor>().templateId?.toUuid(), navigator)
                }

                // Exercises
                composable<Route.ExercisePicker> {
                    val route = it.toRoute<Route.ExercisePicker>()
                    ExercisePickerScreen(
                        mode = if (route.replace) ExercisePickerMode.Replace else ExercisePickerMode.Add,
                        onPick = { ids -> navigator.finishExercisePicker(route.requestKey, ids) },
                        onCancel = navigator::back,
                    )
                }
                composable<Route.ExerciseEditor> {
                    ExerciseEditorScreen(
                        target = it.toRoute<Route.ExerciseEditor>().toTarget(),
                        onSaved = { navigator.back() },
                        onClose = navigator::back,
                    )
                }
                composable<Route.BuiltinExerciseEditor> {
                    BuiltinExerciseEditorScreen(it.toRoute<Route.BuiltinExerciseEditor>().exerciseId.toUuid(), navigator::back)
                }
                composable<Route.ExerciseDetail> {
                    ExerciseDetailScreen(it.toRoute<Route.ExerciseDetail>().exerciseId.toUuid(), navigator)
                }

                // History
                composable<Route.WorkoutRecord> {
                    WorkoutRecordScreen(
                        workoutId = it.toRoute<Route.WorkoutRecord>().workoutId.toUuid(),
                        navigator = navigator,
                        onEdit = navigator::editWorkoutRecord,
                    )
                }
                composable<Route.RecordEditor> {
                    RecordEditorScreen(it.toRoute<Route.RecordEditor>().workoutId?.toUuid(), navigator)
                }
            }
        }
    }
}

private fun String.toUuid(): UUID = UUID.fromString(this)
