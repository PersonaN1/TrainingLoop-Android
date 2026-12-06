package io.github.personan1.trainingloop.tips

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.rules.TemporaryFolder

/** The tips' rules (iOS Tips.swift, SPEC D25): chains, flags, the store and the launch overrides. */
class TipsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store by lazy {
        TipsStore(PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "tips.preferences_pb") })
    }

    @AfterTest
    fun tearDown() = scope.cancel()

    @Test
    fun mergeTipFollowsTheStatsTip() {
        val fresh = TipsState()
        assertTrue(fresh.isEligible(Tip.ExerciseStats))
        assertTrue(fresh.isEligible(Tip.ExerciseTypes))
        assertFalse(fresh.isEligible(Tip.MergeExercises))

        val statsDone = fresh.dismiss(Tip.ExerciseStats)
        assertFalse(statsDone.isEligible(Tip.ExerciseStats))
        assertTrue(statsDone.isEligible(Tip.MergeExercises))
        assertFalse(statsDone.dismiss(Tip.MergeExercises).isEligible(Tip.MergeExercises))
        // Closing another tip doesn't unlock the merge tip.
        assertFalse(fresh.dismiss(Tip.ExerciseTypes).isEligible(Tip.MergeExercises))
    }

    @Test
    fun shareHistoryTipShowsUntilClosed() {
        val fresh = TipsState()
        assertTrue(fresh.isEligible(Tip.ShareHistory))
        assertFalse(fresh.dismiss(Tip.ShareHistory).isEligible(Tip.ShareHistory))
        // Independent of the exercise tips.
        assertTrue(fresh.dismiss(Tip.ExerciseStats).isEligible(Tip.ShareHistory))
    }

    @Test
    fun storeKeepsTheStateAndShowsTipsAgain() = runTest {
        assertEquals(TipsState(), store.state.first())
        store.dismiss(Tip.ExerciseStats)
        val state = store.state.first()
        assertTrue(state.isEligible(Tip.MergeExercises))
        assertFalse(state.isEligible(Tip.ExerciseStats))
        store.showAgain()
        assertEquals(TipsState(), store.state.first())
    }

    @Test
    fun templateActionsTipNeedsTheIntroAndAnOpenedTemplate() {
        val fresh = TipsState()
        assertTrue(fresh.isEligible(Tip.TemplatesIntro))
        assertFalse(fresh.isEligible(Tip.TemplateActions))
        // Opening a template alone isn't enough, nor is closing the intro alone.
        assertFalse(fresh.openedTemplate().isEligible(Tip.TemplateActions))
        val introDone = fresh.dismiss(Tip.TemplatesIntro)
        assertTrue(introDone.introDone)
        assertFalse(introDone.isEligible(Tip.TemplatesIntro))
        assertFalse(introDone.isEligible(Tip.TemplateActions))
        val both = introDone.openedTemplate()
        assertTrue(both.isEligible(Tip.TemplateActions))
        // Either order works.
        assertTrue(fresh.openedTemplate().dismiss(Tip.TemplatesIntro).isEligible(Tip.TemplateActions))
        assertFalse(both.dismiss(Tip.TemplateActions).isEligible(Tip.TemplateActions))
    }

    @Test
    fun weekToggleTipFollowsTheIntroOnly() {
        val fresh = TipsState()
        assertFalse(fresh.isEligible(Tip.WeekToggle))
        val introDone = fresh.dismiss(Tip.TemplatesIntro)
        assertTrue(introDone.isEligible(Tip.WeekToggle))
        assertEquals(listOf(Tip.WeekToggle), introDone.eligibleOf(Tip.TemplatesIntro, Tip.TemplateActions, Tip.WeekToggle))
        assertEquals(
            listOf(Tip.TemplateActions, Tip.WeekToggle),
            introDone.openedTemplate().eligibleOf(Tip.TemplatesIntro, Tip.TemplateActions, Tip.WeekToggle),
        )
        // The setting toggled (or ✕): gone.
        assertFalse(introDone.dismiss(Tip.WeekToggle).isEligible(Tip.WeekToggle))
        // Other tips don't unlock it.
        assertFalse(fresh.dismiss(Tip.ExerciseStats).dismiss(Tip.Start).isEligible(Tip.WeekToggle))
    }

    @Test
    fun tipsWithoutRulesShowUntilClosed() {
        val fresh = TipsState()
        for (tip in listOf(Tip.Start, Tip.CalendarLegend, Tip.SplitSet, Tip.History, Tip.ExerciseTypes)) {
            assertTrue(fresh.isEligible(tip), tip.name)
            val closed = fresh.dismiss(tip)
            assertFalse(closed.isEligible(tip), tip.name)
            assertTrue(closed.isDone(tip), tip.name)
            // Closing one doesn't touch the chains' flags.
            assertFalse(closed.introDone || closed.statsTipDone, tip.name)
        }
    }

    @Test
    fun idsAreTheIosOnes() {
        assertEquals(
            listOf(
                "templatesIntro", "templateActions", "weekToggle", "start", "calendarLegend", "exerciseStats",
                "mergeExercises", "exerciseTypes", "shareHistory", "splitSet", "history",
            ),
            Tip.entries.map { it.id },
        )
    }

    @Test
    fun hideAllHidesEveryTip() {
        val hidden = TipsState(testing = TipsTesting.HideAll)
        Tip.entries.forEach { assertFalse(hidden.isEligible(it), it.name) }
    }

    @Test
    fun showAllShowsEveryTipUntilClosedInThisRun() {
        // Rules and earlier closes don't matter.
        val shown = TipsState(dismissed = setOf(Tip.Start.id), testing = TipsTesting.ShowAll())
        Tip.entries.forEach { assertTrue(shown.isEligible(it), it.name) }
        assertFalse(shown.isDone(Tip.Start))
        val closed = shown.dismiss(Tip.Start)
        assertFalse(closed.isEligible(Tip.Start))
        assertTrue(closed.isDone(Tip.Start))
        assertTrue(closed.isEligible(Tip.History))
    }

    @Test
    fun storeKeepsTheTemplateFlagsAndShowsTipsAgain() = runTest {
        store.dismiss(Tip.TemplatesIntro)
        store.openedTemplate()
        val state = store.state.first()
        assertTrue(state.introDone)
        assertTrue(state.openedTemplate)
        assertTrue(state.isEligible(Tip.TemplateActions))
        assertTrue(state.isEligible(Tip.WeekToggle))
        store.showAgain()
        assertEquals(TipsState(), store.state.first())
        assertTrue(store.state.first().isEligible(Tip.TemplatesIntro))
    }

    @Test
    fun storeAppliesTheLaunchOverrideWithoutStoringIt() = runTest {
        store.dismiss(Tip.Start)
        store.setTesting(hideTips = true, showAllTips = false)
        assertFalse(store.state.first().isEligible(Tip.History))

        // With both, every tip shows, as on iOS.
        store.setTesting(hideTips = true, showAllTips = true)
        assertTrue(store.state.first().isEligible(Tip.Start))
        store.dismiss(Tip.History)
        val afterClose = store.state.first()
        assertFalse(afterClose.isEligible(Tip.History))
        assertTrue(afterClose.isEligible(Tip.Start))
        assertTrue(Tip.History.id in afterClose.dismissed)

        store.setTesting(hideTips = false, showAllTips = false)
        val normal = store.state.first()
        assertFalse(normal.isEligible(Tip.Start))
        assertTrue(normal.isEligible(Tip.TemplatesIntro))
        // The override itself is not persisted.
        assertEquals(null, normal.testing)
    }

    private fun TipsState.eligibleOf(vararg tips: Tip) = tips.filter(::isEligible)
}
