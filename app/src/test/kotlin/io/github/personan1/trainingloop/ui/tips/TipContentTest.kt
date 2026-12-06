package io.github.personan1.trainingloop.ui.tips

import android.content.Context
import android.content.Intent
import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import io.github.personan1.trainingloop.data.TEST_SDK
import io.github.personan1.trainingloop.tips.Tip
import io.github.personan1.trainingloop.tips.TipsStore
import io.github.personan1.trainingloop.tips.TipsTesting
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Every tip has its iOS texts in both languages; popups have no icon; the launch extras reach the store. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class TipContentTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val resources: Resources get() = context.resources

    @Test
    fun everyTipHasATitleAndText() {
        Tip.entries.forEach { tip ->
            assertTrue(resources.getString(tip.content.title).isNotBlank(), tip.name)
            assertTrue(resources.getString(tip.content.text).isNotBlank(), tip.name)
        }
        // Popups next to a control (iOS popoverTip) have no icon; cards do.
        val popups = setOf(Tip.Start, Tip.MergeExercises, Tip.ExerciseTypes)
        Tip.entries.forEach { assertEquals(it in popups, it.content.icon == null, it.name) }
    }

    @Test
    fun englishTexts() {
        assertEquals("Start with an example", resources.getString(Tip.TemplatesIntro.content.title))
        assertEquals(
            "▶ starts a workout right away, +\u00A0makes your own template. Tap a template to see its exercises.",
            resources.getString(Tip.TemplatesIntro.content.text),
        )
        assertEquals("Calendar here or not", resources.getString(Tip.WeekToggle.content.title))
        assertEquals(
            "Tick each set: the rest timer starts by itself and keeps running on the Lock Screen.",
            resources.getString(Tip.Start.content.text),
        )
        assertEquals("Dots show how a day went", resources.getString(Tip.CalendarLegend.content.title))
    }

    @Test
    @Config(qualifiers = "ru")
    fun russianTexts() {
        assertEquals("Начните с примера", resources.getString(Tip.TemplatesIntro.content.title))
        assertEquals("Ещё действия", resources.getString(Tip.TemplateActions.content.title))
        assertEquals("Календарь здесь — по желанию", resources.getString(Tip.WeekToggle.content.title))
        assertEquals(
            "Неделю на этой вкладке можно включить или выключить: Настройки → Календарь в «Тренировках». " +
                "Вкладка «Календарь» останется.",
            resources.getString(Tip.WeekToggle.content.text),
        )
        assertEquals("Начать тренировку", resources.getString(Tip.Start.content.title))
        assertEquals("ⓘ объясняет цвета.", resources.getString(Tip.CalendarLegend.content.text))
    }

    @Test
    fun launchExtrasSetTheOverride() = runTest {
        val store = TipsStore.of(context)
        try {
            TipsStore.applyLaunchExtras(context, Intent())
            assertNull(store.state.first().testing)
            TipsStore.applyLaunchExtras(context, Intent().putExtra(TipsStore.EXTRA_HIDE_TIPS, true))
            assertEquals(TipsTesting.HideAll, store.state.first().testing)
            TipsStore.applyLaunchExtras(context, Intent().putExtra(TipsStore.EXTRA_SHOW_ALL_TIPS, true))
            assertEquals(TipsTesting.ShowAll(), store.state.first().testing)
        } finally {
            store.setTesting(hideTips = false, showAllTips = false)
        }
    }
}
