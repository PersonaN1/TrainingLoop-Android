package io.github.personan1.trainingloop.data

import androidx.room.TypeConverter
import java.time.Instant
import java.util.UUID
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Room column types:
 * - [UUID] is stored as the uppercase string Swift's `UUID.uuidString` gives, so IDs read the same as on iOS;
 *   any case is accepted back.
 * - [Instant] is stored as epoch milliseconds. Sub-millisecond precision is dropped: compare dates read back
 *   from the store, or truncate with [storedInstant] before comparing.
 * - `List<String>` (raw enum values) is stored as a JSON array.
 */
class Converters {
    @TypeConverter
    fun uuidToString(value: UUID?): String? = value?.toString()?.uppercase()

    @TypeConverter
    fun stringToUuid(value: String?): UUID? = value?.let(UUID::fromString)

    @TypeConverter
    fun instantToMillis(value: Instant?): Long? = value?.toEpochMilli()

    @TypeConverter
    fun millisToInstant(value: Long?): Instant? = value?.let(Instant::ofEpochMilli)

    @TypeConverter
    fun stringListToJson(value: List<String>?): String? = value?.let { json.encodeToString(stringList, it) }

    @TypeConverter
    fun jsonToStringList(value: String?): List<String>? = value?.let {
        try {
            json.decodeFromString(stringList, it)
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
        val stringList = ListSerializer(String.serializer())
    }
}

/** The value as the store keeps it (milliseconds), for comparing a fresh [Instant] with one read back. */
fun Instant.storedInstant(): Instant = Instant.ofEpochMilli(toEpochMilli())

/** The ID as stored (uppercase), for raw SQL or logs. */
val UUID.storedString: String get() = toString().uppercase()
