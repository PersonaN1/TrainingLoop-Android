package io.github.personan1.trainingloop.ui.templates

import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.WeightUnit
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The set sheet's working copy (iOS SetSheet): values per measure, the weight field, L/R split. */
class SetSheetDraftTest {
    private fun draft(set: PlannedSet, measure: Measure = Measure.Reps, weighted: Boolean = true, bothSides: Boolean = false, isDone: Boolean = false) =
        SetSheetDraft.of(set, measure, weighted, isDone, bothSides, WeightUnit.Kg, Locale.US)

    @Test
    fun repsAndWeightRoundTrip() {
        val sheet = draft(PlannedSet(reps = 8, weightKg = 62.5))
        assertEquals("62.5", sheet.left.weightText)
        assertEquals(PlannedSet(reps = 8, weightKg = 62.5), sheet.result(WeightUnit.Kg))
    }

    @Test
    fun emptyWeightIsNoWeightAndUnweightedDropsIt() {
        assertNull(draft(PlannedSet(reps = 8)).result(WeightUnit.Kg).weightKg)
        assertNull(draft(PlannedSet(reps = 8, weightKg = 40.0), weighted = false).result(WeightUnit.Kg).weightKg)
    }

    @Test
    fun newSetDefaults() {
        val time = draft(PlannedSet(), Measure.Time)
        assertEquals(PlannedSet(seconds = 45), time.result(WeightUnit.Kg))
        assertEquals(10, draft(PlannedSet()).left.reps)
    }

    @Test
    fun repsInSetTimePlanTimeOnlyUntilDone() {
        val planned = draft(PlannedSet(reps = 12, seconds = 60), Measure.RepsAndTime)
        assertEquals(PlannedSet(seconds = 60), planned.result(WeightUnit.Kg))
        val done = draft(PlannedSet(reps = 12, seconds = 60), Measure.RepsAndTime, isDone = true)
        assertEquals(PlannedSet(reps = 12, seconds = 60), done.result(WeightUnit.Kg))
    }

    @Test
    fun limits() {
        val sheet = draft(PlannedSet(reps = 5))
        assertTrue(sheet.isValid)
        assertFalse(sheet.copy(left = sheet.left.copy(reps = 0)).isValid)
        assertEquals(999, sheet.left.withReps(5000).reps)
        assertEquals(1, sheet.left.withReps(-3).reps)
        val time = draft(PlannedSet(seconds = 30), Measure.Time)
        assertFalse(time.copy(left = time.left.copy(minutes = 60, seconds = 0)).isValid)
        assertFalse(time.copy(left = time.left.copy(minutes = 0, seconds = 0)).isValid)
        assertTrue(time.copy(left = time.left.copy(minutes = 59, seconds = 59)).isValid)
    }

    @Test
    fun splitSidesKeepTheRight() {
        val sheet = draft(PlannedSet(reps = 10), bothSides = true)
        assertFalse(sheet.isSplit)
        val split = sheet.copy(isSplit = true, right = sheet.right.copy(reps = 7))
        val result = split.result(WeightUnit.Kg)
        assertTrue(result.bothSides)
        assertEquals(10, result.reps)
        assertEquals(7, result.right?.reps)
        // Reopened, a split set starts split.
        assertTrue(draft(result, bothSides = true).isSplit)
        assertEquals(7, draft(result, bothSides = true).right.reps)
        // An invalid right side blocks Done only while split.
        assertFalse(split.copy(right = split.right.copy(reps = 0)).isValid)
        assertTrue(split.copy(isSplit = false, right = split.right.copy(reps = 0)).isValid)
    }

    @Test
    fun weightField() {
        assertEquals("1102.5", SideInput.weightFieldText(1102.5, WeightUnit.Kg, Locale.US))
        assertEquals("62,5", SideInput.weightFieldText(62.5, WeightUnit.Kg, Locale.GERMANY))
        assertEquals("60", SideInput.weightFieldText(60.0, WeightUnit.Kg, Locale.US))
        assertTrue(SideInput.acceptsWeightText("62,5"))
        assertTrue(SideInput.acceptsWeightText(""))
        assertFalse(SideInput.acceptsWeightText("6.2.5"))
        assertFalse(SideInput.acceptsWeightText("-5"))
        assertFalse(SideInput.acceptsWeightText("12345678"))
    }

    @Test
    fun savedStateKeepsWhatWasTyped() {
        val sheet = draft(PlannedSet(reps = 8, weightKg = 40.0), Measure.RepsAndTime, bothSides = true, isDone = true)
        val edited = sheet.copy(
            isSplit = true,
            left = sheet.left.copy(reps = 12, weightText = "62.5"),
            right = sheet.right.copy(minutes = 1, seconds = 30),
        )
        assertEquals(edited, SetSheetDraft.fromSaveable(edited.toSaveable()))
    }
}
