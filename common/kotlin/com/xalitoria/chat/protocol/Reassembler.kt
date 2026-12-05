package com.xalitoria.chat.protocol

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Puts `CHUNK` frames back together. Use one per sender, since a transfer id only means something to whoever made
 * it. A transfer that doesn't finish within [ttl] is dropped, and so are frames that claim an absurd size.
 */
class Reassembler(private val ttl: Duration = 30.seconds, private val nanos: () -> Long = System::nanoTime) {
    private class Transfer(val pieces: Array<ByteArray?>, val started: Long, var bytes: Int = 0)

    private val transfers = HashMap<String, Transfer>()
    private var totalBytes = 0

    /** The whole frame once [frame] completes it, [frame] itself when it isn't a chunk, and null while pieces are missing. */
    @Synchronized
    fun accept(frame: ByteArray): ByteArray? {
        val input = DataInputStream(ByteArrayInputStream(frame))
        if (input.readUTF() != Protocol.CHUNK) return frame

        val now = nanos()
        val iter = transfers.values.iterator()
        while (iter.hasNext()) {
            val expired = iter.next()
            if (now - expired.started > ttl.inWholeNanoseconds) {
                totalBytes -= expired.bytes
                iter.remove()
            }
        }
        val id = input.readUTF()
        val index = input.readInt()
        val total = input.readInt()
        if (total !in 1..Protocol.MAX_CHUNKS || index !in 0 until total) return null

        val payload = input.readAllBytes()
        val existing = transfers[id]
        if (existing == null && transfers.size >= MAX_TRANSFERS) return null
        val transfer = existing ?: Transfer(arrayOfNulls(total), now)
        if (transfer.pieces.size != total) return null
        val previousSize = transfer.pieces[index]?.size ?: 0
        val delta = payload.size - previousSize
        if (totalBytes + delta > MAX_BUFFERED_BYTES) return null

        if (existing == null) transfers[id] = transfer
        transfer.pieces[index] = payload
        transfer.bytes += delta
        totalBytes += delta
        if (transfer.pieces.any { it == null }) return null

        transfers.remove(id)
        totalBytes -= transfer.bytes
        val whole = ByteArray(transfer.bytes)
        var offset = 0
        for (piece in transfer.pieces) {
            val bytes = piece ?: continue
            System.arraycopy(bytes, 0, whole, offset, bytes.size)
            offset += bytes.size
        }
        return whole
    }

    private companion object {
        const val MAX_TRANSFERS = 64
        const val MAX_BUFFERED_BYTES = 4 * 1024 * 1024
    }
}
