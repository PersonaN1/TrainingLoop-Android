package io.github.personan1.trainingloop.core

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID

/**
 * Name-based UUID (RFC 9562 version 5): the same name always gives the same ID, on every device and in every
 * app version. Port of iOS `UUID.stable(_:namespace:)`; the IDs of built-in exercises match the iOS app.
 */
fun stableUuid(name: String, namespace: UUID): UUID {
    val namespaceBytes = ByteBuffer.allocate(16)
        .putLong(namespace.mostSignificantBits)
        .putLong(namespace.leastSignificantBits)
        .array()
    val bytes = MessageDigest.getInstance("SHA-1").digest(namespaceBytes + name.toByteArray(Charsets.UTF_8)).copyOf(16)
    bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x50).toByte()
    bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte()
    val buffer = ByteBuffer.wrap(bytes)
    return UUID(buffer.long, buffer.long)
}
