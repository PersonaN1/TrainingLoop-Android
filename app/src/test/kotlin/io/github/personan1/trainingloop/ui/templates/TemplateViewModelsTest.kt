package io.github.personan1.trainingloop.ui.templates

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.personan1.trainingloop.data.AppSettingsValues
import io.github.personan1.trainingloop.data.RepositoryHarness
import io.github.personan1.trainingloop.data.TEST_SDK
import io.github.personan1.trainingloop.data.TemplateRepository
import io.github.personan1.trainingloop.data.contents
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The list and editor view models over an in-memory database. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class TemplateViewModelsTest {
    private lateinit var h: RepositoryHarness
    private val store = ViewModelStore()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        h = RepositoryHarness()
    }

    @AfterTest
    fun tearDown() {
        store.clear()
        h.close()
        Dispatchers.resetMain()
    }

    private inline fun <reified T : ViewModel> create(noinline make: () -> T): T =
        ViewModelProvider.create(store, viewModelFactory { initializer { make() } })[T::class.java.name + store.keys().size, T::class]

    private suspend fun <T> Flow<T>.await(predicate: (T) -> Boolean): T = withTimeout(5_000) { first(predicate) }

    private fun editor(templates: TemplateRepository = h.templates, id: java.util.UUID? = null) = create {
        TemplateEditorViewModel(id, templates, h.exercises, h.history, flowOf(AppSettingsValues(defaultRestSeconds = 75)), "New Workout")
    }

    // ---- Editor ----

    @Test
    fun newTemplateSavesWithDefaultName() = runBlocking {
        val squat = h.exercise("Squat")
        val vm = editor()
        assertFalse(vm.state.value.canSave)
        vm.applyPick(PickerTarget.Add.requestKey, listOf(squat.id))
        val state = vm.state.await { it.draft.items.isNotEmpty() }
        assertTrue(state.hasChanges)
        assertEquals(75, state.draft.exercises.single().restSeconds)
        vm.save()
        vm.closeEvents.await { true }
        val saved = h.templates.getAll().single()
        assertEquals("New Workout", saved.name)
        assertEquals(squat.id, saved.definition.exercises.single().exerciseID)
    }

    @Test
    fun existingTemplateLoadsAndTracksChanges() = runBlocking {
        val squat = h.exercise("Squat")
        val template = h.templates.save(null, "Legs", contents(squat.id, 100.0, sets = 2), "New Workout")!!
        val vm = editor(id = template.id)
        val loaded = vm.state.await { it.loaded }
        assertEquals("Legs", loaded.name)
        assertFalse(loaded.hasChanges)
        vm.setName("Legs day")
        assertTrue(vm.state.value.hasChanges)
        vm.setName("Legs")
        val item = vm.state.value.draft.exercises.single()
        vm.addSet(item.id)
        assertEquals(3, vm.state.value.draft.exercises.single().sets.size)
        assertTrue(vm.state.value.hasChanges)
        vm.openSet(item.id, 2)
        vm.saveSet(null)
        assertFalse(vm.state.value.hasChanges)
        assertEquals(null, vm.state.value.setEditing)
    }

    @Test
    fun missingTemplateCloses() = runBlocking {
        val vm = editor(id = java.util.UUID.randomUUID())
        vm.closeEvents.await { true }
        assertFalse(vm.state.value.loaded)
    }

    @Test
    fun newTemplateAtTheLimitIsRefused() = runBlocking {
        val squat = h.exercise("Squat")
        val limited = TemplateRepository(h.db, maxTemplates = 1)
        limited.save(null, "Legs", contents(squat.id, 100.0), "New Workout")
        val vm = editor(templates = limited)
        vm.applyPick(PickerTarget.Add.requestKey, listOf(squat.id))
        vm.state.await { it.draft.items.isNotEmpty() }
        vm.save()
        vm.state.await { it.limitReached }
        assertEquals(1, limited.count())
        vm.dismissLimit()
        assertFalse(vm.state.value.limitReached)
    }

    @Test
    fun selectModeMergesAndSplits() = runBlocking {
        val squat = h.exercise("Squat")
        val press = h.exercise("Press")
        val vm = editor()
        vm.applyPick(PickerTarget.Add.requestKey, listOf(squat.id, press.id))
        val ids = vm.state.await { it.draft.items.size == 2 }.draft.exercises.map { it.id }
        vm.startSelecting()
        vm.toggleSelected(ids[0])
        vm.merge()
        assertEquals(io.github.personan1.trainingloop.core.MergeError.NotContiguous, vm.state.value.mergeError)
        vm.dismissMergeError()
        vm.toggleSelected(ids[1])
        vm.merge()
        val merged = vm.state.value
        assertFalse(merged.selecting)
        val superset = (merged.draft.items.single() as io.github.personan1.trainingloop.core.TemplateItem.Superset).superset
        vm.openRest(RestKind.After(superset.id))
        vm.saveRest(120)
        assertEquals(120, vm.restSeconds(RestKind.After(superset.id)))
        vm.splitSuperset(superset.id)
        assertEquals(2, vm.state.value.draft.items.size)
    }

    // ---- List ----

    private fun list() = create { TemplateListViewModel(h.templates, h.exercises) }

    @Test
    fun listDuplicatesDeletesAndReorders() = runBlocking {
        val squat = h.exercise("Squat")
        val a = h.templates.save(null, "A", contents(squat.id, 100.0), "New Workout")!!
        val b = h.templates.save(null, "B", contents(squat.id, 100.0), "New Workout")!!
        val vm = list()
        vm.state.await { it.templates?.size == 2 }

        vm.duplicate(a.id)
        val three = vm.state.await { it.templates?.size == 3 }
        assertEquals(listOf("A", "A (2)", "B"), three.templates!!.map { it.name })

        vm.move(b.id, a.id)
        vm.saveOrder()
        vm.state.await { it.templates!!.first().id == b.id }
        // The list shows the drag order at once; the save to Room lands a moment later.
        kotlinx.coroutines.withTimeout(10_000) {
            while (h.templates.getAll().first().id != b.id) kotlinx.coroutines.delay(10)
        }

        vm.requestDelete(a.id)
        vm.state.await { it.pendingDelete?.id == a.id }
        vm.confirmDelete()
        val left = vm.state.await { it.templates?.size == 2 }
        assertFalse(left.templates!!.any { it.id == a.id })
    }

    @Test
    fun listDuplicateAtTheLimitExplains() = runBlocking {
        val squat = h.exercise("Squat")
        val limited = TemplateRepository(h.db, maxTemplates = 1)
        val a = limited.save(null, "A", contents(squat.id, 100.0), "New Workout")!!
        val vm = create { TemplateListViewModel(limited, h.exercises) }
        vm.state.await { it.templates?.size == 1 }
        vm.duplicate(a.id)
        vm.state.await { it.limitReached }
        assertEquals(1, limited.count())
    }
}
