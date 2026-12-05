package io.github.personan1.trainingloop.core

import java.util.Locale

/**
 * An interface language of the core texts: the languages of the iOS String Catalogs (TECH T10).
 * English is the development language: any other language falls back to it, as on iOS.
 */
enum class CoreLanguage(val code: String) {
    En("en"),
    Ru("ru"),
    ;

    /** A locale of the language alone, for `String.format`. */
    val locale: Locale get() = Locale.forLanguageTag(code)

    companion object {
        /** The language of [locale]; English for one without a translation. */
        fun fromLocale(locale: Locale = Locale.getDefault()): CoreLanguage = fromCode(locale.language)

        /** "ru", "ru-RU", "ru_RU" → [Ru]; English for an unknown code. */
        fun fromCode(code: String): CoreLanguage {
            val language = code.substringBefore('-').substringBefore('_').lowercase(Locale.ROOT)
            return entries.firstOrNull { it.code == language } ?: En
        }
    }
}

/** CLDR plural category, as in the `plural` variations of a String Catalog. */
enum class PluralCategory {
    Zero, One, Two, Few, Many, Other;

    companion object {
        /** The category of a whole number in [language] (CLDR rules for integers). */
        fun of(count: Long, language: CoreLanguage): PluralCategory = when (language) {
            CoreLanguage.En -> if (count == 1L) One else Other
            CoreLanguage.Ru -> {
                val n = if (count < 0) -count else count
                val mod10 = n % 10
                val mod100 = n % 100
                when {
                    mod10 == 1L && mod100 != 11L -> One
                    mod10 in 2L..4L && mod100 !in 12L..14L -> Few
                    else -> Many
                }
            }
        }
    }
}

/** One language of one String Catalog key. Values use `java.util.Formatter` specifiers (`%s`, `%d`, `%1$s`). */
sealed interface CoreString {
    data class Plain(val value: String) : CoreString

    /** Forms by plural category; `Other` is always there and stands in for a missing form. */
    data class Plural(val forms: Map<PluralCategory, String>) : CoreString {
        fun form(category: PluralCategory): String = forms[category] ?: forms.getValue(PluralCategory.Other)
    }
}

/**
 * A String Catalog of the iOS package, generated into `core.generated` by `tools/gen_core_strings.py`.
 * Keys are the catalog keys as the Swift code writes them, e.g. `"%lld sets"` or `"rest %@ / %@"`.
 * A key or language without a value falls back to English, then to the key itself, as Foundation does.
 */
open class StringTable(
    val name: String,
    private val strings: Map<String, Map<CoreLanguage, CoreString>>,
) {
    val keys: Set<String> get() = strings.keys

    /** The raw entry of [key] in [language], English when that language has none. */
    fun entry(key: String, language: CoreLanguage): CoreString? =
        strings[key]?.let { it[language] ?: it[CoreLanguage.En] }

    /** The text of [key] without formatting; for a plural key its `Other` form. */
    fun text(key: String, language: CoreLanguage): String = when (val entry = entry(key, language)) {
        is CoreString.Plain -> entry.value
        is CoreString.Plural -> entry.form(PluralCategory.Other)
        null -> key
    }

    /**
     * The text of [key] in [language] with [args] put in, like Swift `String(localized:)` with interpolations.
     * A plural key picks its form by the first whole-number argument. Numbers are not grouped (`%d`).
     */
    fun format(key: String, language: CoreLanguage, vararg args: Any?): String {
        val pattern = when (val entry = entry(key, language)) {
            is CoreString.Plain -> entry.value
            is CoreString.Plural -> {
                val count = args.firstNotNullOfOrNull { (it as? Number)?.takeIf { n -> n is Int || n is Long } }
                entry.form(PluralCategory.of(count?.toLong() ?: 0L, language))
            }
            null -> appleToJavaFormat(key)
        }
        return String.format(language.locale, pattern, *args)
    }

    private companion object {
        private val specifier = Regex("""%(\d+\$)?(@|lld|llu|ld|lu|d|i|u)""")

        /** A missing key is itself the format, in Apple specifiers. */
        fun appleToJavaFormat(key: String): String = specifier.replace(key) { match ->
            "%" + match.groupValues[1] + if (match.groupValues[2] == "@") "s" else "d"
        }
    }
}
