package io.github.personan1.trainingloop.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class OneRepMaxTest {
    @Test
    fun epleyFormula() {
        // DESIGN V7 example: 75 kg × 5 → 87.5 kg.
        val estimate = assertNotNull(OneRepMax.estimate(weightKg = 75.0, reps = 5))
        assertClose(87.5, estimate, 0.0001)
    }

    @Test
    fun singleRepIsTheLiftedWeight() {
        assertEquals(100.0, OneRepMax.estimate(weightKg = 100.0, reps = 1))
    }

    @Test
    fun twelveRepsIsTheLimit() {
        val estimate = assertNotNull(OneRepMax.estimate(weightKg = 60.0, reps = 12))
        assertClose(84.0, estimate, 0.0001)
        assertNull(OneRepMax.estimate(weightKg = 60.0, reps = 13))
    }

    @Test
    fun noEstimateWithoutWeightOrReps() {
        for ((weightKg, reps) in listOf(0.0 to 5, -5.0 to 5, 50.0 to 0, 50.0 to -1)) {
            assertNull(OneRepMax.estimate(weightKg = weightKg, reps = reps), "$weightKg × $reps")
        }
    }
}
