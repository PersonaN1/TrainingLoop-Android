package io.github.personan1.trainingloop.data

import android.content.res.Configuration
import android.os.LocaleList
import androidx.test.core.app.ApplicationProvider
import io.github.personan1.trainingloop.TrainingLoopApplication
import io.github.personan1.trainingloop.core.CoreLanguage
import io.github.personan1.trainingloop.core.ExampleTemplates
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Example template names follow a language change without a process restart (device language, or a per-app
 * language on Android 13+): the application relocalizes them on a configuration change.
 *
 * Uses the app's own container. Its settings DataStore is a process-wide singleton that earlier tests in the
 * sandbox may have written to, so the test brings its own examples, starts from English and ends in English.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class LocaleRelocalizationTest {
    @Test
    fun exampleNamesFollowALanguageChangeWhileTheProcessLives() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<TrainingLoopApplication>()
        val container = app.container
        val templates = container.database.templateDao()
        suspend fun names() = templates.getAll().map { it.name }.toSet()
        try {
            container.initialization.await()
            templates.getAll().forEach { templates.delete(it) }
            templates.insertAll(
                ExampleTemplates.all(DefaultNames.examples(CoreLanguage.En)).mapIndexed { index, example ->
                    TemplateEntity.create(example.name, example.definition, index, exampleKey = example.key)
                },
            )
            container.onLanguageChanged(CoreLanguage.En).join()
            assertEquals(ENGLISH, names())

            // What the system sends the application on a language change.
            app.onConfigurationChanged(Configuration(app.resources.configuration).apply { setLocale(Locale("ru")) })
            withTimeout(10_000) {
                while (names() != RUSSIAN) delay(20)
            }

            // A name the user typed is not a default name: it stays through the next change.
            val typed = templates.getAll().first { it.name == "Фулбади" }
            templates.update(typed.copy(name = "My Plan"))
            container.onLanguageChanged(CoreLanguage.En).join()
            assertEquals(ENGLISH - "Full Body" + "My Plan", names())

            // The same language in another region changes nothing.
            app.onConfigurationChanged(Configuration(app.resources.configuration).apply { setLocale(Locale.US) })
            container.onLanguageChanged(CoreLanguage.En).join()
            assertEquals(ENGLISH - "Full Body" + "My Plan", names())

            // A first language the app doesn't ship: Android shows the Russian strings (the next language in the
            // list), and the example names follow them, as iOS `preferredLocalizations` does.
            app.onConfigurationChanged(
                Configuration(app.resources.configuration).apply { setLocales(LocaleList(Locale("uk", "UA"), Locale("ru"))) },
            )
            withTimeout(10_000) {
                while (names() != RUSSIAN - "Фулбади" + "My Plan") delay(20)
            }
        } finally {
            container.onLanguageChanged(CoreLanguage.En).join()
            container.database.close()
        }
    }

    @Test
    fun contentLanguageIsTheResolvedLocalizationNotTheFirstLocale() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<TrainingLoopApplication>()
        fun language(vararg locales: Locale) =
            app.contentLanguage(Configuration(app.resources.configuration).apply { setLocales(LocaleList(*locales)) })
        assertEquals(CoreLanguage.Ru, language(Locale("ru", "RU")))
        assertEquals(CoreLanguage.Ru, language(Locale("uk", "UA"), Locale("ru")))
        assertEquals(CoreLanguage.En, language(Locale("uk", "UA"), Locale.US))
        assertEquals(CoreLanguage.En, language(Locale.US, Locale("ru")))
        app.container.initialization.await()
        app.container.database.close()
    }

    private companion object {
        val ENGLISH = setOf("Full Body", "Legs + Pull-ups", "Home, No Equipment")
        val RUSSIAN = setOf("Фулбади", "Ноги + подтягивания", "Дома без железа")
    }
}
