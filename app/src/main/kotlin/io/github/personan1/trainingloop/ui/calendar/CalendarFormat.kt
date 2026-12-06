package io.github.personan1.trainingloop.ui.calendar

import android.content.res.Resources
import android.text.format.DateFormat
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.CalendarDay
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.DayMark
import io.github.personan1.trainingloop.core.SessionStatus
import io.github.personan1.trainingloop.data.device
import io.github.personan1.trainingloop.ui.common.locale
import io.github.personan1.trainingloop.ui.history.HistoryFormat
import io.github.personan1.trainingloop.ui.history.capitalizedFirst
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

/** Texts of the calendar (iOS `CalendarFormat`, `WeekdaySymbols`, `DayMark.accessibilityText`). */
object CalendarFormat {
    /** "Fri, 11 Dec". */
    fun day(resources: Resources, day: CalendarDay, calendar: CoreCalendar = CoreCalendar.device()): String =
        HistoryFormat.calendarDay(resources, day, calendar)

    /** Non-breaking spaces, so "Fri, 4 Dec" never wraps in the middle of a sentence. */
    fun unbroken(text: String): String = text.replace(' ', '\u00A0')

    /**
     * "18:00" / "6:00 PM". The hour cycle follows the system 12/24-hour switch ([is24Hour], from
     * `DateFormat.is24HourFormat(context)`), like iOS `.shortened` and the time picker.
     */
    fun time(resources: Resources, minuteOfDay: Int, is24Hour: Boolean): String {
        val locale = resources.locale
        val pattern = DateFormat.getBestDateTimePattern(locale, if (is24Hour) "Hmm" else "hmm")
        return DateTimeFormatter.ofPattern(pattern, locale).format(LocalTime.of(minuteOfDay / 60 % 24, minuteOfDay % 60))
    }

    /** "Wednesday, 14 October", as History's day headers; "Today" for today. */
    fun header(
        resources: Resources,
        day: CalendarDay,
        calendar: CoreCalendar = CoreCalendar.device(),
        now: Instant = Instant.now(),
    ): String = HistoryFormat.day(resources, day.date(calendar), now, calendar.zone)

    /** "December 2026", "Декабрь 2026" (the standalone name, without "г."). */
    fun month(resources: Resources, day: CalendarDay): String {
        if (day.month !in 1..12) return ""
        val name = Month.of(day.month).getDisplayName(TextStyle.FULL_STANDALONE, resources.locale)
        return "${name.capitalizedFirst(resources.locale)} ${day.year}"
    }

    /** "Wednesday, 14 October 2026": a day for TalkBack. */
    fun fullDate(resources: Resources, day: CalendarDay, calendar: CoreCalendar = CoreCalendar.device()): String =
        HistoryFormat.fullDate(resources, day.date(calendar), calendar.zone)

    /** "Thursday" / "четверг" (Swift `.weekday(.wide)`). */
    fun weekdayName(resources: Resources, day: CalendarDay, calendar: CoreCalendar = CoreCalendar.device()): String =
        day.weekday(calendar).getDisplayName(TextStyle.FULL, resources.locale)

    /** "Mo Tu …" ("Mon", "Пн"), starting on the locale's first day of the week. */
    fun weekdaySymbols(resources: Resources, calendar: CoreCalendar = CoreCalendar.device()): List<String> =
        calendar.orderedWeekdays().map { shortWeekday(resources, it) }

    fun shortWeekday(resources: Resources, weekday: DayOfWeek): String =
        weekday.getDisplayName(TextStyle.SHORT_STANDALONE, resources.locale).capitalizedFirst(resources.locale)

    fun fullWeekday(resources: Resources, weekday: DayOfWeek): String =
        weekday.getDisplayName(TextStyle.FULL_STANDALONE, resources.locale).capitalizedFirst(resources.locale)

    /** Status words under a session: "done", "moved → Thu, 5 Dec", "missed"; null when planned. */
    fun status(
        resources: Resources,
        status: SessionStatus,
        workoutDay: CalendarDay?,
        calendar: CoreCalendar = CoreCalendar.device(),
    ): String? = when (status) {
        SessionStatus.Planned -> null
        SessionStatus.Conducted -> resources.getString(R.string.calendar_status_done)
        SessionStatus.Missed -> resources.getString(R.string.calendar_status_missed)
        SessionStatus.Moved -> if (workoutDay != null) {
            resources.getString(R.string.calendar_status_moved_to, day(resources, workoutDay, calendar))
        } else {
            resources.getString(R.string.calendar_status_moved)
        }
    }

    /** Spoken with the day number. */
    fun mark(resources: Resources, mark: DayMark?): String? = when (mark) {
        DayMark.Planned -> resources.getString(R.string.calendar_status_planned)
        DayMark.Done -> resources.getString(R.string.calendar_status_done)
        DayMark.Partial -> resources.getString(R.string.calendar_mark_partial)
        DayMark.Missed -> resources.getString(R.string.calendar_status_missed)
        null -> null
    }

    /** "Wednesday, 14 October 2026, planned": a day cell for TalkBack. */
    fun dayDescription(resources: Resources, day: CalendarDay, mark: DayMark?, calendar: CoreCalendar = CoreCalendar.device()): String {
        val date = fullDate(resources, day, calendar)
        val text = mark(resources, mark) ?: return date
        return "$date, $text"
    }
}
