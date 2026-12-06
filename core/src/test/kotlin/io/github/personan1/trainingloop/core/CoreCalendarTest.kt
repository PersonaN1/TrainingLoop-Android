package io.github.personan1.trainingloop.core

import java.time.DayOfWeek
import java.time.Instant
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

/** Kotlin-only checks of the `Calendar` stand-in and the Swift `Date` wire format. */
class CoreCalendarTest {
    @Test
    fun weekStartsOnTheFirstWeekday() {
        // 2026-12-10 is a Thursday.
        val thursday = Instant.parse("2026-12-10T15:00:00Z")
        assertEquals(Instant.parse("2026-12-07T00:00:00Z"), calendar().interval(CoreCalendar.Unit.WeekOfYear, thursday).start)
        assertEquals(
            Instant.parse("2026-12-06T00:00:00Z"),
            calendar(firstDayOfWeek = DayOfWeek.SUNDAY).interval(CoreCalendar.Unit.WeekOfYear, thursday).start,
        )
        assertEquals(Instant.parse("2027-01-01T00:00:00Z"), calendar().interval(CoreCalendar.Unit.Month, thursday).end)
    }

    /** Santiago moves its clocks at midnight: that day starts at 01:00, as with Foundation. */
    @Test
    fun dayStartsAfterAClockChangeAtMidnight() {
        val santiago = calendar("America/Santiago", DayOfWeek.SUNDAY)
        val day = santiago.interval(CoreCalendar.Unit.Day, Instant.parse("2026-09-06T12:00:00Z"))
        assertEquals(Instant.parse("2026-09-06T04:00:00Z"), day.start)
    }

    /** The region gives the first weekday; a Regional-preferences `fw` extension wins over it. */
    @Test
    fun firstWeekdayFollowsTheRegionAndItsExtension() {
        assertEquals(DayOfWeek.MONDAY, CoreCalendar.firstDayOfWeek(Locale.forLanguageTag("ru-RU")))
        assertEquals(DayOfWeek.SUNDAY, CoreCalendar.firstDayOfWeek(Locale.forLanguageTag("en-US")))
        assertEquals(DayOfWeek.MONDAY, CoreCalendar.firstDayOfWeek(Locale.forLanguageTag("en-RU")))
        assertEquals(DayOfWeek.SUNDAY, CoreCalendar.firstDayOfWeek(Locale.forLanguageTag("ru-RU-u-fw-sun")))
        assertEquals(DayOfWeek.SATURDAY, CoreCalendar.current(Locale.forLanguageTag("en-US-u-fw-sat")).firstDayOfWeek)
    }

    @Test
    fun swiftDatesAreSecondsSince2001() {
        assertEquals(0.0, AppleDateSerializer.toReferenceSeconds(Instant.parse("2001-01-01T00:00:00Z")))
        assertEquals(Instant.parse("2001-01-01T00:00:01.500Z"), AppleDateSerializer.fromReferenceSeconds(1.5))
        assertEquals(Instant.parse("2000-12-31T23:59:58.500Z"), AppleDateSerializer.fromReferenceSeconds(-1.5))
    }
}
