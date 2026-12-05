package io.github.personan1.trainingloop.ui.navigation

import kotlinx.serialization.Serializable

/** Type-safe Navigation Compose destinations. The workout is not a route: it covers the app (`TrainingLoopApp`). */
sealed interface Route {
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
}
