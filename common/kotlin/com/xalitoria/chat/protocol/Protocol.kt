package com.xalitoria.chat.protocol

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Collections
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs

/**
 * Seals a [Message] for the plugin channel and opens one that arrived.
 *
 * Anything a client can send to a plugin channel reaches the plugins too, and these messages change config and run
 * console commands, so each travels in a `SIGNED` frame: `UTF "SIGNED"`, the 32-byte HMAC-SHA256 of
 * `[timestamp (8) | nonce (8) | message]`, followed by that timestamp, nonce, and message. Frames older/newer than
 * [MAX_SKEW_MILLIS] or with a previously seen nonce are rejected to prevent replay attacks.
 *
 * A signed frame too big for one plugin message (Bukkit refuses over 32 766 bytes) goes out as `CHUNK` frames:
 * `UTF "CHUNK"`, `UTF id`, `int index`, `int total`, bytes. The slices in index order are the whole signed frame.
 */
object Protocol {
    const val CHANNEL = "xalichat:main"
    const val SIGNED = "SIGNED"
    const val CHUNK = "CHUNK"

    /** Room for a chunk's header under Bukkit's limit. */
    const val CHUNK_BYTES = 30_000
    const val MAX_CHUNKS = 64
    const val MAX_SKEW_MILLIS = 60_000L
    private const val MAC_BYTES = 32
    private const val HEADER_BYTES = 16 // 8-byte timestamp + 8-byte nonce
    private const val MAX_SEEN = 4096
    private val random = SecureRandom()
    private val seenNonces = Collections.synchronizedMap(LinkedHashMap<Long, Long>())

    /** [message] signed with [secret], as the frames to send in order: one, or several when it needs chunking. */
    fun seal(secret: String, message: Message, now: Long = System.currentTimeMillis()): List<ByteArray> {
        val inner = message.encode()
        val payload = ByteArrayOutputStream(HEADER_BYTES + inner.size).also {
            DataOutputStream(it).apply {
                writeLong(now)
                writeLong(random.nextLong())
                write(inner)
            }
        }.toByteArray()
        val signed = ByteArrayOutputStream().also {
            DataOutputStream(it).apply { writeUTF(SIGNED); write(mac(secret, payload)); write(payload) }
        }.toByteArray()
        if (signed.size <= CHUNK_BYTES) return [signed]

        val id = UUID.randomUUID().toString()
        val total = (signed.size + CHUNK_BYTES - 1) / CHUNK_BYTES
        return List(total) { index ->
            ByteArrayOutputStream().also {
                DataOutputStream(it).apply {
                    writeUTF(CHUNK)
                    writeUTF(id)
                    writeInt(index)
                    writeInt(total)
                    write(signed, index * CHUNK_BYTES, minOf(CHUNK_BYTES, signed.size - index * CHUNK_BYTES))
                }
            }.toByteArray()
        }
    }

    /** The message in a whole `SIGNED` [frame]; null when it is unsigned, forged, expired, replayed, signed with another secret or unknown. */
    fun open(secret: String?, frame: ByteArray, now: Long = System.currentTimeMillis()): Message? {
        val secret = secret.orEmpty()
        if (secret.isBlank()) return null
        return try {
            val input = DataInputStream(ByteArrayInputStream(frame))
            if (input.readUTF() != SIGNED) return null
            val mac = input.readNBytes(MAC_BYTES)
            if (mac.size != MAC_BYTES) return null
            val payload = input.readAllBytes()
            if (payload.size <= HEADER_BYTES) return null
            if (!MessageDigest.isEqual(mac, mac(secret, payload))) return null
            val pIn = DataInputStream(ByteArrayInputStream(payload))
            val timestamp = pIn.readLong()
            val nonce = pIn.readLong()
            val diff = now - timestamp
            if (diff == Long.MIN_VALUE || abs(diff) > MAX_SKEW_MILLIS) return null
            synchronized(seenNonces) {
                val iter = seenNonces.entries.iterator()
                while (iter.hasNext()) if (now - iter.next().value > MAX_SKEW_MILLIS * 2L) iter.remove() else break
                if (seenNonces.containsKey(nonce)) return null
                seenNonces[nonce] = now
                while (seenNonces.size > MAX_SEEN) seenNonces.remove(seenNonces.keys.first())
            }
            Message.decode(payload.copyOfRange(HEADER_BYTES, payload.size))
        } catch (_: Exception) {
            null
        }
    }

    /** The subchannel a frame starts with, such as [SIGNED], [CHUNK] or one of the proxy's own, or empty on malformed bytes. */
    fun subchannel(frame: ByteArray): String = try {
        DataInputStream(ByteArrayInputStream(frame)).readUTF()
    } catch (_: Exception) {
        ""
    }

    // Whitespace around the secret is trimmed on both sides, since a secret file usually ends in a newline.
    private fun mac(secret: String, data: ByteArray): ByteArray = Mac.getInstance("HmacSHA256")
        .apply { init(SecretKeySpec(secret.trim().toByteArray(Charsets.UTF_8), "HmacSHA256")) }
        .doFinal(data)
}
