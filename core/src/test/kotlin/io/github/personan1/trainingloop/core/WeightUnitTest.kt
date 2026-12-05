package io.github.personan1.trainingloop.core

import kotlin.test.Test
import kotlin.test.assertEquals

class WeightUnitTest {
    @Test
    fun kilogramsPassThrough() {
        assertEquals(62.5, WeightUnit.Kg.fromKilograms(62.5))
        assertEquals(62.5, WeightUnit.Kg.toKilograms(62.5))
    }

    @Test
    fun poundsRoundTripWithoutLoss() {
        val pounds = WeightUnit.Lb.fromKilograms(100.0)
        assertClose(220.462, pounds, 0.001)
        assertClose(100.0, WeightUnit.Lb.toKilograms(pounds), 1e-9)
    }
}
