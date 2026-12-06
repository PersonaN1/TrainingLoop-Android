package io.github.personan1.trainingloop.ui.common

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.Limits

/**
 * Shown when adding a custom exercise is refused at the limit (SPEC D8, D15; iOS `exerciseLimitAlert`).
 * The catalog, the picker and the exercise screen ("Duplicate") show it.
 */
@Composable
fun ExerciseLimitDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.common_exercise_limit_title)) },
        text = { Text(stringResource(R.string.common_exercise_limit_message, Limits.maxCustomExercises)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) } },
    )
}
