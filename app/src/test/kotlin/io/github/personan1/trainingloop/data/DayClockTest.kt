package io.github.personan1.trainingloop.data

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import io.github.personan1.trainingloop.core.CoreCalendar
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Today, the zone and the first weekday as the screens get them (iOS `Calendar.current` and `.now`). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class DayClockTest {
    private val defaultLocale = Locale.getDefault()
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @AfterTest
    fun tearDown() {
        Locale.setDefault(defaultLocale)
    }

    /** A per-app language (the default locale) does not move the week start: the system region does. */
    @Test
    @Config(qualifiers = "ru-rRU")
    fun weekStartFollowsTheSystemRegionNotTheAppLanguage() {
        Locale.setDefault(Locale.US)
        assertEquals(DayOfWeek.SUNDAY, CoreCalendar.current().firstDayOfWeek, "the per-app language alone")
        assertEquals("RU", regionLocale().country)
        assertEquals("RU", regionLocale(context).country, "through LocaleManager")
        assertEquals(DayOfWeek.MONDAY, CoreCalendar.device().firstDayOfWeek)
    }

    @Test
    @Config(qualifiers = "en-rUS")
    fun weekStartOfASundayRegion() {
        Locale.setDefault(Locale.forLanguageTag("ru-RU"))
        assertEquals(DayOfWeek.SUNDAY, CoreCalendar.device().firstDayOfWeek)
    }

    @Test
    fun aTimeZoneBroadcastAndMidnightGiveANewDay() {
        val scope = TestScope()
        val start = Instant.parse("2026-12-06T20:00:00Z")
        var calendar = CoreCalendar(ZoneOffset.UTC)
        val clock = DayClock(calendar = { calendar }, now = { start.plusMillis(scope.testScheduler.currentTime) })
        clock.start(context, scope)
        scope.runCurrent()
        assertEquals(CurrentDay(calendar, LocalDate.of(2026, 12, 6)), clock.day.value)

        // The zone changes while the app runs: 20:00 UTC is already the 7th in Tokyo.
        val tokyo = ZoneId.of("Asia/Tokyo")
        calendar = CoreCalendar(tokyo)
        context.sendBroadcast(Intent(Intent.ACTION_TIMEZONE_CHANGED))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(CurrentDay(calendar, LocalDate.of(2026, 12, 7)), clock.day.value)

        // Tokyo's midnight is 15:00 UTC on the 7th: 19 hours on, a second after it, the 8th comes.
        scope.advanceTimeBy(19 * 3_600_000L - 1)
        assertEquals(LocalDate.of(2026, 12, 7), clock.day.value.date)
        scope.advanceTimeBy(1_002)
        assertEquals(LocalDate.of(2026, 12, 8), clock.day.value.date)
        scope.cancel()
    }

    private fun TestScope.cancel() = coroutineContext[kotlinx.coroutines.Job]!!.cancel()
}
