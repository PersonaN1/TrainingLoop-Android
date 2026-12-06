package io.github.personan1.trainingloop.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavBackStackEntry
import java.util.UUID
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What the exercise picker hands back to the screen that opened it: the opener's [requestKey] (e.g. "add",
 * or "replace:<item id>") and the picked exercises in the order they were ticked.
 */
@Serializable
data class ExercisePickerResult(val requestKey: String, val exerciseIds: List<String>) {
    val ids: List<UUID> get() = exerciseIds.map(UUID::fromString)
}

/**
 * Results going back down the back stack: written by [AppNavigator] into the previous entry's
 * `SavedStateHandle` (as a JSON string: survives process death), read once by the opener's effect below.
 */
internal object NavResults {
    const val EXERCISE_PICKER = "result.exercisePicker"

    fun encode(result: ExercisePickerResult): String = Json.encodeToString(result)

    fun decode(value: String): ExercisePickerResult? = runCatching { Json.decodeFromString<ExercisePickerResult>(value) }
        .getOrNull()
}

/**
 * Delivers the exercise picker's result to the screen that opened it with `navigator.pickExercises(...)`.
 * Call it in that screen's composable (inside its NavHost destination); [onResult] runs once per pick, after
 * the picker is gone. Cancel delivers nothing.
 */
@Composable
fun ExercisePickerResultEffect(onResult: (ExercisePickerResult) -> Unit) {
    val handle = (LocalViewModelStoreOwner.current as? NavBackStackEntry)?.savedStateHandle ?: return
    val current by rememberUpdatedState(onResult)
    LaunchedEffect(handle) {
        handle.consume(NavResults.EXERCISE_PICKER) { value -> NavResults.decode(value)?.let(current) }
    }
}

private suspend fun SavedStateHandle.consume(key: String, onValue: (String) -> Unit) {
    getStateFlow<String?>(key, null).filterNotNull().collect { value ->
        remove<String>(key)
        onValue(value)
    }
}
