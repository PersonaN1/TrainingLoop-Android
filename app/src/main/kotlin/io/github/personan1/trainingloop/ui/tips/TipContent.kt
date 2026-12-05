package io.github.personan1.trainingloop.ui.tips

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.tips.Tip

/** What a tip shows. Popups next to a control have no icon. */
internal class TipContent(
    @param:StringRes val title: Int,
    @param:StringRes val text: Int,
    val icon: ImageVector?,
)

internal val Tip.content: TipContent
    get() = when (this) {
        Tip.ExerciseStats -> TipContent(
            R.string.exercises_tip_stats_title,
            R.string.exercises_tip_stats_text,
            Icons.AutoMirrored.Filled.ShowChart,
        )
        Tip.MergeExercises -> TipContent(R.string.exercises_tip_merge_title, R.string.exercises_tip_merge_text, null)
        Tip.ExerciseTypes -> TipContent(R.string.exercises_tip_types_title, R.string.exercises_tip_types_text, null)
    }
