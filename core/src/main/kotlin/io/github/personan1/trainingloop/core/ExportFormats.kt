package io.github.personan1.trainingloop.core

import java.text.FieldPosition
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

/**
 * The dates and durations of [TextExport] as Foundation writes them on iOS: through ICU, in the full locale, so the
 * region counts ("Wed, 14 October 2026" for en_GB, "Wed, October 14, 2026" for en_US).
 *
 * :core stays plain JVM, so ICU is looked up at run time: Android's `android.icu`, else ICU4J (`com.ibm.icu`,
 * on the unit tests' classpath). Without either, [written] gives the en_US or Russian forms by language.
 *
 * Russian, the app's second language, always takes the [written] forms: they are iOS's (checked against
 * Foundation on macOS), while ICU versions differ in them (an older one writes "2025 г. — 3 января 2026 г."
 * and no thin spaces around the dash). Other locales follow the device's ICU, whose CLDR data may differ from
 * iOS's in details (ICU4J 79 writes en_GB "52 mins" where iOS writes "52 min").
 */
internal interface ExportFormats {
    /** Swift `Date.FormatStyle().weekday(.abbreviated).day().month(.wide)` (`.year()` [withYear]). */
    fun day(date: LocalDate, withYear: Boolean): String

    /** Swift `Date.IntervalFormatStyle().day().month(.wide).year()`; one day alone when [from] is [to]. */
    fun dayRange(from: LocalDate, to: LocalDate): String

    /**
     * Swift's abbreviated `Duration.UnitsFormatStyle` of hours and minutes: zero units are left out,
     * zero minutes alone stay ("0 min").
     */
    fun duration(hours: Int, minutes: Int): String

    companion object {
        /** The [written] forms for Russian; ICU's for any other locale when there is ICU, else the [written] ones. */
        fun forLocale(locale: Locale): ExportFormats =
            if (CoreLanguage.fromLocale(locale) == CoreLanguage.Ru) {
                written(locale)
            } else {
                IcuExportFormats.create(locale) ?: written(locale)
            }

        /** iOS's en_US forms, or its Russian ones, written out by the locale's language. */
        fun written(locale: Locale): ExportFormats = WrittenExportFormats(locale)
    }
}

/**
 * ICU through reflection: the same calls on `android.icu` and on `com.ibm.icu`.
 * A call this ICU lacks gives the [written] forms instead of failing.
 */
private class IcuExportFormats(private val prefix: String, locale: Locale) : ExportFormats {
    private val written = WrittenExportFormats(locale)

    private inline fun <T> orWritten(icu: () -> T, written: () -> T): T = try {
        icu()
    } catch (_: ReflectiveOperationException) {
        written()
    } catch (_: LinkageError) {
        written()
    }

    /** The locale with the Gregorian calendar, as [CoreCalendar] counts days. */
    private val locale: Locale = Locale.Builder().setLocale(locale).setUnicodeLocaleKeyword("ca", "gregory").build()

    private fun type(name: String): Class<*> = Class.forName("$prefix.$name")

    private val timeZoneType = type("util.TimeZone")
    private val utc: Any = timeZoneType.getMethod("getTimeZone", String::class.java).invoke(null, "UTC")

    /** Noon UTC of [date]: the formatters below are set to UTC. */
    private fun noon(date: LocalDate): Long = date.atTime(LocalTime.NOON).toInstant(ZoneOffset.UTC).toEpochMilli()

    override fun day(date: LocalDate, withYear: Boolean): String =
        orWritten({ icuDay(date, withYear) }, { written.day(date, withYear) })

    override fun dayRange(from: LocalDate, to: LocalDate): String =
        orWritten({ icuDayRange(from, to) }, { written.dayRange(from, to) })

    override fun duration(hours: Int, minutes: Int): String =
        orWritten({ icuDuration(hours, minutes) }, { written.duration(hours, minutes) })

    private fun icuDay(date: LocalDate, withYear: Boolean): String {
        val generatorType = type("text.DateTimePatternGenerator")
        val generator = generatorType.getMethod("getInstance", Locale::class.java).invoke(null, locale)
        val skeleton = if (withYear) "yMMMMEEEd" else "MMMMEEEd"
        val pattern = generatorType.getMethod("getBestPattern", String::class.java).invoke(generator, skeleton)
        val dateFormatType = type("text.DateFormat")
        val format = type("text.SimpleDateFormat").getConstructor(String::class.java, Locale::class.java)
            .newInstance(pattern, locale)
        dateFormatType.getMethod("setTimeZone", timeZoneType).invoke(format, utc)
        return dateFormatType.getMethod("format", Date::class.java).invoke(format, Date(noon(date))) as String
    }

    private fun icuDayRange(from: LocalDate, to: LocalDate): String {
        val formatType = type("text.DateIntervalFormat")
        val intervalType = type("util.DateInterval")
        val format = formatType.getMethod("getInstance", String::class.java, Locale::class.java)
            .invoke(null, "yMMMMd", locale)
        formatType.getMethod("setTimeZone", timeZoneType).invoke(format, utc)
        val interval = intervalType.getConstructor(Long::class.javaPrimitiveType, Long::class.javaPrimitiveType)
            .newInstance(noon(from), noon(to))
        val text = formatType.getMethod("format", intervalType, StringBuffer::class.java, FieldPosition::class.java)
            .invoke(format, interval, StringBuffer(), FieldPosition(0))
        return text.toString()
    }

    private fun icuDuration(hours: Int, minutes: Int): String {
        val formatType = type("text.MeasureFormat")
        val widthType = type("text.MeasureFormat\$FormatWidth")
        val unitType = type("util.MeasureUnit")
        val measureType = type("util.Measure")
        val short = widthType.enumConstants.first { (it as Enum<*>).name == "SHORT" }
        val format = formatType.getMethod("getInstance", Locale::class.java, widthType).invoke(null, locale, short)
        fun measure(value: Int, unit: String): Any =
            measureType.getConstructor(Number::class.java, unitType).newInstance(value, unitType.getField(unit).get(null))
        val parts = buildList {
            if (hours > 0) add(measure(hours, "HOUR"))
            if (minutes > 0 || hours == 0) add(measure(minutes, "MINUTE"))
        }
        val measures = java.lang.reflect.Array.newInstance(measureType, parts.size)
        parts.forEachIndexed { index, part -> java.lang.reflect.Array.set(measures, index, part) }
        return formatType.getMethod("formatMeasures", measures.javaClass).invoke(format, measures) as String
    }

    companion object {
        private val prefixes = listOf("android.icu", "com.ibm.icu")

        /** ICU's formats for [locale], or null when there is no ICU to call. */
        fun create(locale: Locale): ExportFormats? = prefixes.firstNotNullOfOrNull { prefix ->
            try {
                Class.forName("$prefix.text.DateIntervalFormat")
                IcuExportFormats(prefix, locale)
            } catch (_: ReflectiveOperationException) {
                null
            } catch (_: LinkageError) {
                null
            }
        }
    }
}

/** Foundation's output for en_US, or for Russian, written out. */
private class WrittenExportFormats(private val locale: Locale) : ExportFormats {
    private val language = CoreLanguage.fromLocale(locale)

    private fun f(pattern: String, date: LocalDate) = DateTimeFormatter.ofPattern(pattern, locale).format(date)

    override fun day(date: LocalDate, withYear: Boolean): String {
        val pattern = when (language) {
            CoreLanguage.Ru -> if (withYear) "EEE, d MMMM y\u202F'г'." else "EEE, d MMMM"
            CoreLanguage.En -> if (withYear) "EEE, MMMM d, y" else "EEE, MMMM d"
        }
        return f(pattern, date)
    }

    override fun dayRange(from: LocalDate, to: LocalDate): String = when (language) {
        // iOS: an em dash, thin spaces around it across months, "г." once after the last year.
        CoreLanguage.Ru -> when {
            from == to -> f("d MMMM y\u202F'г'.", from)
            from.year == to.year && from.month == to.month -> f("d", from) + "—" + f("d MMMM y\u202F'г'.", to)
            from.year == to.year -> f("d MMMM", from) + "\u2009—\u2009" + f("d MMMM y\u202F'г'.", to)
            else -> f("d MMMM y", from) + "\u2009—\u2009" + f("d MMMM y\u202F'г'.", to)
        }
        // iOS: an en dash between thin spaces.
        CoreLanguage.En -> when {
            from == to -> f("MMMM d, y", from)
            from.year == to.year && from.month == to.month -> f("MMMM d", from) + "\u2009–\u2009" + f("d, y", to)
            from.year == to.year -> f("MMMM d", from) + "\u2009–\u2009" + f("MMMM d, y", to)
            else -> f("MMMM d, y", from) + "\u2009–\u2009" + f("MMMM d, y", to)
        }
    }

    override fun duration(hours: Int, minutes: Int): String {
        val numbers = java.text.NumberFormat.getIntegerInstance(locale)
        val h = numbers.format(hours.toLong())
        val m = numbers.format(minutes.toLong())
        return when (language) {
            CoreLanguage.Ru -> when {
                hours > 0 && minutes > 0 -> "$h ч $m мин"
                hours > 0 -> "$h ч"
                else -> "$m мин"
            }
            CoreLanguage.En -> when {
                hours > 0 && minutes > 0 -> "$h hr, $m min"
                hours > 0 -> "$h hr"
                else -> "$m min"
            }
        }
    }
}
