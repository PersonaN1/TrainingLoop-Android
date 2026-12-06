package io.github.personan1.trainingloop.ui.templates

import android.content.res.Resources
import android.icu.text.DisplayContext
import android.icu.text.RelativeDateTimeFormatter
import android.icu.util.ULocale
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.SetsSummary
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.core.TemplateExercise
import io.github.personan1.trainingloop.core.TemplateItem
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.core.estimatedMinutes
import io.github.personan1.trainingloop.core.exercises
import io.github.personan1.trainingloop.core.id
import io.github.personan1.trainingloop.core.isSuperset
import io.github.personan1.trainingloop.ui.common.TemplateFormat
import io.github.personan1.trainingloop.ui.common.locale
import io.github.personan1.trainingloop.ui.common.weightText
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID

// Texts of the Workouts tab (iOS TemplateParts.swift: TemplateFormat.footer, SetsSummary.cardText / previewText).

/** "4×8", "3×10–12", "3×45 s"; just "3" when no set has a value (DESIGN V5). */
fun SetsSummary.cardText(resources: Resources): String = when (val value = value) {
    is SetsSummary.Value.Reps -> "$count×${TemplateFormat.rangeText(value.range)}"
    is SetsSummary.Value.Seconds -> "$count×" + if (value.range.first == value.range.last) {
        resources.getString(R.string.common_seconds, value.range.first)
    } else {
        resources.getString(R.string.common_seconds_range, TemplateFormat.rangeText(value.range))
    }
    null -> "$count"
}

/** "4 sets · 6–8 reps · 60 kg" in the preview; "+" before added weight on a bodyweight exercise. */
fun SetsSummary.previewText(
    resources: Resources,
    sets: List<PlannedSet>,
    unit: WeightUnit,
    equipment: Equipment?,
): String {
    val parts = mutableListOf(TemplateFormat.sets(resources, count))
    when (val value = value) {
        is SetsSummary.Value.Reps -> parts += TemplateFormat.reps(resources, value.range)
        is SetsSummary.Value.Seconds -> parts += if (value.range.first == value.range.last) {
            TemplateFormat.duration(value.range.first)
        } else {
            "${TemplateFormat.duration(value.range.first)}–${TemplateFormat.duration(value.range.last)}"
        }
        null -> Unit
    }
    val weights = sets.mapNotNull { it.weightKg }
    val low = weights.minOrNull()
    val high = weights.maxOrNull()
    if (low != null && high != null) {
        val sign = if (equipment == Equipment.Bodyweight) "+" else ""
        parts += if (low == high) {
            sign + resources.weightText(low, unit)
        } else {
            sign + "${resources.weightText(low, unit)}–${resources.weightText(high, unit)}"
        }
    }
    return parts.joinToString(" · ")
}

object TemplateTexts {
    /** "~60 min · 3 days ago" or "~20 min · Not done yet" under a card (iOS `TemplateFormat.footer`). */
    fun footer(resources: Resources, definition: TemplateDefinition, lastPerformedAt: Instant?, now: Instant = Instant.now()): String {
        val parts = mutableListOf<String>()
        definition.estimatedMinutes?.let { parts += TemplateFormat.minutes(resources, it) }
        parts += if (lastPerformedAt != null) {
            relative(lastPerformedAt, now, resources.locale)
        } else {
            resources.getString(R.string.templates_not_done)
        }
        return parts.joinToString(" · ")
    }

    /**
     * Swift `formatted(.relative(presentation: .named))`: the largest whole unit that has passed, named where the
     * language has a name ("yesterday", "last week", "last month", "last year"), "now" under a minute, lower case
     * as it follows " · ".
     */
    internal fun relative(
        date: Instant,
        now: Instant,
        locale: Locale,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val formatter = RelativeDateTimeFormatter.getInstance(
            ULocale.forLocale(locale),
            null,
            RelativeDateTimeFormatter.Style.LONG,
            DisplayContext.CAPITALIZATION_FOR_MIDDLE_OF_SENTENCE,
        )
        val from = date.coerceAtMost(now).atZone(zone)
        val to = now.atZone(zone)
        val years = ChronoUnit.YEARS.between(from, to)
        val months = ChronoUnit.MONTHS.between(from, to)
        val days = ChronoUnit.DAYS.between(from, to)
        val hours = ChronoUnit.HOURS.between(from, to)
        val minutes = ChronoUnit.MINUTES.between(from, to)
        fun named(count: Long, unit: RelativeDateTimeFormatter.AbsoluteUnit, units: RelativeDateTimeFormatter.RelativeUnit) =
            if (count == 1L) {
                formatter.format(RelativeDateTimeFormatter.Direction.LAST, unit)
            } else {
                formatter.format(count.toDouble(), RelativeDateTimeFormatter.Direction.LAST, units)
            }
        return when {
            years > 0 -> named(years, RelativeDateTimeFormatter.AbsoluteUnit.YEAR, RelativeDateTimeFormatter.RelativeUnit.YEARS)
            months > 0 -> named(months, RelativeDateTimeFormatter.AbsoluteUnit.MONTH, RelativeDateTimeFormatter.RelativeUnit.MONTHS)
            days >= 7 -> named(days / 7, RelativeDateTimeFormatter.AbsoluteUnit.WEEK, RelativeDateTimeFormatter.RelativeUnit.WEEKS)
            days > 0 -> named(days, RelativeDateTimeFormatter.AbsoluteUnit.DAY, RelativeDateTimeFormatter.RelativeUnit.DAYS)
            hours > 0 -> formatter.format(hours.toDouble(), RelativeDateTimeFormatter.Direction.LAST, RelativeDateTimeFormatter.RelativeUnit.HOURS)
            minutes > 0 -> formatter.format(minutes.toDouble(), RelativeDateTimeFormatter.Direction.LAST, RelativeDateTimeFormatter.RelativeUnit.MINUTES)
            else -> formatter.format(RelativeDateTimeFormatter.Direction.PLAIN, RelativeDateTimeFormatter.AbsoluteUnit.NOW)
        }
    }

    /** The message under "Delete this template?" (iOS `templateDeleteMessage`, D26). */
    fun deleteMessage(resources: Resources, sessionCount: Int): String = if (sessionCount > 0) {
        resources.getQuantityString(R.plurals.templates_delete_message_sessions, sessionCount, sessionCount)
    } else {
        resources.getString(R.string.templates_delete_message)
    }
}

/** The exercises a template card shows: up to [CardGroups.MAX_ROWS], a superset possibly cut in the middle. */
data class CardGroups(val groups: List<Group>, val hiddenCount: Int) {
    data class Group(val id: UUID, val isSuperset: Boolean, val exercises: List<TemplateExercise>)

    companion object {
        const val MAX_ROWS = 6

        fun of(definition: TemplateDefinition, maxRows: Int = MAX_ROWS): CardGroups {
            var left = maxRows
            val groups = mutableListOf<Group>()
            for (item in definition.items) {
                if (left <= 0) break
                val shown = item.exercises.take(left)
                left -= shown.size
                groups += Group(item.id, item.isSuperset, shown)
            }
            return CardGroups(groups, (definition.exercises.size - maxRows).coerceAtLeast(0))
        }
    }
}

/**
 * One row of a flat exercise list (select mode) and where it sits in its superset (iOS `FlatExerciseRow`):
 * the stripe of each superset starts and ends with a gap, so neighbouring supersets don't read as one.
 */
data class FlatExerciseRow(
    val exercise: TemplateExercise,
    /** The superset holding the exercise; null for a plain one. */
    val supersetId: UUID?,
    val isFirst: Boolean,
    val isLast: Boolean,
) {
    companion object {
        fun rows(items: List<TemplateItem>): List<FlatExerciseRow> = items.flatMap { item ->
            val list = item.exercises
            val supersetId = if (item.isSuperset) item.id else null
            list.mapIndexed { index, exercise ->
                FlatExerciseRow(exercise, supersetId, isFirst = index == 0, isLast = index == list.lastIndex)
            }
        }
    }
}
