package io.github.personan1.trainingloop.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

/**
 * The iOS `SchemaV1` models as Room tables. Schema version 1; the JSON schema is exported to `app/schemas`.
 * A later change gets a new version and a migration (no destructive fallback).
 */
@Database(
    entities = [
        ExerciseEntity::class,
        TemplateEntity::class,
        WorkoutEntity::class,
        WorkoutEntryEntity::class,
        WorkoutSetEntity::class,
        SessionEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class TrainingLoopDatabase : RoomDatabase() {
    abstract fun exerciseDao(): ExerciseDao

    abstract fun templateDao(): TemplateDao

    abstract fun workoutDao(): WorkoutDao

    abstract fun sessionDao(): SessionDao

    companion object {
        const val FILE_NAME = "trainingloop.db"

        fun create(context: Context): TrainingLoopDatabase =
            Room.databaseBuilder(context.applicationContext, TrainingLoopDatabase::class.java, FILE_NAME).build()
    }
}
