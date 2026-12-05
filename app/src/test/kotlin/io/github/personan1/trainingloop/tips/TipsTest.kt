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

/** The Exercises tips' rules (iOS Tips.swift): the merge tip waits for the statistics tip. */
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
}
