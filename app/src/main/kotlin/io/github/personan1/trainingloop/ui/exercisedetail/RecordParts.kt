package io.github.personan1.trainingloop.ui.exercisedetail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.ExerciseStats
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.ui.common.StatsFormat
import io.github.personan1.trainingloop.ui.common.secondsText
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.components.MinRowHeight
import io.github.personan1.trainingloop.ui.theme.RoundedFontFamily

/**
 * A record tile: what, the value, where it came from (DESIGN V7). The estimated 1RM tile opens its explanation:
 * the whole tile is the button (a bigger target than the ⓘ alone).
 */
@Composable
fun RecordTile(tile: RecordTileModel, modifier: Modifier = Modifier, onInfo: (() -> Unit)? = null) {
    val infoLabel = stringResource(R.string.detail_about_estimated_1rm)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .then(
                    if (onInfo != null) {
                        Modifier.clickable(onClickLabel = infoLabel, role = Role.Button, onClick = onInfo)
                    } else {
                        Modifier
                    },
                )
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(tile.title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (onInfo != null) {
                    Icon(
                        Icons.Outlined.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Text(
                tile.value,
                style = TextStyle(fontFamily = RoundedFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 25.sp, fontFeatureSettings = "tnum"),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                tile.caption,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** What the estimated 1RM is and why it's never a record (DESIGN V7; iOS `EstimatedMaxInfoView`). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EstimatedMaxInfoSheet(onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        SheetTitle(stringResource(R.string.detail_estimated_1rm), onDismiss)
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            for (text in listOf(
                R.string.detail_1rm_info_what,
                R.string.detail_1rm_info_formula,
                R.string.detail_1rm_info_forecast,
                R.string.detail_1rm_info_limit,
            )) {
                Text(stringResource(text), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/** "All Records": the best of each set time, shortest first (SPEC D27; iOS `TimeRecordsView`). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeRecordsSheet(times: List<ExerciseStats.TimeBest>, equipment: Equipment, unit: WeightUnit, onDismiss: () -> Unit) {
    val resources = uiResources()
    ModalBottomSheet(onDismissRequest = onDismiss) {
        SheetTitle(stringResource(R.string.detail_personal_records), onDismiss)
        val sorted = times.sortedBy { it.seconds }
        LazyColumn(modifier = Modifier.navigationBarsPadding()) {
            items(sorted, key = { it.seconds }) { time ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MinRowHeight)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(resources.secondsText(time.seconds), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            resources.getQuantityString(R.plurals.common_workouts, time.workoutCount, time.workoutCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        // The time is the row's title.
                        time.best.set?.let {
                            Text(
                                StatsFormat.repsValue(resources, it, equipment, unit),
                                style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                            )
                        }
                        Text(
                            StatsFormat.date(resources, time.best.date),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

/** A sheet's inline title with "Done" (iOS `.navigationBarTitleDisplayMode(.inline)` + confirmation action). */
@Composable
private fun SheetTitle(title: String, onDone: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        TextButton(onClick = onDone) { Text(stringResource(R.string.action_done)) }
    }
}
