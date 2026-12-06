package io.github.personan1.trainingloop.ui.settings

import io.github.personan1.trainingloop.core.SoundSet
import kotlin.test.Test
import kotlin.test.assertEquals

class SettingsOptionsTest {
    @Test
    fun restChoicesGoFromHalfAMinuteToFiveMinutes() {
        assertEquals(listOf(30, 45, 60, 75, 90, 120, 150, 180, 240, 300), restChoices(90))
    }

    @Test
    fun aStoredRestOutsideTheListStaysSelectable() {
        assertEquals(listOf(30, 45, 60, 75, 90, 100, 120, 150, 180, 240, 300), restChoices(100))
        assertEquals(listOf(10, 30, 45, 60, 75, 90, 120, 150, 180, 240, 300), restChoices(10))
    }

    @Test
    fun soundChoicesAreOffThenEverySetInIosOrder() {
        assertEquals(listOf(null, SoundSet.Glass, SoundSet.Marimba, SoundSet.Note), SoundChoice.entries.map { it.set })
        assertEquals(SoundChoice.Off, SoundChoice.of(null))
        SoundSet.entries.forEach { assertEquals(it, SoundChoice.of(it).set) }
    }
}
