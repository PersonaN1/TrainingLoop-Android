package io.github.personan1.trainingloop

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import androidx.test.core.app.ApplicationProvider
import io.github.personan1.trainingloop.data.TEST_SDK
import io.github.personan1.trainingloop.workout.WorkoutNotification
import io.github.personan1.trainingloop.workout.WorkoutService
import io.github.personan1.trainingloop.workout.WorkoutServiceHost
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The workout runtime wired into the app: the host, the container's one controller, the manifest and the activity. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
// Its own Robolectric sandbox (a graphics mode no other test uses): the real application seeds the process-wide
// settings DataStore here, which would otherwise make AppContainerTest's "fresh install" see the examples flag.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WorkoutWiringTest {
    private val app = ApplicationProvider.getApplicationContext<TrainingLoopApplication>()

    @After
    fun tearDown() {
        app.container.workout.discard()
        // The launch seeding is done before the database closes.
        runBlocking { app.container.initialization.await() }
        app.container.database.close()
    }

    @Test
    fun theApplicationHostsTheContainersController() {
        val host: WorkoutServiceHost = app
        assertSame(app.container.workout, host.workoutController)
        assertSame(app.container.workout, host.workoutController, "one controller per process")
    }

    @Test
    fun theServiceIsDeclaredAsASpecialUseForegroundService() {
        val info = app.packageManager.getServiceInfo(
            ComponentName(app, WorkoutService::class.java),
            PackageManager.GET_META_DATA,
        )
        assertFalse(info.exported)
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE, info.foregroundServiceType)
        val permissions = app.packageManager
            .getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toSet()
        for (permission in listOf(
            "android.permission.FOREGROUND_SERVICE",
            "android.permission.FOREGROUND_SERVICE_SPECIAL_USE",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.WAKE_LOCK",
            "android.permission.VIBRATE",
        )) {
            assertTrue(permission in permissions, permission)
        }
    }

    @Test
    fun startingAWorkoutStartsTheService() {
        assertTrue(app.container.workout.startFree())
        val started = assertNotNull(shadowOf(app).nextStartedService)
        assertEquals(WorkoutService::class.java.name, started.component?.className)
    }

    @Test
    fun theNotificationTapOpensTheRunningWorkout() {
        val controller = app.container.workout
        assertTrue(controller.startFree())
        controller.setPresented(false)
        val intent = Intent(app, MainActivity::class.java).putExtra(WorkoutNotification.EXTRA_OPEN_WORKOUT, true)
        Robolectric.buildActivity(MainActivity::class.java, intent).setup().use {
            assertTrue(controller.state.value.isPresented)
            controller.setPresented(false)
            it.newIntent(intent)
            assertTrue(controller.state.value.isPresented, "again from onNewIntent (singleTask)")
        }
    }
}
