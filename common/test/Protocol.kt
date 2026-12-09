import com.xalitoria.chat.protocol.Message
import com.xalitoria.chat.protocol.Protocol
import com.xalitoria.chat.protocol.Reassembler
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class Protocol {
    private val secret = "forwarding-secret"

    /** Sends [frames] through a reassembler and opens whatever comes out, the way a receiver does. */
    private fun receive(frames: List<ByteArray>, opener: String = secret): Message? {
        val reassembler = Reassembler()
        return frames.firstNotNullOfOrNull { reassembler.accept(it) }?.let { Protocol.open(opener, it) }
    }

    @Test
    fun anAnnounceFromAnOlderSenderIsStillRead() {
        val bytes = java.io.ByteArrayOutputStream().also {
            java.io.DataOutputStream(it).apply { writeUTF("ANNOUNCE"); writeUTF("rank"); writeUTF(""); writeUTF("") }
        }.toByteArray()
        val announce = assertIs<Message.Announce>(Message.decode(bytes))
        assertEquals("rank", announce.key)
        assertNull(announce.id, "it never asks for an answer")
    }

    @Test
    fun messagesRoundTrip() {
        val uuid = UUID.randomUUID()
        val broadcast = assertIs<Message.Broadcast>(receive(Protocol.seal(secret, Message.Broadcast(true, """{"text":"hi é"}"""))))
        assertEquals(true, broadcast.bypassMute)
        assertEquals("""{"text":"hi é"}""", broadcast.json)

        val announce = assertIs<Message.Announce>(receive(Protocol.seal(secret, Message.Announce("rank", uuid, "Notch"))))
        assertEquals(Triple("rank", uuid, "Notch"), Triple(announce.key, announce.uuid, announce.name))
        assertNull(assertIs<Message.Announce>(receive(Protocol.seal(secret, Message.Announce("rank", uuid, null)))).name)
        val everyone = assertIs<Message.Announce>(receive(Protocol.seal(secret, Message.Announce("rank", null, null))))
        assertEquals(Triple("rank", null, null), Triple(everyone.key, everyone.uuid, everyone.name), "an announcement needs no player")

        val asked = assertIs<Message.Announce>(receive(Protocol.seal(secret, Message.Announce("rank", uuid, "Notch", id = uuid, known = true))))
        assertEquals(listOf<Any?>(uuid, true), listOf(asked.id, asked.known), "a server asking for an answer says who it is and what it knows")
        assertNull(everyone.id)
        assertEquals(false, everyone.known)
        for (status in Message.AnnounceAck.Status.entries) {
            val ack = assertIs<Message.AnnounceAck>(receive(Protocol.seal(secret, Message.AnnounceAck(uuid, status))))
            assertEquals(uuid to status, ack.id to ack.status)
        }
        assertEquals(listOf("a", "b-é"), assertIs<Message.AnnouncementKeys>(receive(Protocol.seal(secret, Message.AnnouncementKeys(["a", "b-é"])))).keys)
        assertEquals(emptyList(), assertIs<Message.AnnouncementKeys>(receive(Protocol.seal(secret, Message.AnnouncementKeys([])))).keys)

        val whisper = assertIs<Message.Whisper>(receive(Protocol.seal(secret, Message.Whisper(uuid, "Notch", uuid, true, true, 70, "jeb_", "hi é"))))
        assertEquals(listOf(uuid, "Notch", uuid, true, true, 70, "jeb_", "hi é"), listOf(whisper.id, whisper.from, whisper.fromUuid, whisper.bypassIgnore, whisper.seesVanished, whisper.priority, whisper.to, whisper.text))
        assertNull(whisper.bodyJson)
        assertEquals("WHISPER", Protocol.subchannel(Message.Whisper(uuid, "Notch", uuid, false, false, 0, "jeb_", "hi").encode()), "plain whispers keep the legacy WHISPER wire format")
        assertNull(assertIs<Message.Whisper>(receive(Protocol.seal(secret, Message.Whisper(uuid, "CONSOLE", null, false, false, 0, "jeb_", "")))).fromUuid)
        assertEquals(false, whisper.links, "a whisper carries no link permission unless it is given")
        val linking = assertIs<Message.Whisper>(receive(Protocol.seal(secret, Message.Whisper(uuid, "Notch", uuid, false, true, 70, "jeb_", "hi é", links = true))))
        assertEquals(listOf(true, false, true, 70, "jeb_", "hi é"), listOf(linking.links, linking.bypassIgnore, linking.seesVanished, linking.priority, linking.to, linking.text))
        val richJson = """{"text":"check ","extra":[{"text":"[Sword é]","color":"aqua"}]}"""
        val richEncoded = Message.Whisper(uuid, "Notch", uuid, true, false, 40, "jeb_", "check [item] é", links = true, bodyJson = richJson).encode()
        assertEquals("WHISPER_RICH", Protocol.subchannel(richEncoded))
        val rich = assertIs<Message.Whisper>(receive(Protocol.seal(secret, Message.Whisper(uuid, "Notch", uuid, true, false, 40, "jeb_", "check [item] é", links = true, bodyJson = richJson))))
        assertEquals(listOf(uuid, "Notch", uuid, true, false, 40, "jeb_", "check [item] é", true, richJson), listOf(rich.id, rich.from, rich.fromUuid, rich.bypassIgnore, rich.seesVanished, rich.priority, rich.to, rich.text, rich.links, rich.bodyJson))

        val hugeJson = """{"text":"${"z".repeat(40_000)}"}"""
        val richFrames = Protocol.seal(secret, Message.Whisper(uuid, "Notch", uuid, false, false, 0, "jeb_", "[item]", bodyJson = hugeJson))
        assertTrue(richFrames.size >= 2, "large rich whispers are chunked automatically")
        val reassembledRich = assertIs<Message.Whisper>(receive(richFrames))
        assertEquals("[item]" to hugeJson, reassembledRich.text to reassembledRich.bodyJson)

        val report = assertIs<Message.PriorityReport>(receive(Protocol.seal(secret, Message.PriorityReport(uuid, 50, 10))))
        assertEquals(Triple(uuid, 50, 10), Triple(report.uuid, report.command, report.social))

        val ack = assertIs<Message.WhisperAck>(receive(Protocol.seal(secret, Message.WhisperAck(uuid, Message.WhisperAck.Status.IGNORED, "Jeb_"))))
        assertEquals(Triple(uuid, Message.WhisperAck.Status.IGNORED, "Jeb_"), Triple(ack.id, ack.status, ack.name))
        assertNull(assertIs<Message.WhisperAck>(receive(Protocol.seal(secret, Message.WhisperAck(uuid, Message.WhisperAck.Status.NOT_FOUND, null)))).name)
        assertEquals(Message.WhisperAck.Status.DECLINED, assertIs<Message.WhisperAck>(receive(Protocol.seal(secret, Message.WhisperAck(uuid, Message.WhisperAck.Status.DECLINED, "Jeb_")))).status)

        val players = assertIs<Message.Players>(receive(Protocol.seal(secret, Message.Players(["Notch", "jeb_", "Dinnerbone"], mapOf("jeb_" to listOf("Notch"), "Dinnerbone" to emptyList())))))
        assertEquals(listOf("Notch", "jeb_", "Dinnerbone"), players.names)
        assertEquals(mapOf("jeb_" to listOf("Notch"), "Dinnerbone" to emptyList()), players.hidden)
        assertEquals(emptyList(), assertIs<Message.Players>(receive(Protocol.seal(secret, Message.Players([], emptyMap())))).names)
        val proxied = assertIs<Message.ProxyCommand>(receive(Protocol.seal(secret, Message.ProxyCommand(uuid, "Notch", "velocity:server lobby é"))))
        assertEquals(Triple(uuid, "Notch", "velocity:server lobby é"), Triple(proxied.uuid, proxied.name, proxied.command))
        assertIs<Message.Reload>(receive(Protocol.seal(secret, Message.Reload())))
        assertNull(Protocol.open(secret, Message.Reload().encode()), "a reload must be signed")
    }

    @Test
    fun wrongOrMissingSecretIsRejected() {
        val frames = Protocol.seal(secret, Message.Announce("rank", UUID.randomUUID(), null))
        assertNull(receive(frames, "another-secret"))
        assertNull(receive(frames, ""))
        assertNull(Protocol.open(secret, Message.Announce("rank", UUID.randomUUID(), null).encode()), "unsigned")
    }

    @Test
    fun tamperedFrameIsRejected() {
        val frame = Protocol.seal(secret, Message.Announce("rank", UUID.randomUUID(), "Notch")).single()
        frame[frame.size - 1] = (frame.last() + 1).toByte()
        assertNull(Protocol.open(secret, frame))
    }

    @Test
    fun secretWhitespaceDoesNotMatter() {
        assertIs<Message.Announce>(receive(Protocol.seal("$secret\n", Message.Announce("rank", UUID.randomUUID(), null)), " $secret"))
    }

    @Test
    fun smallMessageIsOneFrame() {
        assertEquals(1, Protocol.seal(secret, Message.Broadcast(false, "{}")).size)
    }

    @Test
    fun bigMessageIsChunkedAndReassembledInAnyOrder() {
        val content = "x".repeat(81_380)
        val frames = Protocol.seal(secret, Message.Broadcast(false, content))
        assertEquals(3, frames.size)
        assertTrue(frames.all { it.size <= 32_766 }, "each frame fits a plugin message")

        val reassembler = Reassembler()
        val whole = listOf(frames[2], frames[0], frames[1]).mapNotNull { reassembler.accept(it) }.single()
        assertEquals(content, assertIs<Message.Broadcast>(Protocol.open(secret, whole)).json)
    }

    @Test
    fun unfinishedTransferExpires() {
        var now = 0L
        val reassembler = Reassembler(30.seconds) { now }
        val frames = Protocol.seal(secret, Message.Broadcast(false, "y".repeat(70_000)))
        assertNull(reassembler.accept(frames[0]))
        now += 31.seconds.inWholeNanoseconds
        assertNull(reassembler.accept(frames[1]))
        assertNull(reassembler.accept(frames[2]), "the first piece is gone, so the transfer can't finish")
    }

    @Test
    fun absurdChunkHeadersAreDropped() {
        val reassembler = Reassembler()
        fun chunk(index: Int, total: Int) = java.io.ByteArrayOutputStream().also {
            java.io.DataOutputStream(it).apply { writeUTF("CHUNK"); writeUTF("x"); writeInt(index); writeInt(total); write(1) }
        }.toByteArray()
        assertNull(reassembler.accept(chunk(0, 0)))
        assertNull(reassembler.accept(chunk(5, 2)))
        assertNull(reassembler.accept(chunk(0, 1_000_000)))
    }

    @Test
    fun otherFramesPassThroughTheReassembler() {
        val frame = java.io.ByteArrayOutputStream().also { java.io.DataOutputStream(it).writeUTF("LOOKUP_RES") }.toByteArray()
        assertContentEquals(frame, Reassembler().accept(frame))
        assertEquals("LOOKUP_RES", Protocol.subchannel(frame))
    }

    @Test
    fun unknownSubchannelIsNull() {
        assertNull(Message.decode(java.io.ByteArrayOutputStream().also { java.io.DataOutputStream(it).writeUTF("NOPE") }.toByteArray()))
    }

    @Test
    fun malformedRichWhisperLengthIsRejected() {
        fun frameWithTextLen(len: Int) = java.io.ByteArrayOutputStream().also {
            java.io.DataOutputStream(it).apply {
                writeUTF("WHISPER_RICH")
                writeUTF(UUID.randomUUID().toString())
                writeUTF("Notch")
                writeUTF("")
                writeBoolean(false)
                writeBoolean(false)
                writeBoolean(false)
                writeInt(0)
                writeUTF("jeb_")
                writeInt(len)
                write("abc".toByteArray())
            }
        }.toByteArray()
        assertNull(Message.decode(frameWithTextLen(-1)))
        assertNull(Message.decode(frameWithTextLen(999)))
    }

    @Test
    fun unknownAnnounceAckStatusIsNull() {
        val bytes = java.io.ByteArrayOutputStream().also {
            java.io.DataOutputStream(it).apply { writeUTF("ANNOUNCE_ACK"); writeUTF(UUID.randomUUID().toString()); writeByte(99) }
        }.toByteArray()
        assertNull(Message.decode(bytes))
    }
}
