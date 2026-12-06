package io.github.personan1.trainingloop.ui.templates

import io.github.personan1.trainingloop.data.TEST_SDK
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** "Last time" under a template card: iOS `.relative(presentation: .named)`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class TemplateTextsTest {
    private val now = Instant.parse("2026-12-05T12:00:00Z")

    private fun ago(duration: Duration, locale: Locale) =
        TemplateTexts.relative(now - duration, now, locale, ZoneOffset.UTC)

    @Test
    fun namedUnitsInLowerCase() {
        assertEquals("yesterday", ago(Duration.ofDays(1), Locale.ENGLISH))
        assertEquals("last week", ago(Duration.ofDays(10), Locale.ENGLISH))
        assertEquals("last month", ago(Duration.ofDays(40), Locale.ENGLISH))
        assertEquals("вчера", ago(Duration.ofDays(1), Locale.forLanguageTag("ru")))
        assertEquals("на прошлой неделе", ago(Duration.ofDays(10), Locale.forLanguageTag("ru")))
        assertEquals("в прошлом месяце", ago(Duration.ofDays(40), Locale.forLanguageTag("ru")))
    }

    @Test
    fun countsAndNow() {
        assertEquals("3 days ago", ago(Duration.ofDays(3), Locale.ENGLISH))
        assertEquals("3 weeks ago", ago(Duration.ofDays(22), Locale.ENGLISH))
        assertEquals("5 hours ago", ago(Duration.ofHours(5), Locale.ENGLISH))
        assertEquals("now", ago(Duration.ofSeconds(20), Locale.ENGLISH))
        // A date a little ahead of the clock reads as now, not as the future.
        assertEquals("now", TemplateTexts.relative(now.plusSeconds(30), now, Locale.ENGLISH, ZoneOffset.UTC))
    }
}
