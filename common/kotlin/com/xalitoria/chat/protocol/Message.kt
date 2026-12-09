package com.xalitoria.chat.protocol

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.UUID

/**
 * One announcement as it is shared: [key], when it was last saved, and its content as JSON, or null for a removal.
 * [dropped] marks a removal that only one holder makes, for a key that no longer names it: the announcement still
 * exists in the shared set, so such an entry is never offered back to it. It is not part of what is shared.
 */
class Entry(val key: String, val modified: Long, val json: String?, val dropped: Boolean = false)

/**
 * What the servers and the proxy tell each other. [encode] writes the subchannel as a `writeUTF` string followed by
 * the fields below; strings are `writeUTF` too, and the field that ends a message takes all the bytes that remain.
 */
sealed interface Message {
    fun encode(): ByteArray

    /** `BROADCAST`: a finished message as Adventure JSON, shown to everyone online; [bypassMute] reaches muted players too. */
    class Broadcast(val bypassMute: Boolean, val json: String) : Message {
        override fun encode() = write("BROADCAST") { writeBoolean(bypassMute); write(json.toByteArray()) }
    }

    /**
     * `ANNOUNCE`: play the announcement [key], for the player [uuid] ([name] when known) or for nobody in particular when null.
     * From a server, [id] ties the proxy's [AnnounceAck] to the command, and [known] says the sender's own file holds
     * the key, for a proxy that has no copy of it (Redis off): then it relays the message as it always did. A sender
     * without an [id] is the older kind that never asks for an answer, and counts as knowing the key.
     */
    class Announce(val key: String, val uuid: UUID?, val name: String?, val id: UUID? = null, val known: Boolean = false) : Message {
        override fun encode() = write("ANNOUNCE") {
            writeUTF(key); writeUTF(uuid?.toString().orEmpty()); writeUTF(name.orEmpty())
            writeUTF(id?.toString().orEmpty()); writeBoolean(known)
        }
    }

    /** `ANNOUNCE_ACK`: how the [Announce] [id] ended, as the proxy's master saw it. */
    class AnnounceAck(val id: UUID, val status: Status) : Message {
        /**
         * [PLAYED]: relayed to at least one server the announcement names. [NOBODY_ONLINE]: no server it names had a
         * player online to receive it. New entries are only ever added at the end, as the wire carries the ordinal.
         */
        enum class Status { PLAYED, UNKNOWN, DISABLED, NOBODY_ONLINE }

        override fun encode() = write("ANNOUNCE_ACK") { writeUTF(id.toString()); writeByte(status.ordinal) }
    }

    /**
     * `ANNOUNCEMENT_KEYS`: the keys of the proxy's master announcements, so a server can tab-complete `/xgannounce` for
     * ones it doesn't hold itself (a server holds only the keys that name it). Empty while the master isn't shared.
     */
    class AnnouncementKeys(val keys: List<String>) : Message {
        override fun encode() = write("ANNOUNCEMENT_KEYS") { writeInt(keys.size); keys.forEach { writeUTF(it) } }
    }

    /**
     * `WHISPER` / `WHISPER_RICH`: a private message from [from] to [to], for the proxy to find on whichever server [to] is on. [id]
     * ties the [WhisperAck] back to the command that sent it; [bypassIgnore] is the sender's permission to reach
     * players who ignore them, since only the receiving server knows who ignores whom, and [seesVanished] that they
     * may see vanished players, who are otherwise not found. [priority] is the sender's social [com.xalitoria.chat.spy.SpyPriority], which the receiving server
     * can't work out for a player who is not there, and which decides who of its spies may read the message. [links] is that
     * the sender may have the web addresses in [text] made clickable (`xalichat.format.message.link`), which the receiving
     * server can't ask either. [bodyJson] optionally carries the pre-rendered Adventure JSON body (when interactive chat
     * tokens expanded on the sender's server); when null, the legacy `WHISPER` wire format is emitted.
     */
    class Whisper(
        val id: UUID,
        val from: String,
        val fromUuid: UUID?,
        val bypassIgnore: Boolean,
        val seesVanished: Boolean,
        val priority: Int,
        val to: String,
        val text: String,
        val links: Boolean = false,
        val bodyJson: String? = null,
    ) : Message {
        override fun encode(): ByteArray = if (bodyJson == null) {
            write("WHISPER") {
                writeUTF(id.toString()); writeUTF(from); writeUTF(fromUuid?.toString().orEmpty())
                writeBoolean(bypassIgnore); writeBoolean(seesVanished); writeBoolean(links); writeInt(priority); writeUTF(to); write(text.toByteArray())
            }
        } else {
            val textBytes = text.toByteArray()
            write("WHISPER_RICH") {
                writeUTF(id.toString()); writeUTF(from); writeUTF(fromUuid?.toString().orEmpty())
                writeBoolean(bypassIgnore); writeBoolean(seesVanished); writeBoolean(links); writeInt(priority); writeUTF(to)
                writeInt(textBytes.size); write(textBytes); write(bodyJson.toByteArray())
            }
        }
    }

    /**
     * `SPY_PRIORITY`: the [command] and [social] [com.xalitoria.chat.spy.SpyPriority] of the player [uuid], and whether
     * they are [vanished] on that server, which only the server they are on can tell (operators, permissions and Bukkit
     * vanish metadata exist there). The proxy keeps it while they are connected, to decide what of the command and
     * private message history they may read and who may tab-complete them across servers; it believes it only from the
     * server the player is on.
     */
    class PriorityReport(val uuid: UUID, val command: Int, val social: Int, val vanished: Boolean = false) : Message {
        override fun encode() = write("SPY_PRIORITY") {
            writeUTF(uuid.toString())
            writeInt(command)
            writeInt(social)
            writeBoolean(vanished)
        }
    }

    /**
     * `WHISPER_ACK`: how the [Whisper] [id] ended, with the receiver's exact [name] when it was found and, then, their social [priority]
     * ([com.xalitoria.chat.spy.SpyPriority]), which the sender's server needs to store the message with.
     */
    class WhisperAck(val id: UUID, val status: Status, val name: String?, val priority: Int = 0) : Message {
        /** [DECLINED]: a gate of another plugin (the friend list, say) turned the message away. Last, as the wire carries the ordinal. */
        enum class Status { DELIVERED, NOT_FOUND, IGNORED, DECLINED }

        override fun encode() = write("WHISPER_ACK") { writeUTF(id.toString()); writeByte(status.ordinal); writeUTF(name.orEmpty()); writeInt(priority) }
    }

    /**
     * `PLAYERS`: everyone on the proxy, for a server's tab completion. [hidden] maps a vanished player to the
     * players on the receiving server who can't see them, so it stays small however many players there are.
     */
    class Players(val names: List<String>, val hidden: Map<String, List<String>>) : Message {
        override fun encode() = write("PLAYERS") {
            writeInt(names.size)
            names.forEach { writeUTF(it) }
            writeInt(hidden.size)
            hidden.forEach { (target = key, viewers = value) ->
                writeUTF(target)
                writeInt(viewers.size)
                viewers.forEach { writeUTF(it) }
            }
        }
    }

    /** `RELOAD`: the proxy asks the server to reload XaliChat, as `/xalichat reload` does there. Has no fields. */
    class Reload : Message {
        override fun encode() = write("RELOAD") {}
    }

    /**
     * `PROXY_COMMAND`: [name] ([uuid]) ran [command], without the slash, on the proxy, which handled it itself, so the
     * server they are on never saw it. The server logs it as it does its own commands.
     */
    class ProxyCommand(val uuid: UUID, val name: String, val command: String) : Message {
        override fun encode() = write("PROXY_COMMAND") { writeUTF(uuid.toString()); writeUTF(name); write(command.toByteArray()) }
    }

    companion object {
        /** Reads a message written by [encode]; null for a subchannel this version doesn't know. */
        fun decode(bytes: ByteArray): Message? = DataInputStream(ByteArrayInputStream(bytes)).run {
            when (readUTF()) {
                "BROADCAST" -> Broadcast(readBoolean(), String(readAllBytes()))
                "ANNOUNCE" -> {
                    val key = readUTF()
                    val uuid = readUTF().takeIf { it.isNotEmpty() }?.let(UUID::fromString)
                    val name = readUTF().takeIf { it.isNotEmpty() }
                    // The id and what the sender knows came later: without them it is the older sender, which never asks.
                    if (available() > 0) Announce(key, uuid, name, readUTF().takeIf { it.isNotEmpty() }?.let(UUID::fromString), readBoolean())
                    else Announce(key, uuid, name)
                }
                "ANNOUNCE_ACK" -> {
                    val id = UUID.fromString(readUTF())
                    AnnounceAck.Status.entries.getOrNull(readByte().toInt())?.let { AnnounceAck(id, it) }
                }
                "ANNOUNCEMENT_KEYS" -> AnnouncementKeys(List(readInt()) { readUTF() })
                "WHISPER" -> {
                    val id = UUID.fromString(readUTF())
                    val from = readUTF()
                    val fromUuid = readUTF().takeIf { it.isNotEmpty() }?.let(UUID::fromString)
                    val bypassIgnore = readBoolean()
                    val seesVanished = readBoolean()
                    val links = readBoolean()
                    Whisper(id, from, fromUuid, bypassIgnore, seesVanished, readInt(), readUTF(), String(readAllBytes()), links)
                }
                "WHISPER_RICH" -> {
                    val id = UUID.fromString(readUTF())
                    val from = readUTF()
                    val fromUuid = readUTF().takeIf { it.isNotEmpty() }?.let(UUID::fromString)
                    val bypassIgnore = readBoolean()
                    val seesVanished = readBoolean()
                    val links = readBoolean()
                    val priority = readInt()
                    val to = readUTF()
                    val textLen = readInt()
                    if (textLen < 0 || textLen > available()) return null
                    val textBytes = ByteArray(textLen)
                    readFully(textBytes)
                    Whisper(id, from, fromUuid, bypassIgnore, seesVanished, priority, to, String(textBytes), links, String(readAllBytes()))
                }
                "SPY_PRIORITY" -> PriorityReport(UUID.fromString(readUTF()), readInt(), readInt(), available() > 0 && readBoolean())
                "WHISPER_ACK" -> WhisperAck(
                    UUID.fromString(readUTF()), WhisperAck.Status.entries[readByte().toInt()], readUTF().takeIf { it.isNotEmpty() }, readInt(),
                )
                "PROXY_COMMAND" -> ProxyCommand(UUID.fromString(readUTF()), readUTF(), String(readAllBytes()))
                "RELOAD" -> Reload()
                "PLAYERS" -> Players(
                    List(readInt()) { readUTF() },
                    buildMap { repeat(readInt()) { put(readUTF(), List(readInt()) { readUTF() }) } },
                )
                else -> null
            }
        }

        private fun write(subchannel: String, body: DataOutputStream.() -> Unit): ByteArray =
            ByteArrayOutputStream().also { DataOutputStream(it).apply { writeUTF(subchannel); body() } }.toByteArray()
    }
}
