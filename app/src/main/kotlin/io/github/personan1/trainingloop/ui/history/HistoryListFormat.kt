package io.github.personan1.trainingloop.ui.history

import android.content.res.Resources
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.icu.util.ULocale
import android.text.format.DateFormat
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.ui.common.locale
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * [HistoryFormat.meta] and [HistoryFormat.day] for the History list, with the formatters built once per list
 * rather than once per row: a skeleton pattern lookup, an ICU measure format and a number format per row cost
 * frames on a fast fling through thousands of workouts (TECH T12). The texts are the same as [HistoryFormat]'s.
 * Not thread-safe (the number format): use it on the main thread.
 */
class HistoryListFormat(private val resources: Resources, private val zone: ZoneId = ZoneId.systemDefault()) {
    private val locale = resources.locale
    private val time = pattern("jmm")
    private val dayThisYear = pattern("EEEEdMMMM")
    private val dayOtherYear = pattern("EEEEdMMMMy")
    private val measure = MeasureFormat.getInstance(ULocale.forLocale(locale), MeasureFormat.FormatWidth.SHORT)
    private val integer = NumberFormat.getIntegerInstance(locale).apply { roundingMode = RoundingMode.HALF_EVEN }
    private val noWeight = resources.getString(R.string.history_no_weight)

    /** "18:05 · 52 min · 4,220 kg" ([HistoryFormat.meta]). */
    fun meta(row: HistoryRow, unit: WeightUnit): String =
        time.format(row.startedAt.atZone(zone)) + " · " + duration(row.durationSeconds) + " · " + volume(row.volumeKg, unit)

    /** "Today", "Yesterday", "Wednesday, 14 October" ([HistoryFormat.day]). */
    fun day(date: Instant, now: Instant = Instant.now()): String = day(date, now.atZone(zone).toLocalDate())

    /** [day] against [today], the date in this format's zone (`HistoryListState.today`). */
    fun day(date: Instant, today: LocalDate): String {
        val day = date.atZone(zone).toLocalDate()
        if (day == today) return resources.getString(R.string.history_today)
        if (day == today.minusDays(1)) return resources.getString(R.string.history_yesterday)
        val format = if (day.year == today.year) dayThisYear else dayOtherYear
        return format.format(date.atZone(zone)).capitalizedFirst(locale)
    }

    private fun duration(seconds: Int): String {
        val minutes = seconds.coerceAtLeast(0) / 60
        val hours = minutes / 60
        val rest = minutes % 60
        return when {
            hours == 0 -> measure.formatMeasures(Measure(rest, MeasureUnit.MINUTE))
            rest == 0 -> measure.formatMeasures(Measure(hours, MeasureUnit.HOUR))
            else -> measure.formatMeasures(Measure(hours, MeasureUnit.HOUR), Measure(rest, MeasureUnit.MINUTE))
        }
    }

    private fun volume(kilograms: Double, unit: WeightUnit): String {
        if (kilograms <= 0) return noWeight
        val value = integer.format(Math.round(unit.fromKilograms(kilograms)))
        return when (unit) {
            WeightUnit.Kg -> resources.getString(R.string.common_weight_kg, value)
            WeightUnit.Lb -> resources.getString(R.string.common_weight_lb, value)
        }
    }

    private fun pattern(skeleton: String): DateTimeFormatter =
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
}
