package io.github.personan1.trainingloop.ui.history

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.data.TEST_SDK
import io.github.personan1.trainingloop.data.day
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** History's texts in English and Russian. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class HistoryFormatTest {
    private val resources get() = ApplicationProvider.getApplicationContext<Context>().resources

    @Test
    fun englishTexts() {
        assertEquals("52 min", HistoryFormat.duration(resources, 52 * 60 + 30))
        assertTrue(HistoryFormat.duration(resources, 2 * 3600 + 38 * 60).let { "2" in it && "38" in it })
        assertEquals("4,220 kg", HistoryFormat.volume(resources, 4220.0, WeightUnit.Kg))
        assertEquals("no weight", HistoryFormat.volume(resources, 0.0, WeightUnit.Kg))
        assertEquals("36.4 t", HistoryFormat.totalVolume(resources, 36_400.0, WeightUnit.Kg))
        assertEquals("5.2", HistoryFormat.shortVolume(resources, 5_200.0, WeightUnit.Kg))
        val now = day(20)
        assertEquals("Today", HistoryFormat.day(resources, day(20, hour = 8), now, ZoneOffset.UTC))
        assertEquals("Yesterday", HistoryFormat.day(resources, day(19), now, ZoneOffset.UTC))
        assertEquals("1 record", resources.getQuantityString(R.plurals.history_records_count, 1, 1))
    }

    @Test
    @Config(qualifiers = "ru")
    fun russianTexts() {
        assertEquals("52 мин", HistoryFormat.duration(resources, 52 * 60))
        assertEquals("Сегодня", HistoryFormat.day(resources, day(20, hour = 8), day(20), ZoneOffset.UTC))
        assertEquals("Удалить 5 тренировок?", resources.getQuantityString(R.plurals.history_delete_selected, 5, 5))
        assertEquals("Удалить 2 тренировки?", resources.getQuantityString(R.plurals.history_delete_selected, 2, 2))
        val day = HistoryFormat.day(resources, day(12), day(20), ZoneOffset.UTC)
        assertTrue(day.first().isUpperCase() && "12" in day && "октябр" in day, day)
    }
}
