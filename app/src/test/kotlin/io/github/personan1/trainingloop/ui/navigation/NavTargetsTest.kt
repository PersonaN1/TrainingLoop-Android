package io.github.personan1.trainingloop.ui.navigation

import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.MuscleGroup
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NavTargetsTest {
    @Test
    fun editorTargetsSurviveTheRoute() {
        val id = UUID.randomUUID()
        val targets = listOf(
            ExerciseEditorTarget.New(),
            ExerciseEditorTarget.New(MuscleGroup.Legs, Equipment.Barbell, "Squat"),
            ExerciseEditorTarget.Edit(id),
            ExerciseEditorTarget.Copy(id, "Squat (2)"),
        )
        targets.forEach { assertEquals(it, it.toRoute().toTarget()) }
    }

    @Test
    fun unknownRawValuesFallBackToTheDefaults() {
        val target = Route.ExerciseEditor(primaryGroup = "nope", equipment = "nope").toTarget()
        assertEquals(ExerciseEditorTarget.New(), target)
    }

    @Test
    fun pickerResultRoundTrips() {
        val ids = listOf(UUID.randomUUID(), UUID.randomUUID())
        val result = ExercisePickerResult("replace:x", ids.map(UUID::toString))
        val decoded = NavResults.decode(NavResults.encode(result))
        assertEquals(result, decoded)
        assertEquals(ids, decoded?.ids)
        assertNull(NavResults.decode("garbage"))
    }
}
