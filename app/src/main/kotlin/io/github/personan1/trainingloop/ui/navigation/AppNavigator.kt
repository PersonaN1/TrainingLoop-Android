package io.github.personan1.trainingloop.ui.navigation

import androidx.compose.runtime.Stable
import androidx.navigation.NavController
import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.ui.calendar.CalendarDayRequest
import java.util.UUID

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

    // ---- Templates ----

    fun openTemplate(templateId: UUID) = navController.navigate(Route.TemplatePreview(templateId.toString()))

    fun newTemplate() = navController.navigate(Route.TemplateEditor())

    fun editTemplate(templateId: UUID) = navController.navigate(Route.TemplateEditor(templateId.toString()))

    // ---- Exercises ----

    /**
     * Opens the exercise picker. The pick comes back to the calling screen through [ExercisePickerResultEffect]
     * with the same [requestKey].
     */
    fun pickExercises(mode: ExercisePickerMode, requestKey: String) =
        navController.navigate(Route.ExercisePicker(replace = mode == ExercisePickerMode.Replace, requestKey = requestKey))

    /** The picker's "Add (N)" or its tap in Replace mode: hands [exerciseIds] to the opener and closes the picker. */
    fun finishExercisePicker(requestKey: String, exerciseIds: List<UUID>) {
        navController.previousBackStackEntry?.savedStateHandle?.set(
            NavResults.EXERCISE_PICKER,
            NavResults.encode(ExercisePickerResult(requestKey, exerciseIds.map(UUID::toString))),
        )
        navController.popBackStack()
    }

    fun openExercise(exerciseId: UUID) = navController.navigate(Route.ExerciseDetail(exerciseId.toString()))

    /** The custom exercise editor: new, edit or duplicate. Check the limit before New and Copy (SPEC D8). */
    fun openExerciseEditor(target: ExerciseEditorTarget) = navController.navigate(target.toRoute())

    /** A built-in exercise's muscles, sides and note. */
    fun editBuiltinExercise(exerciseId: UUID) =
        navController.navigate(Route.BuiltinExerciseEditor(exerciseId.toString()))

    // ---- History ----

    fun openWorkoutRecord(workoutId: UUID) = navController.navigate(Route.WorkoutRecord(workoutId.toString()))

    /** History's "+": a past workout typed in by hand. */
    fun addWorkoutRecord() = navController.navigate(Route.RecordEditor())

    fun editWorkoutRecord(workoutId: UUID) = navController.navigate(Route.RecordEditor(workoutId.toString()))

    // ---- Calendar ----

    fun openSession(sessionId: UUID) = navController.navigate(Route.Session(sessionId.toString()))

    /** The Calendar's "+": "New Session" on [day]. */
    fun newSession(day: CalendarDay) = navController.navigate(Route.SessionEditor(day.key))

    /**
     * Shows [day] in the Calendar tab (the week strip, a record's session row): switches to the tab, goes back
     * to its root and hands the day over through [request], which the Calendar screen consumes.
     */
    fun showCalendarDay(day: CalendarDay, request: CalendarDayRequest) {
        request.show(day)
        openTab(TopLevelTab.Calendar)
        navController.popBackStack<Route.Calendar>(inclusive = false)
    }

    // ---- Settings ----

    fun openHiddenExercises() = navController.navigate(Route.HiddenExercises)

    fun openArchivedExercises() = navController.navigate(Route.ArchivedExercises)
}
