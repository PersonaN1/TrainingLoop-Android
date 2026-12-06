package io.github.personan1.trainingloop.ui.workout

import io.github.personan1.trainingloop.core.SetRanges
import io.github.personan1.trainingloop.core.WeightInput
import io.github.personan1.trainingloop.core.WeightUnit
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The set row's value fields (iOS `TextField(value:format:)`): what is typed stays while typing, and the stored,
 * clamped, rounded value shows once editing ends, with the locale's decimal separator.
 */
class ValueFieldTextTest {
    private val russian = Locale.forLanguageTag("ru-RU")

    /** What a weight field shows after [typed] is entered and stored. */
    private fun weight(typed: String, focused: Boolean, locale: Locale = russian, unit: WeightUnit = WeightUnit.Kg): String {
        val stored = weightFieldText(WeightInput.kilograms(typed, unit), unit, locale)
        return valueFieldText(typed, stored, focused) { a, b -> WeightInput.kilograms(a, unit) == WeightInput.kilograms(b, unit) }
    }

    /** The same for a whole-number field clamped to [range]. */
    private fun int(typed: String, focused: Boolean, range: IntRange): String {
        val parse = { text: String -> text.toIntOrNull()?.coerceIn(range) }
        val stored = parse(typed)?.toString().orEmpty()
        return valueFieldText(typed, stored, focused) { a, b -> parse(a) == parse(b) }
    }

    @Test
    fun weightKeepsTheTypedTextWhileTyping() {
        assertEquals("9999.99", weight("9999.99", focused = true))
        assertEquals("62,", weight("62,", focused = true))
        assertEquals("22.33", weight("22.33", focused = true))
    }

    @Test
    fun weightShowsTheStoredValueOnceEditingEnds() {
        assertEquals("999,75", weight("9999.99", focused = false))
        assertEquals("22,25", weight("22.33", focused = false))
        assertEquals("22,5", weight("22.5", focused = false))
        assertEquals("62", weight("62,", focused = false))
        assertEquals("22.5", weight("22,5", focused = false, locale = Locale.US))
        assertEquals("", weight("", focused = false), "empty stays empty: the suggestion shows")
        assertEquals("", weight(".", focused = false), "no number: nothing is stored")
    }

    @Test
    fun aValueChangedElsewhereReplacesTheTypedText() {
        // A tick or a split stored another value while the field still has focus.
        val shown = valueFieldText("22.5", weightFieldText(30.0, WeightUnit.Kg, russian), focused = true) { a, b ->
            WeightInput.kilograms(a, WeightUnit.Kg) == WeightInput.kilograms(b, WeightUnit.Kg)
        }
        assertEquals("30", shown)
    }

    @Test
    fun wholeNumbersShowTheClampedValueOnceEditingEnds() {
        assertEquals("0", int("0", focused = true, range = SetRanges.reps))
        assertEquals("1", int("0", focused = false, range = SetRanges.reps))
        assertEquals(SetRanges.seconds.last.toString(), int("5000", focused = false, range = SetRanges.seconds))
    }
}
