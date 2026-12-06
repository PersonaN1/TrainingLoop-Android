package io.github.personan1.trainingloop.ui.calendar

import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.SetsSummary
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.core.estimatedMinutes
import io.github.personan1.trainingloop.ui.common.ExerciseLookup
import io.github.personan1.trainingloop.ui.common.appViewModel
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.components.ConfirmDialog
import io.github.personan1.trainingloop.ui.components.GroupedRow
import io.github.personan1.trainingloop.ui.components.MinRowHeight
import io.github.personan1.trainingloop.ui.components.TitledScreenScaffold
import io.github.personan1.trainingloop.ui.templates.cardText
import io.github.personan1.trainingloop.ui.templates.tabular
import java.util.UUID

/**
 * A session from the calendar (iOS `SessionView`, DESIGN V16): its name large, "from Coach · status" under it; date,
 * time and template change right here (moving is changing the date); the template's exercises read-only; delete
 * at the bottom; "Start" pinned below while it isn't done. [onClose] goes back (after Delete, or when it is gone).
 */
@Composable
fun SessionScreen(sessionId: UUID, onClose: () -> Unit) {
    val vm = appViewModel(key = "session-$sessionId") { c ->
        SessionViewModel(sessionId, ScheduleStore(c.database), c.sessions, c.exercises, dayChanges = c.dayClock.day)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val starter = rememberSessionStarter()
    LaunchedEffect(vm) { vm.closeEvents.collect { onClose() } }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }

    when (val current = state) {
        SessionUiState.Loading, SessionUiState.Gone -> Box(Modifier.fillMaxSize())
        is SessionUiState.Loaded -> SessionContent(
            state = current,
            vm = vm,
            onBack = onClose,
            onStart = { starter.start(current.session, current.title) },
        )
    }
}

@Composable
private fun SessionContent(state: SessionUiState.Loaded, vm: SessionViewModel, onBack: () -> Unit, onStart: () -> Unit) {
    val resources = uiResources()
    val session = state.session
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }
    var confirmingFollowing by rememberSaveable { mutableStateOf(false) }
    // Typed here and written through; the stored name would move the cursor on every round trip.
    var name by rememberSaveable(session.id) { mutableStateOf(session.name) }
    // A read-only field (template deleted) shows the stored name: deleting the template elsewhere writes its last
    // name into the session (keepNames), as iOS reads `session.name` directly.
    LaunchedEffect(session.name, state.nameEditable) { if (!state.nameEditable) name = session.name }

    TitledScreenScaffold(
        title = CalendarFormat.day(resources, session.day),
        onBack = onBack,
        bottomBar = { if (!state.status.isDone) StartBar(onStart) },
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
            item(key = "title") { TitleBlock(state) }
            item(key = "date") {
                Column(Modifier.padding(top = 16.dp)) {
                    GroupedRow(first = true, last = false) { DateRow(session.day, vm::setDay) }
                }
            }
            item(key = "time") {
                GroupedRow(first = false, last = false) {
                    SwitchRow(stringResource(R.string.calendar_time), session.minuteOfDay != null, vm::setHasTime)
                }
            }
            session.minuteOfDay?.let { minute ->
                item(key = "start-time") { GroupedRow(first = false, last = false) { TimeRow(minute, vm::setMinute) } }
            }
            item(key = "template") {
                GroupedRow(first = false, last = !state.showsName) {
                    TemplateRow(session.templateID, state.templates) { id ->
                        // The field shows the name the session keeps.
                        val keep = state.templates.firstOrNull { it.id == session.templateID }?.name
                        val chosen = state.templates.firstOrNull { it.id == id }?.name
                        name = chosen ?: keep ?: name
                        vm.setTemplate(id)
                    }
                }
            }
            if (state.showsName) {
                item(key = "name") {
                    GroupedRow(first = false, last = true) {
                        NameField(
                            value = if (state.nameEditable) name else session.name,
                            onChange = {
                                name = it.take(io.github.personan1.trainingloop.core.Limits.maxNameLength)
                                vm.setName(name)
                            },
                            enabled = state.nameEditable,
                        )
                    }
                }
            }
            if (state.templateMissing) {
                item(key = "deleted-footer") { SectionFooter(stringResource(R.string.calendar_template_deleted_footer)) }
            }
            state.template?.let { template -> composition(template.definition, state.lookup) }
            item(key = "delete") {
                Column(Modifier.padding(top = 20.dp)) {
                    GroupedRow(first = true, last = state.following.isEmpty()) {
                        DestructiveRow(stringResource(R.string.calendar_delete_session)) { confirmingDelete = true }
                    }
                    if (state.following.isNotEmpty()) {
                        GroupedRow(first = false, last = true) {
                            DestructiveRow(stringResource(R.string.calendar_delete_following)) { confirmingFollowing = true }
                        }
                    }
                }
            }
        }
    }

    if (confirmingDelete) {
        ConfirmDialog(
            title = stringResource(R.string.calendar_delete_title),
            text = stringResource(R.string.calendar_delete_message),
            confirmText = stringResource(R.string.action_delete),
            onConfirm = {
                confirmingDelete = false
                vm.delete(withFollowing = false)
            },
            onDismiss = { confirmingDelete = false },
        )
    }
    if (confirmingFollowing) {
        val count = state.following.size + 1
        ConfirmDialog(
            title = resources.getQuantityString(R.plurals.calendar_delete_count, count, count),
            text = stringResource(
                R.string.calendar_delete_following_message,
                CalendarFormat.weekdayName(resources, session.day),
            ),
            confirmText = stringResource(R.string.action_delete),
            onConfirm = {
                confirmingFollowing = false
                vm.delete(withFollowing = true)
            },
            onDismiss = { confirmingFollowing = false },
        )
    }
}

/** The name large, "from Coach · status" with the status icon under it. */
@Composable
private fun TitleBlock(state: SessionUiState.Loaded) {
    val resources = uiResources()
    val session = state.session
    val subtitle = buildList {
        session.coachName?.takeIf { it.isNotEmpty() }?.let { add(resources.getString(R.string.calendar_from, it)) }
        add(
            CalendarFormat.status(resources, state.status, state.workoutDay)
                ?: resources.getString(R.string.calendar_status_planned),
        )
    }.joinToString(" · ")
    Column(Modifier.padding(horizontal = 4.dp).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            state.title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() },
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SessionStatusIcon(state.status, size = 18.dp)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** "Exercises · ~N min": the template's exercises, read-only, as on the template preview. */
private fun LazyListScope.composition(definition: TemplateDefinition, lookup: ExerciseLookup) {
    val exercises = definition.exercises
    item(key = "composition-header") {
        val minutes = definition.estimatedMinutes
        SectionHeader(
            if (minutes != null) {
                stringResource(R.string.calendar_exercises_minutes, minutes)
            } else {
                stringResource(R.string.calendar_exercises)
            },
        )
    }
    itemsIndexed(exercises, key = { _, it -> "e-${it.id}" }) { index, exercise ->
        val resources = uiResources()
        GroupedRow(first = index == 0, last = index == exercises.lastIndex) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MinRowHeight)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    lookup.name(exercise.exerciseID, resources),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    SetsSummary(exercise.sets).cardText(resources),
                    style = MaterialTheme.typography.bodyLarge.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    if (exercises.isEmpty()) {
        item(key = "no-exercises") {
            GroupedRow(first = true, last = true) {
                Text(
                    stringResource(R.string.calendar_no_exercises),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().heightIn(min = MinRowHeight).padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun DestructiveRow(text: String, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = MinRowHeight)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

/** "Start" pinned at the bottom, as on the template preview. */
@Composable
private fun StartBar(onStart: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Button(
            onClick = onStart,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(16.dp)
                .heightIn(min = 48.dp),
        ) {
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
