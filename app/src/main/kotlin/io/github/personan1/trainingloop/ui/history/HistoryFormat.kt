package io.github.personan1.trainingloop.ui.history

import android.content.res.Resources
import android.icu.text.DateIntervalFormat
import android.icu.text.MeasureFormat
import android.icu.util.DateInterval as IcuDateInterval
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.icu.util.TimeZone as IcuTimeZone
import android.icu.util.ULocale
import android.text.format.DateFormat
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.DateInterval
import io.github.personan1.trainingloop.core.SummaryPeriod
import io.github.personan1.trainingloop.core.TemplateDefinition
import io.github.personan1.trainingloop.core.setCount
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.data.device
import io.github.personan1.trainingloop.ui.common.locale
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Texts of the history list, a workout record, the export and the summary (iOS `HistoryFormat`, DESIGN V9). */
object HistoryFormat {
    /** "52 min", "1 hr, 5 min" / "2 ч 38 мин"; a zero hour is left out (Swift `.units([.hours, .minutes], .abbreviated)`). */
    fun duration(resources: Resources, seconds: Int): String {
        val minutes = seconds.coerceAtLeast(0) / 60
        val format = MeasureFormat.getInstance(ULocale.forLocale(resources.locale), MeasureFormat.FormatWidth.SHORT)
        val hours = minutes / 60
        val rest = minutes % 60
        return if (hours == 0) {
            format.formatMeasures(Measure(rest, MeasureUnit.MINUTE))
        } else if (rest == 0) {
            format.formatMeasures(Measure(hours, MeasureUnit.HOUR))
        } else {
            format.formatMeasures(Measure(hours, MeasureUnit.HOUR), Measure(rest, MeasureUnit.MINUTE))
        }
    }

    /** "4,220 kg" in a row; "no weight" when nothing was lifted. */
    fun volume(resources: Resources, kilograms: Double, unit: WeightUnit): String =
        if (kilograms > 0) wholeWeight(resources, kilograms, unit) else resources.getString(R.string.history_no_weight)

    /** "3 exercises · 12 sets · 4,200 kg" under the record editor (iOS `TemplateFormat.recordSummary`). */
    fun recordSummary(resources: Resources, definition: TemplateDefinition, unit: WeightUnit): String {
        val exercises = definition.exercises
        val volume = exercises.flatMap { it.sets }.fold(0.0) { sum, set -> sum + set.volumeKg }
        return listOf(
            resources.getQuantityString(R.plurals.common_exercises, exercises.size, exercises.size),
            resources.getQuantityString(R.plurals.common_sets, definition.setCount, definition.setCount),
            volume(resources, volume, unit),
        ).joinToString(" · ")
    }

    /** "36.4 t" in a summary tile; pounds stay whole. */
    fun totalVolume(resources: Resources, kilograms: Double, unit: WeightUnit): String {
        if (unit != WeightUnit.Kg || kilograms < 1000) return wholeWeight(resources, kilograms, unit)
        val tonnes = fraction(resources.locale, kilograms / 1000, max = 1)
        return resources.getString(R.string.history_tonnes, tonnes)
    }

    /** "5.2" tonnes over a bar; pounds in thousands. */
    fun shortVolume(resources: Resources, kilograms: Double, unit: WeightUnit): String {
        val value = unit.fromKilograms(kilograms) / 1000
        return fraction(resources.locale, value, max = if (value < 10) 1 else 0, min = if (value < 10) 1 else 0)
    }

    private fun wholeWeight(resources: Resources, kilograms: Double, unit: WeightUnit): String {
        val value = NumberFormat.getIntegerInstance(resources.locale).apply { roundingMode = RoundingMode.HALF_EVEN }
            .format(Math.round(unit.fromKilograms(kilograms)))
        return when (unit) {
            WeightUnit.Kg -> resources.getString(R.string.common_weight_kg, value)
            WeightUnit.Lb -> resources.getString(R.string.common_weight_lb, value)
        }
    }

    private fun fraction(locale: Locale, value: Double, max: Int, min: Int = 0): String =
        NumberFormat.getNumberInstance(locale).apply {
            maximumFractionDigits = max
            minimumFractionDigits = min
            roundingMode = RoundingMode.HALF_EVEN
        }.format(value)

    /** "18:05" / "6:05 PM". */
    fun time(resources: Resources, date: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
        pattern(resources, "jmm").format(date.atZone(zone))

    /** "18:05 · 52 min · 4,220 kg". */
    fun meta(resources: Resources, row: HistoryRow, unit: WeightUnit, zone: ZoneId = ZoneId.systemDefault()): String =
        listOf(
            time(resources, row.startedAt, zone),
            duration(resources, row.durationSeconds),
            volume(resources, row.volumeKg, unit),
        ).joinToString(" · ")

    /** "Today", "Yesterday", "Wednesday, 14 October"; the year only when it isn't this one. */
    fun day(resources: Resources, date: Instant, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String {
        val day = date.atZone(zone).toLocalDate()
        val today = now.atZone(zone).toLocalDate()
        if (day == today) return resources.getString(R.string.history_today)
        if (day == today.minusDays(1)) return resources.getString(R.string.history_yesterday)
        val skeleton = if (day.year == today.year) "EEEEdMMMM" else "EEEEdMMMMy"
        return pattern(resources, skeleton).format(date.atZone(zone)).capitalizedFirst(resources.locale)
    }

    /** "14 Oct 2026, 18:20" (Swift `formatted(date: .abbreviated, time: .shortened)`). */
    fun started(resources: Resources, date: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
        pattern(resources, "dMMMyjmm").format(date.atZone(zone))

    /** "14 Oct 2026" for a date field. */
    fun date(resources: Resources, date: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
        pattern(resources, "dMMMy").format(date.atZone(zone))

    /** "Fri, 4 Dec" (iOS `CalendarFormat.day`). */
    fun calendarDay(resources: Resources, day: CalendarDay, calendar: CoreCalendar = CoreCalendar.device()): String =
        pattern(resources, "EEEdMMM").format(day.date(calendar).atZone(calendar.zone))

    /** "1 – 31 October 2026": the export's chosen days; [interval]'s end is exclusive. */
    fun exportPeriod(resources: Resources, interval: DateInterval, zone: ZoneId = ZoneId.systemDefault()): String =
        intervalText(resources, interval.start, maxOf(interval.start, interval.end.minusSeconds(1)), "dMMMMy", zone)

    /** "12–18 Oct", "October 2026", "2026": the summary's period (iOS `periodTitle`). */
    fun periodTitle(
        resources: Resources,
        period: SummaryPeriod,
        interval: DateInterval,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String = when (period) {
        SummaryPeriod.Week -> intervalText(resources, interval.start, interval.end.minusSeconds(1), "dMMM", zone)
        SummaryPeriod.Month -> pattern(resources, "LLLLy").format(interval.start.atZone(zone)).capitalizedFirst(resources.locale)
        SummaryPeriod.Year -> pattern(resources, "y").format(interval.start.atZone(zone))
    }

    /** A bar's label: "Mon"; "28 Sep" or "now"; "J". */
    fun bucketLabel(
        resources: Resources,
        period: SummaryPeriod,
        interval: DateInterval,
        now: Instant,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String = when (period) {
        SummaryPeriod.Week -> pattern(resources, "EEE").format(interval.start.atZone(zone))
        SummaryPeriod.Month -> if (interval.start <= now && now < interval.end) {
            resources.getString(R.string.history_now)
        } else {
            pattern(resources, "dMMM").format(interval.start.atZone(zone))
        }
        SummaryPeriod.Year -> DateTimeFormatter.ofPattern("LLLLL", resources.locale).format(interval.start.atZone(zone))
    }

    /** "October": the month calendar's title. */
    fun monthTitle(resources: Resources, date: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
        date.atZone(zone).month.getDisplayName(TextStyle.FULL_STANDALONE, resources.locale).capitalizedFirst(resources.locale)

    /** "Wednesday, 14 October 2026": a calendar day for TalkBack. */
    fun fullDate(resources: Resources, date: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
        pattern(resources, "EEEEdMMMMy").format(date.atZone(zone))

    private fun pattern(resources: Resources, skeleton: String): DateTimeFormatter {
        val locale = resources.locale
        return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
    }

    private fun intervalText(resources: Resources, start: Instant, end: Instant, skeleton: String, zone: ZoneId): String {
        val format = DateIntervalFormat.getInstance(skeleton, ULocale.forLocale(resources.locale))
        format.timeZone = IcuTimeZone.getTimeZone(zone.id)
        return format.format(IcuDateInterval(start.toEpochMilli(), end.toEpochMilli()))
    }
}

/** "октябрь 2026" → "Октябрь 2026". */
fun String.capitalizedFirst(locale: Locale = Locale.getDefault()): String =
    replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }
