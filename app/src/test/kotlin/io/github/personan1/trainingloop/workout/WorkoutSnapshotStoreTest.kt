package io.github.personan1.trainingloop.workout

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.personan1.trainingloop.core.ActiveWorkout
import io.github.personan1.trainingloop.core.PlannedSet
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.data.TEST_SDK
import java.util.Locale
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class WorkoutSnapshotStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val preferences get() = context.getSharedPreferences(PreferencesWorkoutSnapshotStore.FILE, Context.MODE_PRIVATE)

    private val workout = ActiveWorkout(
        name = "Legs",
        startedAt = BASE,
        items = listOf(
            ActiveWorkout.Item.Exercise(
                ActiveWorkout.newExercise(UUID.randomUUID(), restSeconds = 90, previous = listOf(PlannedSet(reps = 5, weightKg = 60.0))),
            ),
        ),
        rest = ActiveWorkout.Rest(endsAt = BASE.plusSeconds(90), totalSeconds = 90, pausedLeft = 12.5),
        setTimer = ActiveWorkout.SetTimer(setID = UUID.randomUUID(), startedAt = BASE, targetSeconds = 60),
    )

    @Test
    fun keepsTheWorkoutInTheIosFormat() {
        val store = PreferencesWorkoutSnapshotStore(context)
        assertNull(store.read())
        store.write(workout)
        assertEquals(workout, PreferencesWorkoutSnapshotStore(context).read())
        // Swift's `JSONEncoder` shape: dates as seconds since 2001, enum cases keyed with `_0`.
        val text = preferences.getString(PreferencesWorkoutSnapshotStore.KEY, null).orEmpty()
        assert(text.contains("\"exercise\":{\"_0\":"))
        store.clear()
        assertNull(store.read())
    }

    @Test
    fun unreadableWorkoutIsKeptAside() {
        preferences.edit().putString(PreferencesWorkoutSnapshotStore.KEY, "{\"name\":").commit()
        val store = PreferencesWorkoutSnapshotStore(context)
        assertNull(store.read())
        assertEquals("{\"name\":", preferences.getString(PreferencesWorkoutSnapshotStore.KEY_UNREADABLE, null))
        assertNull(preferences.getString(PreferencesWorkoutSnapshotStore.KEY, null))
        // The next workout is stored as usual.
        store.write(workout)
        assertEquals(workout, store.read())
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class WorkoutTextsTest {
    private val texts = ResourceWorkoutTexts(ApplicationProvider.getApplicationContext())

    @Test
    fun englishTexts() {
        assertEquals("Free Workout", texts.freeWorkoutName())
        assertEquals("Superset · next Pull-ups", texts.supersetNext("Pull-ups"))
        assertEquals("L a · R b", texts.splitPlan("a", "b"))
        assertEquals("45 s", texts.seconds(45))
        assertEquals("62.5 kg", texts.weight(62.5, WeightUnit.Kg))
        assertEquals("132.28 lb", texts.weight(60.0, WeightUnit.Lb))
    }

    @Test
    @Config(qualifiers = "ru")
    fun russianTexts() {
        assertEquals("Свободная тренировка", texts.freeWorkoutName())
        assertEquals("Л a · П b", texts.splitPlan("a", "b"))
        assertEquals("45 с", texts.seconds(45))
    }

    @Test
    fun weightNumbersHaveUpToTwoDecimals() {
        assertEquals("2.68", formatWeightNumber(2.675, Locale.US))
        assertEquals("1,000", formatWeightNumber(1000.0, Locale.US))
        assertEquals("62,5", formatWeightNumber(62.5, Locale.forLanguageTag("ru")))
        assertEquals("60", formatWeightNumber(60.0, Locale.US))
    }
}
