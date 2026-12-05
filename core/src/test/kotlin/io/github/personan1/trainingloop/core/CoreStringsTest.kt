package io.github.personan1.trainingloop.core

import io.github.personan1.trainingloop.core.generated.ExerciseStrings
import io.github.personan1.trainingloop.core.generated.ExportStrings
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

/** Kotlin-only checks of the generated String Catalog tables. */
class CoreStringsTest {
    @Test
    fun languageFromLocaleFallsBackToEnglish() {
        assertEquals(CoreLanguage.Ru, CoreLanguage.fromLocale(ruRU))
        assertEquals(CoreLanguage.En, CoreLanguage.fromLocale(enUS))
        assertEquals(CoreLanguage.En, CoreLanguage.fromLocale(Locale.GERMANY))
        assertEquals(CoreLanguage.Ru, CoreLanguage.fromCode("ru_RU"))
    }

    @Test
    fun russianPlurals() {
        val forms = listOf(1L, 2L, 5L, 11L, 21L, 22L, 25L, 111L, 0L).map { PluralCategory.of(it, CoreLanguage.Ru) }
        val (one, few, many) = listOf(PluralCategory.One, PluralCategory.Few, PluralCategory.Many)
        assertEquals(listOf(one, few, many, many, one, few, many, many, many), forms)
        assertEquals("1 подход", ExportStrings.format("%lld sets", CoreLanguage.Ru, 1))
        assertEquals("3 подхода", ExportStrings.format("%lld sets", CoreLanguage.Ru, 3))
        assertEquals("12 подходов", ExportStrings.format("%lld sets", CoreLanguage.Ru, 12))
        assertEquals("1 set", ExportStrings.format("%lld sets", CoreLanguage.En, 1))
        assertEquals("12 sets", ExportStrings.format("%lld sets", CoreLanguage.En, 12L))
    }

    @Test
    fun positionalArgumentsAndPlainTexts() {
        assertEquals("8 за 1:00", ExportStrings.format("%@ in %@", CoreLanguage.Ru, "8", "1:00"))
        assertEquals("rest 0:30 / 1:30", ExportStrings.format("rest %@ / %@", CoreLanguage.En, "0:30", "1:30"))
        assertEquals("Суперсет", ExportStrings.text("Superset", CoreLanguage.Ru))
        assertEquals("~40 min", ExportStrings.format("~%lld min", CoreLanguage.En, 40))
    }

    @Test
    fun exerciseNamesAndMissingKeys() {
        assertEquals("Ab Wheel Rollout", ExerciseStrings.text("ab_wheel_rollout", CoreLanguage.En))
        assertEquals("Ролик для пресса", ExerciseStrings.text("ab_wheel_rollout", CoreLanguage.Ru))
        assertEquals("no_such_key", ExerciseStrings.text("no_such_key", CoreLanguage.Ru))
        assertEquals("7 things", ExportStrings.format("%lld things", CoreLanguage.Ru, 7))
        assertEquals(126, ExerciseStrings.keys.size)
    }
}
