package io.github.personan1.trainingloop.ui.navigation

import kotlinx.serialization.Serializable

/**
 * Type-safe Navigation Compose destinations. The workout is not a route: it covers the app (`TrainingLoopApp`).
 *
 * IDs travel as strings (`UUID.toString()`); `TrainingLoopNavHost` parses them and hands screens a `UUID`.
 * Enum values travel as their core `rawValue`. iOS sheets that are whole screens (editors, the picker) are
 * full-screen routes here; small iOS sheets (duration, set, info) stay inside their screen as bottom sheets.
 * Screens never navigate with these directly: they call [AppNavigator].
 */
sealed interface Route {
    // ---- Tabs (SPEC D13, D26) ----

    @Serializable
    data object Workouts : Route

    @Serializable
    data object Calendar : Route

    @Serializable
    data object History : Route

    @Serializable
    data object Exercises : Route

    @Serializable
    data object Settings : Route

    // ---- Templates (ui/templates) ----

    /** iOS `TemplatePreviewView`, pushed from the Workouts tab. */
    @Serializable
    data class TemplatePreview(val templateId: String) : Route

    /** iOS `TemplateEditorView(template:)`. A null [templateId] creates a new template. */
    @Serializable
    data class TemplateEditor(val templateId: String? = null) : Route

    // ---- Exercises (ui/exercises) ----

    /**
     * iOS `ExercisePickerView`. [replace] is `ExercisePickerMode.Replace` (exactly one exercise), else Add
     * (several, "Add (N)"). The pick goes back to the opener as an [ExercisePickerResult] tagged with
     * [requestKey] (see `NavResults.kt`).
     */
    @Serializable
    data class ExercisePicker(val replace: Boolean = false, val requestKey: String = "") : Route

    /**
     * iOS `ExerciseEditorView(draft:)` for a custom exercise; see [ExerciseEditorTarget] for the cases. Exactly
     * one of: [exerciseId] (edit), [copyOfId] + [name] (Duplicate), neither (new; [primaryGroup], [equipment] are
     * `MuscleGroup` / `Equipment` raw values, [name] the prefilled name).
     */
    @Serializable
    data class ExerciseEditor(
        val exerciseId: String? = null,
        val copyOfId: String? = null,
        val name: String? = null,
        val primaryGroup: String? = null,
        val equipment: String? = null,
    ) : Route

    /** iOS `BuiltinExerciseEditorView`: a built-in exercise's muscles, sides and note. */
    @Serializable
    data class BuiltinExerciseEditor(val exerciseId: String) : Route

    // ---- Exercise detail (ui/exercisedetail) ----

    /** iOS `ExerciseDetailView`, pushed from the Exercises tab. */
    @Serializable
    data class ExerciseDetail(val exerciseId: String) : Route

    // ---- History (ui/history) ----

    /** iOS `WorkoutRecordView`: a finished workout, opened from History, the calendar and an exercise's list. */
    @Serializable
    data class WorkoutRecord(val workoutId: String) : Route

    /** iOS `TemplateEditorView(record:)`: edits a finished workout; a null [workoutId] adds a past workout. */
    @Serializable
    data class RecordEditor(val workoutId: String? = null) : Route

    // ---- Calendar (ui/calendar, SPEC D26) ----

    /** iOS `SessionView`: a planned session, pushed from the Calendar tab. */
    @Serializable
    data class Session(val sessionId: String) : Route

    /** iOS `SessionEditorView` ("New Session") for the day with `CalendarDay.key` [dayKey]. */
    @Serializable
    data class SessionEditor(val dayKey: Int) : Route

    // ---- Settings (ui/settings) ----

    /** iOS `HiddenExercisesView`: hidden built-in exercises, to show again. */
    @Serializable
    data object HiddenExercises : Route

    /** iOS `ArchivedExercisesView`: archived custom exercises, to restore. */
    @Serializable
    data object ArchivedExercises : Route
}
