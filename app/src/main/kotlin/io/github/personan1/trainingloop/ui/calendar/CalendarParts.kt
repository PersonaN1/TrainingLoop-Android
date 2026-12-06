package io.github.personan1.trainingloop.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.DayMark
import io.github.personan1.trainingloop.core.SessionStatus
import io.github.personan1.trainingloop.data.SessionEntity
import io.github.personan1.trainingloop.data.WorkoutEntity
import io.github.personan1.trainingloop.data.device
import io.github.personan1.trainingloop.ui.LocalAppContainer
import io.github.personan1.trainingloop.ui.common.integerText
import io.github.personan1.trainingloop.ui.common.rememberWorkoutStarter
import io.github.personan1.trainingloop.ui.common.uiResources
import io.github.personan1.trainingloop.ui.components.MinRowHeight
import io.github.personan1.trainingloop.ui.history.HistoryFormat
import io.github.personan1.trainingloop.ui.templates.tabular
import io.github.personan1.trainingloop.workout.StartRequest
import java.util.UUID

// Pieces shared by the Calendar tab, the session screen and the week on Workouts (iOS CalendarParts.swift,
// SPEC D26, DESIGN V16).

/** Colors of the schedule (iOS `Color.planDone`, `.planPartial`, `.planMissed`); the planned ring is the accent. */
object PlanColors {
    /** Green as rest, a little lighter in the dark for text. */
    val done: Color @Composable get() = pick(Color(0xFF1E8E52), Color(0xFF34C26E))

    /** Amber: moved, or a day done in part. */
    val partial: Color @Composable get() = pick(Color(0xFFC98000), Color(0xFFFFB340))

    /** Muted red: missed. Not coral, which means a record (V7). */
    val missed: Color @Composable get() = pick(Color(0xFFC9544B), Color(0xFFEC786F))

    @Composable
    private fun pick(light: Color, dark: Color): Color = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) dark else light

    @Composable
    fun of(status: SessionStatus): Color = when (status) {
        SessionStatus.Planned -> MaterialTheme.colorScheme.primary
        SessionStatus.Conducted -> done
        SessionStatus.Moved -> partial
        SessionStatus.Missed -> missed
    }
}

/** The one dot of a day (DESIGN V16): a ring while something is planned, else green, amber or red. */
@Composable
fun DayDot(mark: DayMark?, modifier: Modifier = Modifier, size: Dp = 6.dp) {
    val shape = Modifier.size(size).clip(CircleShape)
    Box(
        modifier.then(
            when (mark) {
                DayMark.Planned -> Modifier.size(size).border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape)
                DayMark.Done -> shape.background(PlanColors.done)
                DayMark.Partial -> shape.background(PlanColors.partial)
                DayMark.Missed -> shape.background(PlanColors.missed)
                null -> Modifier.size(size)
            },
        ),
    )
}

/**
 * A day number with its dot below; used by the month and by the week on Workouts (iOS `DayCell`). The selected day
 * sits in a filled circle: the accent for today, else the text color. [actions] are extra TalkBack actions.
 */
@Composable
fun DayCell(
    day: CalendarDay,
    isSelected: Boolean,
    isToday: Boolean,
    mark: DayMark?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    calendar: CoreCalendar = CoreCalendar.device(),
    actions: List<CustomAccessibilityAction> = emptyList(),
) {
    val resources = uiResources()
    val description = CalendarFormat.dayDescription(resources, day, mark, calendar)
    val onSurface = MaterialTheme.colorScheme.onSurface
    val accent = MaterialTheme.colorScheme.primary
    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 44.dp)
            .padding(vertical = 2.dp)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                selected = isSelected
                if (actions.isNotEmpty()) customActions = actions
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .then(
                    if (isSelected) {
                        Modifier.background(if (isToday) accent else onSurface.copy(alpha = 0.75f), CircleShape)
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                resources.integerText(day.day),
                style = MaterialTheme.typography.bodyMedium.tabular(),
                fontWeight = if (isToday || isSelected) FontWeight.SemiBold else FontWeight.Normal,
                // On the filled circle the number takes the background color, so it stays readable in dark mode too.
                color = when {
                    isSelected && isToday -> Color.White
                    isSelected -> MaterialTheme.colorScheme.background
                    isToday -> accent
                    else -> onSurface
                },
            )
        }
        DayDot(mark)
    }
}

/** Ring, ✓, → or ✕ at the start of a session row. */
@Composable
fun SessionStatusIcon(status: SessionStatus, size: Dp = 24.dp) {
    val icon = when (status) {
        SessionStatus.Planned -> Icons.Outlined.RadioButtonUnchecked
        SessionStatus.Conducted -> Icons.Default.CheckCircle
        SessionStatus.Moved -> Icons.AutoMirrored.Filled.ArrowForward
        SessionStatus.Missed -> Icons.Filled.Cancel // "xmark.circle.fill"
    }
    val color = PlanColors.of(status)
    if (status == SessionStatus.Moved) {
        // "arrow.right.circle.fill": a white arrow in an amber circle.
        Box(Modifier.size(size).background(color, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.65f))
        }
    } else {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(size))
    }
}

/** "from Coach · 18:00 · no template · status" under a session's name in a day list (iOS `SessionRow.subtitle`). */
@Composable
fun sessionRowSubtitle(session: SessionEntity, snapshot: ScheduleSnapshot): String {
    val resources = uiResources()
    val status = snapshot.status(session)
    val is24Hour = is24HourClock()
    return buildList {
        session.coachName?.takeIf { it.isNotEmpty() }?.let { add(resources.getString(R.string.calendar_from, it)) }
        session.minuteOfDay?.let { add(CalendarFormat.time(resources, it, is24Hour)) }
        if (session.templateID == null) {
            add(resources.getString(R.string.calendar_no_template_detail))
        } else if (snapshot.template(session) == null) {
            add(resources.getString(R.string.calendar_template_deleted_detail))
        }
        CalendarFormat.status(resources, status, snapshot.workoutDay(session), snapshot.calendar)?.let(::add)
    }.joinToString(" · ")
}

/** A session in a day list: status, name, details, ▶ while not done (iOS `SessionRow`). */
@Composable
fun SessionRow(session: SessionEntity, snapshot: ScheduleSnapshot, onOpen: () -> Unit, onStart: () -> Unit) {
    val status = snapshot.status(session)
    val title = snapshot.title(session)
    val details = sessionRowSubtitle(session, snapshot)
    val startLabel = stringResource(R.string.action_start)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onOpen)
            .heightIn(min = MinRowHeight)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) {
                if (!status.isDone) {
                    customActions = listOf(
                        CustomAccessibilityAction(startLabel) {
                            onStart()
                            true
                        },
                    )
                }
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SessionStatusIcon(status)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (details.isNotEmpty()) {
                Text(
                    details,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!status.isDone) {
            FilledIconButton(
                onClick = onStart,
                modifier = Modifier.size(36.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary),
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = startLabel, tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** A workout of the day that isn't one of its sessions: a gray clock, "Workout without a session · 24 min". */
@Composable
fun DayWorkoutRow(workout: WorkoutEntity, snapshot: ScheduleSnapshot, onOpen: () -> Unit) {
    val resources = uiResources()
    val kind = stringResource(
        if (snapshot.countsForExistingSession(workout)) R.string.calendar_moved_session else R.string.calendar_workout_without_session,
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onOpen)
            .heightIn(min = MinRowHeight)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            Icons.Default.Schedule,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                workout.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "$kind · ${HistoryFormat.duration(resources, workout.durationSeconds)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** ⓘ next to the month: what each dot means (iOS `CalendarLegendView`, DESIGN V16). */
@Composable
fun CalendarLegendContent(modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        LegendRow(DayMark.Done, stringResource(R.string.calendar_legend_done))
        LegendRow(DayMark.Partial, stringResource(R.string.calendar_legend_partial))
        LegendRow(DayMark.Missed, stringResource(R.string.calendar_legend_missed))
        LegendRow(DayMark.Planned, stringResource(R.string.calendar_legend_planned))
    }
}

@Composable
private fun LegendRow(mark: DayMark, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        DayDot(mark, size = 12.dp)
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    }
}

/** A section caption above a group of rows ("Wednesday, 14 October", "Repeat"). */
@Composable
internal fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp).semantics { heading() },
    )
}

/** Gray text under a group of rows. */
@Composable
internal fun SectionFooter(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 6.dp),
    )
}

/** Whether "Start" asks "Move to today?" first: a session on another day, while no workout runs (SPEC D26). */
fun needsMoveConfirmation(day: CalendarDay, today: CalendarDay, workoutRunning: Boolean): Boolean =
    day != today && !workoutRunning

/**
 * "Start" from a list or a session screen (iOS `sessionStart`): on another day it first asks to move the session.
 * A running workout just opens: it isn't replaced. Get it with [rememberSessionStarter], once per screen.
 */
@Stable
class SessionStarter internal constructor(private val request: (SessionEntity, String) -> Unit) {
    /** Starts [session], shown as [title] in the question. */
    fun start(session: SessionEntity, title: String) = request(session, title)
}

@Composable
fun rememberSessionStarter(): SessionStarter {
    val container = LocalAppContainer.current
    val starter = rememberWorkoutStarter()
    val resources = uiResources()
    // id, title and day key of the session waiting for "Move to today?".
    var pending by rememberSaveable { mutableStateOf<List<String>?>(null) }
    val sessionStarter = SessionStarter { session, title ->
        val running = container.workout.state.value.isRunning
        if (needsMoveConfirmation(session.day, container.sessions.today(), running)) {
            pending = listOf(session.id.toString(), title, session.dayKey.toString())
        } else {
            starter.start(StartRequest.Session(session.id))
        }
    }
    pending?.let { (id, title, dayKey) ->
        val day = CalendarDay(dayKey.toInt())
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.calendar_move_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.calendar_move_message,
                        title,
                        CalendarFormat.unbroken(CalendarFormat.day(resources, day)),
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    starter.start(StartRequest.Session(UUID.fromString(id)))
                }) { Text(stringResource(R.string.action_start)) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    return sessionStarter
}

/** Space between groups of rows. */
@Composable
internal fun GroupSpacer() = Spacer(Modifier.heightIn(min = 20.dp))
