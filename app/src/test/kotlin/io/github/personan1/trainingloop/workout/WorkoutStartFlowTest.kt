package io.github.personan1.trainingloop.workout

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlinx.coroutines.test.runTest

class WorkoutStartFlowTest {
    private class FakeEnvironment(var needsPermission: Boolean = false, var restricted: Boolean = false) : StartEnvironment {
        var requested = 0

        override fun needsNotificationPermission() = needsPermission

        override fun markNotificationPermissionRequested() {
            requested++
            needsPermission = false
        }

        override fun isBackgroundRestricted() = restricted
    }

    private val template = StartRequest.Template(UUID.randomUUID())
    private val launched = mutableListOf<StartRequest>()
    private var permissionRequests = 0
    private var running = false

    private fun flow(environment: StartEnvironment, initial: StartProgress? = null) = WorkoutStartFlow(
        environment = environment,
        launch = { launched += it },
        requestNotificationPermission = { permissionRequests++ },
        isWorkoutRunning = { running },
        initial = initial,
    )

    @Test
    fun `decision order is permission, then warning, then start`() {
        fun decide(needs: Boolean, restricted: Boolean, permissionDone: Boolean = false, warningDone: Boolean = false) =
            decideStart(needs, restricted, permissionDone, warningDone)

        assertEquals(StartDecision.RequestPermission, decide(needs = true, restricted = true))
        assertEquals(StartDecision.WarnBackgroundRestricted, decide(needs = true, restricted = true, permissionDone = true))
        assertEquals(StartDecision.Start, decide(needs = true, restricted = true, permissionDone = true, warningDone = true))
        assertEquals(StartDecision.WarnBackgroundRestricted, decide(needs = false, restricted = true))
        assertEquals(StartDecision.Start, decide(needs = false, restricted = false))
    }

    @Test
    fun `starts at once when nothing is needed`() = runTest {
        val flow = flow(FakeEnvironment())

        flow.begin(template)

        assertEquals(listOf<StartRequest>(template), launched)
        assertNull(flow.progress.value)
        assertEquals(0, permissionRequests)
    }

    @Test
    fun `asks for the permission once and starts after any answer`() = runTest {
        val environment = FakeEnvironment(needsPermission = true)
        val flow = flow(environment)

        flow.begin(template)
        assertEquals(StartProgress(template, StartProgress.Stage.AwaitingPermission), flow.progress.value)
        assertEquals(1, permissionRequests)
        assertEquals(emptyList(), launched)

        flow.onNotificationPermissionResult()
        assertEquals(listOf<StartRequest>(template), launched)
        assertNull(flow.progress.value)

        flow.begin(StartRequest.Free)
        assertEquals(1, permissionRequests)
        assertEquals(listOf(template, StartRequest.Free), launched)
    }

    @Test
    fun `background restriction waits for confirmation`() = runTest {
        val flow = flow(FakeEnvironment(restricted = true))

        flow.begin(template)
        assertEquals(StartProgress(template, StartProgress.Stage.BackgroundWarning), flow.progress.value)
        assertEquals(emptyList(), launched)

        flow.confirmBackgroundWarning()
        assertEquals(listOf<StartRequest>(template), launched)
        assertNull(flow.progress.value)
    }

    @Test
    fun `permission then warning then start, for every kind of start`() = runTest {
        val requests = listOf(
            template,
            StartRequest.Session(UUID.randomUUID()),
            StartRequest.Repeat(UUID.randomUUID()),
            StartRequest.Free,
        )
        for (request in requests) {
            val flow = flow(FakeEnvironment(needsPermission = true, restricted = true))
            flow.begin(request)
            assertEquals(StartProgress.Stage.AwaitingPermission, flow.progress.value?.stage)
            flow.onNotificationPermissionResult()
            assertEquals(StartProgress(request, StartProgress.Stage.BackgroundWarning), flow.progress.value)
            flow.confirmBackgroundWarning()
        }

        assertEquals(requests, launched)
    }

    @Test
    fun `cancelling the warning starts nothing`() = runTest {
        val flow = flow(FakeEnvironment(restricted = true))

        flow.begin(template)
        flow.cancel()
        flow.confirmBackgroundWarning()

        assertEquals(emptyList(), launched)
        assertNull(flow.progress.value)
    }

    @Test
    fun `a stale permission result is ignored`() = runTest {
        val flow = flow(FakeEnvironment(restricted = true))

        flow.onNotificationPermissionResult()
        flow.begin(template)
        flow.onNotificationPermissionResult()

        assertEquals(StartProgress(template, StartProgress.Stage.BackgroundWarning), flow.progress.value)
        assertEquals(emptyList(), launched)
    }

    @Test
    fun `a running workout is presented without the steps`() = runTest {
        val environment = FakeEnvironment(needsPermission = true, restricted = true)
        val flow = flow(environment)
        running = true

        flow.begin(template)

        assertEquals(listOf<StartRequest>(template), launched)
        assertEquals(0, permissionRequests)
        assertEquals(0, environment.requested)
        assertNull(flow.progress.value)
    }

    @Test
    fun `an unfinished start can be restored`() = runTest {
        val session = StartRequest.Session(UUID.randomUUID())
        val restored = flow(FakeEnvironment(), StartProgress(session, StartProgress.Stage.AwaitingPermission))

        restored.onNotificationPermissionResult()

        assertEquals(listOf<StartRequest>(session), launched)
    }

    @Test
    fun `progress survives serialization`() {
        val progress = listOf(
            StartProgress(template, StartProgress.Stage.AwaitingPermission),
            StartProgress(StartRequest.Free, StartProgress.Stage.BackgroundWarning),
        )
        for (original in progress) {
            val bytes = ByteArrayOutputStream().also { ObjectOutputStream(it).use { out -> out.writeObject(original) } }
            val copy = ObjectInputStream(ByteArrayInputStream(bytes.toByteArray())).use { it.readObject() }
            assertEquals(original, copy)
        }
        val free = StartProgress(StartRequest.Free, StartProgress.Stage.BackgroundWarning)
        val bytes = ByteArrayOutputStream().also { ObjectOutputStream(it).use { out -> out.writeObject(free) } }
        val copy = ObjectInputStream(ByteArrayInputStream(bytes.toByteArray())).use { it.readObject() } as StartProgress
        assertSame(StartRequest.Free, copy.request)
    }
}
