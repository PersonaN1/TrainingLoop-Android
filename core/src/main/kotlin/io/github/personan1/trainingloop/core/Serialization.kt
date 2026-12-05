package io.github.personan1.trainingloop.core

import java.time.Instant
import java.util.UUID
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json

/**
 * Matches Swift `JSONEncoder`/`JSONDecoder` defaults: nil optionals are omitted, unknown keys are ignored.
 * Every stored JSON value of :core (templates, the running workout) goes through it.
 */
val CoreJson: Json = Json {
    encodeDefaults = true
    explicitNulls = false
    ignoreUnknownKeys = true
}

/** Swift `UUID` encodes as an uppercase string; any case is accepted on decode. */
object UuidSerializer : KSerializer<UUID> {
    override val descriptor = PrimitiveSerialDescriptor("io.github.personan1.trainingloop.core.UUID", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: UUID) = encoder.encodeString(value.toString().uppercase())

    override fun deserialize(decoder: Decoder): UUID = UUID.fromString(decoder.decodeString())
}

/**
 * Swift `Date` with the default `JSONEncoder` strategy: seconds since 2001-01-01 00:00:00 UTC as a number.
 */
object AppleDateSerializer : KSerializer<Instant> {
    /** 2001-01-01T00:00:00Z, Foundation's reference date. */
    val referenceDate: Instant = Instant.ofEpochSecond(978_307_200)

    override val descriptor =
        PrimitiveSerialDescriptor("io.github.personan1.trainingloop.core.AppleDate", PrimitiveKind.DOUBLE)

    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeDouble(toReferenceSeconds(value))

    override fun deserialize(decoder: Decoder): Instant = fromReferenceSeconds(decoder.decodeDouble())

    fun toReferenceSeconds(value: Instant): Double =
        (value.epochSecond - referenceDate.epochSecond).toDouble() + value.nano / 1_000_000_000.0

    fun fromReferenceSeconds(seconds: Double): Instant {
        val whole = Math.floor(seconds).toLong()
        val nanos = Math.round((seconds - whole) * 1_000_000_000.0)
        return referenceDate.plusSeconds(whole).plusNanos(nanos)
    }
}
