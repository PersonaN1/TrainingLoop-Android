package io.github.personan1.trainingloop.workout

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import io.github.personan1.trainingloop.core.ActiveWorkout
import io.github.personan1.trainingloop.core.CoreJson

/**
 * Where the workout in progress is kept between actions (SPEC D19, TECH T5): iOS writes `active-workout.json`
 * after every action; here it is one JSON value in the same iOS format ([CoreJson]). The History row with
 * `isActive = true` is not used, as on iOS: an unfinished workout never reaches the database.
 */
interface WorkoutSnapshotStore {
    /** The stored workout, or null when there is none or it can't be read. */
    fun read(): ActiveWorkout?

    fun write(workout: ActiveWorkout)

    fun clear()
}

/**
 * [WorkoutSnapshotStore] in the private `workout_snapshot` preferences, which the backup rules exclude: like
 * iOS, the running workout stays on the device. A value that can't be read is moved aside (iOS
 * `active-workout.unreadable.json`), so the next workout doesn't write over what may still be recovered.
 */
class PreferencesWorkoutSnapshotStore(context: Context) : WorkoutSnapshotStore {
    private val preferences = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override fun read(): ActiveWorkout? {
        val text = preferences.getString(KEY, null) ?: return null
        return try {
            CoreJson.decodeFromString(ActiveWorkout.serializer(), text)
        } catch (error: IllegalArgumentException) {
            // kotlinx.serialization's SerializationException is an IllegalArgumentException.
            Log.e(TAG, "The workout in progress can't be read", error)
            preferences.edit {
                putString(KEY_UNREADABLE, text)
                remove(KEY)
            }
            null
        }
    }

    override fun write(workout: ActiveWorkout) =
        preferences.edit { putString(KEY, CoreJson.encodeToString(ActiveWorkout.serializer(), workout)) }

    override fun clear() = preferences.edit { remove(KEY) }

    companion object {
        /** Excluded in `backup_rules.xml` and `data_extraction_rules.xml`. */
        const val FILE = "workout_snapshot"
        const val KEY = "activeWorkout"
        const val KEY_UNREADABLE = "activeWorkoutUnreadable"
        private const val TAG = "WorkoutSnapshotStore"
    }
}
