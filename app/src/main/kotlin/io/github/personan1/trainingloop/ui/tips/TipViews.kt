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
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.tips.Tip
import io.github.personan1.trainingloop.ui.components.TrainingLoopCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive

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
 * Several tips in one list section, in order (iOS consecutive `TipView`s in a `Section`), each with its own close
 * button reporting to [onClose].
 */
@Composable
fun TipCards(tips: List<Tip>, onClose: (Tip) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (tip in tips) {
            key(tip) { TipCard(tip, onClose = { onClose(tip) }) }
        }
    }
}

/**
 * The week strip tip (iOS `WeekToggleTip`, SPEC D26) on its own, for a screen that wants it outside
 * [TipCards]: shows while the tip is eligible (after the Workouts intro). The Workouts tab already lists it with
 * the other template tips, as on iOS; use this only instead of that, never besides it.
 */
@Composable
fun WeekToggleTipCard(modifier: Modifier = Modifier) {
    val tips = rememberTips()
    tips.visible(Tip.WeekToggle)?.let { tip -> TipCard(tip, onClose = { tips.dismiss(tip) }, modifier = modifier) }
}

/**
 * A rich tooltip next to [anchor] (iOS `popoverTip`), open while [tip] is non-null. Its ✕, or tapping outside it,
 * closes the tip for good, as on iOS. [below] places it under the anchor (iOS `arrowEdge: .top`).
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
            // A persistent tooltip closed from outside or by ✕ ends `show()` with a CancellationException while this
            // effect is still active; a change of `tip` or leaving the screen cancels the effect itself instead.
            try {
                state.show()
            } catch (e: CancellationException) {
                if (!isActive) throw e
            }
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
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(content.title),
                            modifier = Modifier.weight(1f).semantics { heading() },
                        )
                        // TalkBack can't tap outside the popup: the ✕ of the iOS popover tip.
                        IconButton(onClick = state::dismiss, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = stringResource(R.string.exercises_tip_close),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                },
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
