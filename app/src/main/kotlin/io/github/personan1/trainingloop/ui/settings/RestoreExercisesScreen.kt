package io.github.personan1.trainingloop.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.personan1.trainingloop.ui.common.appViewModel
import io.github.personan1.trainingloop.ui.components.MinRowHeight
import io.github.personan1.trainingloop.ui.components.TitledScreenScaffold
import io.github.personan1.trainingloop.ui.components.TrainingLoopCard

/**
 * Settings → Hidden Exercises or Archive (iOS `HiddenExercisesView`, `ArchivedExercisesView`): the exercises by
 * name, each with Show / Restore, which returns it to the catalog at once.
 */
@Composable
fun RestoreExercisesScreen(kind: RestoreKind, onBack: () -> Unit) {
    val viewModel = appViewModel(key = kind.name) { RestoreExercisesViewModel(kind, it.exercises) }
    val rows by viewModel.rows.collectAsStateWithLifecycle()
    TitledScreenScaffold(title = stringResource(kind.title), onBack = onBack) { padding ->
        val list = rows ?: return@TitledScreenScaffold
        Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            if (list.isEmpty()) {
                EmptyList(stringResource(kind.emptyText), Modifier.align(Alignment.Center))
            } else {
                val action = stringResource(kind.action)
                LazyColumn(modifier = Modifier.widthIn(max = 600.dp).padding(horizontal = 16.dp, vertical = 8.dp)) {
                    item {
                        TrainingLoopCard {
                            list.forEachIndexed { index, row ->
                                if (index > 0) RowDivider()
                                RestoreRowView(row, action, onRestore = { viewModel.restore(row.id) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RestoreRowView(row: RestoreRow, action: String, onRestore: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MinRowHeight)
            .padding(start = 16.dp, end = 4.dp)
            // TalkBack reads the name once and offers the action on the row, as the iOS list row does.
            .semantics(mergeDescendants = true) {
                customActions = listOf(CustomAccessibilityAction(action) { onRestore(); true })
            },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(row.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = onRestore) { Text(action) }
    }
}

/** iOS `ContentUnavailableView(emptyText, systemImage: "tray")`. */
@Composable
private fun EmptyList(text: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(32.dp).semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            Icons.Outlined.Inbox,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(48.dp),
        )
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
    }
}
