package io.github.personan1.trainingloop.ui.tips

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RichTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.tips.Tip
import io.github.personan1.trainingloop.ui.components.TrainingLoopCard

/** A tip in a list (iOS `TipView(...).tipRow()`): accent icon, title, text and a close button. */
@Composable
fun TipCard(tip: Tip, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val content = tip.content
    TrainingLoopCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            content.icon?.let { icon ->
                Icon(
                    icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 12.dp).size(24.dp),
                )
            }
            Column(modifier = Modifier.weight(1f).padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(content.title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    stringResource(content.text),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onClose) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = stringResource(R.string.exercises_tip_close),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/**
 * A rich tooltip next to [anchor] (iOS `popoverTip`), open while [tip] is non-null. Tapping outside it closes the
 * tip for good, as a popover tip does on iOS. [below] places it under the anchor (iOS `arrowEdge: .top`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TipPopup(tip: Tip?, onDismiss: () -> Unit, below: Boolean = true, anchor: @Composable () -> Unit) {
    val state = rememberTooltipState(isPersistent = true)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(tip) {
        if (tip == null) {
            state.dismiss()
        } else {
            // Returns when the tooltip is closed from outside; a change of `tip` cancels it instead.
            state.show()
            currentOnDismiss()
        }
    }
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
            if (below) TooltipAnchorPosition.Below else TooltipAnchorPosition.Above,
        ),
        tooltip = {
            val content = (tip ?: return@TooltipBox).content
            RichTooltip(
                title = { Text(stringResource(content.title)) },
                caretShape = TooltipDefaults.caretShape(),
            ) {
                Text(stringResource(content.text))
            }
        },
        state = state,
        enableUserInput = false,
        content = anchor,
    )
}
