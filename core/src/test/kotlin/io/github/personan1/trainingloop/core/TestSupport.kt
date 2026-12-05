package io.github.personan1.trainingloop.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.test.assertTrue

/** Swift `Date(timeIntervalSince1970:)`. */
fun date(secondsSince1970: Long): Instant = Instant.ofEpochSecond(secondsSince1970)

/** Swift `Calendar(identifier: .gregorian)` with `timeZone` and `firstWeekday` set, as the iOS tests build it. */
fun calendar(zone: String = "UTC", firstDayOfWeek: DayOfWeek = DayOfWeek.MONDAY): CoreCalendar =
    CoreCalendar(ZoneId.of(zone), firstDayOfWeek)

/** The locales of the iOS tests: `Locale(identifier: "en_US")` and `"ru_RU"`. */
val enUS: Locale = Locale.forLanguageTag("en-US")
val ruRU: Locale = Locale.forLanguageTag("ru-RU")

/** Swift `UUID()`. */
fun uuid(): UUID = UUID.randomUUID()

/** `#expect(abs(actual - expected) < tolerance)`. */
fun assertClose(expected: Double, actual: Double?, tolerance: Double = 1e-9) {
    assertTrue(actual != null && abs(actual - expected) < tolerance, "expected $expected ± $tolerance, got $actual")
}
