package io.github.personan1.trainingloop.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

/** Foundation `DateInterval`: from [start] to [end]; the end is exclusive wherever :core compares with it. */
data class DateInterval(val start: Instant, val end: Instant) {
    init {
        require(!end.isBefore(start)) { "end $end is before start $start" }
    }

    val durationSeconds: Double get() = (end.toEpochMilli() - start.toEpochMilli()) / 1000.0
}

/**
 * The parts of a Swift Gregorian `Calendar` the core uses: its time zone and first weekday.
 * Pass it explicitly wherever Swift takes a `calendar:`; [current] stands for `Calendar.current`.
 */
data class CoreCalendar(
    val zone: ZoneId,
    /** Swift `firstWeekday`: 2 = Monday is [DayOfWeek.MONDAY], 1 = Sunday is [DayOfWeek.SUNDAY]. */
    val firstDayOfWeek: DayOfWeek = DayOfWeek.MONDAY,
) {
    /** A calendar unit of `dateInterval(of:for:)`. */
    enum class Unit { Day, WeekOfYear, Month, Year }

    fun localDate(instant: Instant): LocalDate = instant.atZone(zone).toLocalDate()

    /** The first moment of [date]: midnight, or the first instant after a clock change at midnight. */
    fun startOf(date: LocalDate): Instant = date.atStartOfDay(zone).toInstant()

    /** Swift `startOfDay(for:)`. */
    fun startOfDay(instant: Instant): Instant = startOf(localDate(instant))

    /** Swift `dateInterval(of:for:)`: the day, week, month or year containing [instant]. */
    fun interval(unit: Unit, instant: Instant): DateInterval {
        val date = localDate(instant)
        val (first, next) = when (unit) {
            Unit.Day -> date to date.plusDays(1)
            Unit.WeekOfYear -> {
                val start = date.with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
                start to start.plusWeeks(1)
            }
            Unit.Month -> date.withDayOfMonth(1).let { it to it.plusMonths(1) }
            Unit.Year -> date.withDayOfYear(1).let { it to it.plusYears(1) }
        }
        return DateInterval(startOf(first), startOf(next))
    }

    /** Swift `isDate(_:equalTo:toGranularity:)`. */
    fun isSame(unit: Unit, a: Instant, b: Instant): Boolean = interval(unit, a) == interval(unit, b)

    companion object {
        /** `Calendar.current`: the device's zone and the first weekday of [locale]. */
        fun current(locale: Locale = Locale.getDefault()): CoreCalendar =
            CoreCalendar(ZoneId.systemDefault(), WeekFields.of(locale).firstDayOfWeek)
    }
}
