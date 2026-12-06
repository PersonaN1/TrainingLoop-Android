package io.github.personan1.trainingloop.ui.templates

import android.content.Context
import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.SetsSummary
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.core.TemplateExercise
import io.github.personan1.trainingloop.core.TemplateItem
import io.github.personan1.trainingloop.core.TextExport
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.tips.Tip
import io.github.personan1.trainingloop.ui.common.ExerciseLookup
import io.github.personan1.trainingloop.ui.common.TextShare
import io.github.personan1.trainingloop.ui.common.TemplateFormat
import io.github.personan1.trainingloop.ui.common.appViewModel
import io.github.personan1.trainingloop.ui.common.locale
import io.github.personan1.trainingloop.ui.common.rememberWorkoutStarter
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.components.ConfirmDialog
import io.github.personan1.trainingloop.ui.components.GroupedRow
import io.github.personan1.trainingloop.ui.components.MinRowHeight
import io.github.personan1.trainingloop.ui.components.TitledScreenScaffold
import io.github.personan1.trainingloop.ui.exercises.BothSidesBadge
import io.github.personan1.trainingloop.ui.navigation.AppNavigator
import io.github.personan1.trainingloop.ui.tips.TipPopup
import io.github.personan1.trainingloop.ui.tips.rememberTips
import java.util.UUID

/** A template read-only (iOS `TemplatePreviewView`, DESIGN V6): ✎ and ⋯ on top, "Start" pinned at the bottom. */
@Composable
fun TemplatePreviewScreen(templateId: UUID, navigator: AppNavigator) {
    val viewModel = appViewModel(key = templateId.toString()) { c ->
        TemplatePreviewViewModel(templateId, c.templates, c.exercises, c.settings.values)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val starter = rememberWorkoutStarter()
    LaunchedEffect(viewModel) { viewModel.closeEvents.collect { navigator.back() } }
    // iOS TemplateActionsTip.openedTemplate; StartTip is a popup on Start, done once the workout starts here.
    val tips = rememberTips()
    LaunchedEffect(Unit) { tips.openedTemplate() }

    when (val current = state) {
        TemplatePreviewState.Loading -> Box(Modifier.fillMaxSize())
        is TemplatePreviewState.Loaded -> PreviewContent(
            state = current,
            onBack = navigator::back,
            onEdit = { navigator.editTemplate(templateId) },
            onDuplicate = viewModel::duplicate,
            onDelete = viewModel::requestDelete,
            startTip = tips.visible(Tip.Start),
            onCloseStartTip = { tips.dismiss(Tip.Start) },
            onStart = {
                tips.dismiss(Tip.Start)
                starter.startTemplate(templateId)
            },
        )
    }

    (state as? TemplatePreviewState.Loaded)?.let { loaded ->
        loaded.pendingDelete?.let { pending ->
            ConfirmDialog(
                title = stringResource(R.string.templates_delete_title),
                text = TemplateTexts.deleteMessage(uiResources(), pending.sessionCount),
                confirmText = stringResource(R.string.action_delete),
                onConfirm = viewModel::confirmDelete,
                onDismiss = viewModel::cancelDelete,
            )
        }
        if (loaded.limitReached) TemplateLimitDialog(onDismiss = viewModel::dismissLimit)
    }
}

@Composable
private fun PreviewContent(
    state: TemplatePreviewState.Loaded,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    startTip: Tip?,
    onCloseStartTip: () -> Unit,
    onStart: () -> Unit,
) {
    val template = state.template
    val definition = template.definition
    val resources = uiResources()
    val context = LocalContext.current
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    TitledScreenScaffold(
        title = template.name,
        onBack = onBack,
        actions = {
            IconButton(onClick = onEdit) {
                Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.action_edit))
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.templates_more))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_duplicate)) },
                        onClick = { menuOpen = false; onDuplicate() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.templates_share)) },
                        onClick = {
                            menuOpen = false
                            shareText(context, templateText(resources, template.name, definition, state.lookup, state.unit))
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) },
                        onClick = { menuOpen = false; onDelete() },
                    )
                }
            }
        },
        bottomBar = { StartBar(startTip, onCloseStartTip, onStart) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
        ) {
            item(key = "summary") { SectionCaption(TemplateFormat.summary(resources, definition), Modifier.padding(top = 0.dp)) }
            for (item in definition.items) previewSection(item, state.lookup, state.unit)
        }
    }
}

private fun LazyListScope.previewSection(item: TemplateItem, lookup: ExerciseLookup, unit: WeightUnit) {
    when (item) {
        is TemplateItem.Exercise -> {
            item(key = "space-${item.exercise.id}") { Box(Modifier.padding(top = 20.dp)) }
            item(key = item.exercise.id) {
                GroupedRow(first = true, last = false) { ExerciseRow(item.exercise, lookup, unit, stripe = false) }
            }
            item(key = "rest-${item.exercise.id}") {
                GroupedRow(first = false, last = true) {
                    ValueRow(stringResource(R.string.templates_rest), TemplateFormat.duration(item.exercise.restSeconds), stripe = false)
                }
            }
        }
        is TemplateItem.Superset -> {
            val superset = item.superset
            val rounds = superset.exercises.maxOfOrNull { it.sets.size } ?: 0
            item(key = "header-${superset.id}") {
                SectionCaption(pluralStringResource(R.plurals.templates_superset_rounds, rounds, rounds))
            }
            itemsIndexed(superset.exercises, key = { _, exercise -> exercise.id }) { index, exercise ->
                GroupedRow(first = index == 0, last = false) { ExerciseRow(exercise, lookup, unit, stripe = true) }
            }
            item(key = "within-${superset.id}") {
                GroupedRow(first = false, last = false) {
                    ValueRow(stringResource(R.string.templates_rest_within), TemplateFormat.duration(superset.restWithinSeconds), stripe = true)
                }
            }
            item(key = "after-${superset.id}") {
                GroupedRow(first = false, last = true) {
                    ValueRow(stringResource(R.string.templates_rest_after), TemplateFormat.duration(superset.restAfterSeconds), stripe = true)
                }
            }
        }
    }
}

@Composable
private fun ExerciseRow(item: TemplateExercise, lookup: ExerciseLookup, unit: WeightUnit, stripe: Boolean) {
    val resources = uiResources()
    val exercise = lookup[item.exerciseID]
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .stripeIf(stripe)
            .heightIn(min = MinRowHeight)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(lookup.name(item.exerciseID, resources), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (exercise?.bySide == true) BothSidesBadge()
        }
        Text(
            SetsSummary(item.sets).previewText(resources, item.sets, unit, exercise?.equipment),
            style = MaterialTheme.typography.bodyMedium.tabular(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** iOS `LabeledContent`: a title with its value on the right. */
@Composable
internal fun ValueRow(title: String, value: String, stripe: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .stripeIf(stripe)
            .heightIn(min = MinRowHeight)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyLarge.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun Modifier.stripeIf(stripe: Boolean, isFirst: Boolean = false, isLast: Boolean = false): Modifier =
    if (stripe) supersetStripe(MaterialTheme.colorScheme.primary, isFirst, isLast) else this

@Composable
private fun StartBar(tip: Tip?, onCloseTip: () -> Unit, onStart: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Box(modifier = Modifier.navigationBarsPadding().padding(16.dp)) {
            // iOS `.popoverTip(startTip, arrowEdge: .bottom)`: the popup above the button, pointing down at it.
            TipPopup(tip = tip, onDismiss = onCloseTip, below = false) {
                Button(onClick = onStart, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Text(
                        stringResource(R.string.action_start),
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 8.dp),
                        color = Color.Unspecified,
                    )
                }
            }
        }
    }
}

/** The template as plain text for a messenger (SPEC D12; iOS `TextExport.template`). */
internal fun templateText(
    resources: Resources,
    name: String,
    definition: TemplateDefinition,
    lookup: ExerciseLookup,
    unit: WeightUnit,
): String = TextExport(unit = unit, locale = resources.locale) { id ->
    TextExport.ExerciseInfo(
        name = lookup.name(id, resources),
        addsWeight = lookup[id]?.equipment == Equipment.Bodyweight,
    )
}.template(name, definition)

/** The system share sheet with [text] (iOS `ShareLink`); long texts go as a file, see [TextShare]. */
internal fun shareText(context: Context, text: String) = TextShare.share(context, text)
