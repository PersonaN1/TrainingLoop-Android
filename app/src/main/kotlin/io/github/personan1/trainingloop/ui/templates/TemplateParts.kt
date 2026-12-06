package io.github.personan1.trainingloop.ui.templates

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.ui.common.TemplateFormat
import io.github.personan1.trainingloop.ui.common.integerText
import io.github.personan1.trainingloop.ui.common.repsInTimeText
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.common.weightText

/** Monospaced digits (Swift `.monospacedDigit()`), so columns of numbers line up. */
fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

private val StripeWidth = 4.dp
private val StripeGap = 6.dp
private val StripeRadius = 2.dp

/**
 * The sea-blue stripe on the left of a superset's rows (iOS `SupersetRowBackground`, DESIGN V4, V5).
 * In flat lists (select mode) the first and last rows of each superset pass [isFirst] / [isLast] to start and
 * end it with a gap, so neighbouring supersets don't read as one stripe.
 */
fun Modifier.supersetStripe(color: Color, isFirst: Boolean = false, isLast: Boolean = false): Modifier =
    drawWithContent {
        drawContent()
        val top = if (isFirst) StripeGap.toPx() else 0f
        val bottom = size.height - if (isLast) StripeGap.toPx() else 0f
        val radius = if (isFirst || isLast) StripeRadius.toPx() else 0f
        drawRoundRect(
            color = color,
            topLeft = Offset(0f, top),
            size = Size(StripeWidth.toPx(), (bottom - top).coerceAtLeast(0f)),
            cornerRadius = CornerRadius(radius, radius),
        )
    }

/** ▶ on a card: a 32 dp teal circle in a 48 dp touch target (DESIGN V5). */
@Composable
fun TemplatePlayButton(name: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.templates_start_named, name)
    IconButton(onClick = onClick, modifier = modifier.size(48.dp).semantics { contentDescription = description }) {
        Icon(
            Icons.Default.PlayArrow,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(32.dp).background(MaterialTheme.colorScheme.primary, CircleShape).padding(6.dp),
        )
    }
}

/**
 * "1 · 8 reps · 60 kg" (iOS `SetLine`); an empty weight reads "last time's weight" in gray when there is one
 * (DESIGN V6). A split set has a line for each side, L and R (D23).
 */
@Composable
fun SetLine(
    number: Int,
    set: PlannedSet,
    weighted: Boolean,
    lastWeightKnown: Boolean,
    unit: WeightUnit,
    modifier: Modifier = Modifier,
) {
    val resources = uiResources()
    val style = MaterialTheme.typography.bodyLarge.tabular()
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            resources.integerText(number),
            style = style,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 20.dp),
        )
        if (set.isSplit) {
            val sides = set.sides
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SideLine(sides[0], stringResource(R.string.templates_side_l), weighted, lastWeightKnown, unit, style)
                SideLine(sides[1], stringResource(R.string.templates_side_r), weighted, lastWeightKnown, unit, style)
            }
        } else {
            SideLine(set, null, weighted, lastWeightKnown, unit, style, Modifier.weight(1f))
        }
    }
}

@Composable
private fun SideLine(
    set: PlannedSet,
    side: String?,
    weighted: Boolean,
    lastWeightKnown: Boolean,
    unit: WeightUnit,
    style: TextStyle,
    modifier: Modifier = Modifier,
) {
    val resources = uiResources()
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (side != null) {
            Text(
                side,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Text(valueText(resources, set), style = style)
        Spacer(Modifier.weight(1f))
        if (weighted) {
            val weight = set.weightKg
            if (weight != null) {
                Text(resources.weightText(weight, unit), style = style)
            } else if (lastWeightKnown) {
                Text(
                    stringResource(R.string.templates_last_weight),
                    style = style,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** "8 reps", "25 reps in 60 s" (D27), "0:45". */
private fun valueText(resources: android.content.res.Resources, set: PlannedSet): String {
    val reps = set.reps
    val seconds = set.seconds
    return when {
        reps != null && seconds != null -> resources.repsInTimeText(TemplateFormat.reps(resources, reps..reps), seconds)
        reps != null -> TemplateFormat.reps(resources, reps..reps)
        seconds != null -> TemplateFormat.duration(seconds)
        else -> ""
    }
}

/** Gray section caption above a card of rows. */
@Composable
fun SectionCaption(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall.tabular(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp),
    )
}

/** Hidden from screen readers: the row it belongs to says it. */
fun Modifier.decorative(): Modifier = clearAndSetSemantics {}
