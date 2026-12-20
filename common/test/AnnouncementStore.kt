import com.xalitoria.chat.announce.Action
import com.xalitoria.chat.announce.Announcement
import com.xalitoria.chat.announce.AnnouncementStore
import com.xalitoria.chat.announce.AnnouncementSync
import com.xalitoria.chat.protocol.Entry
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import java.security.MessageDigest
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AnnouncementStore {
    private val directory = createTempDirectory("announcements")
    private val file = directory.resolve("announcements.yml")
    private val state = directory.resolve("announcements.state.json")

    private fun store() = AnnouncementStore(file, state)

    private fun Announcement.lines() = actions.filterIsInstance<Action.Message>().flatMap { it.lines }
    private fun Announcement.commands() = actions.filterIsInstance<Action.Command>().map { it.command }

    /** Saves [text] as the file with [time] as its save time. */
    private fun save(text: String, time: Long) {
        file.writeText(text)
        Files.setLastModifiedTime(file, FileTime.fromMillis(time))
    }

    private val titan = """
        "rank-titan":
          servers:
          - "skyblock-*"
          - survival-1
          actions:
          - message: "%player_name% purchased Titan rank!"
          - command: "playsound @a yay"
    """.trimIndent()

    @Test
    fun `globs match server names`() {
        val a = Announcement(servers = ["skyblock-*", "survival-1"])
        assertTrue(a.appliesTo("skyblock-2"))
        assertTrue(a.appliesTo("SKYBLOCK-lobby"))
        assertTrue(a.appliesTo("survival-1"))
        assertFalse(a.appliesTo("survival-2"))
        assertFalse(a.appliesTo("skyblock"))
        assertTrue(Announcement(servers = ["survival-?"]).appliesTo("survival-2"))
        assertFalse(Announcement(servers = ["survival-?"]).appliesTo("survival-12"))
        assertTrue(Announcement(servers = ["a.b"]).appliesTo("a.b"), "dots are literal")
        assertFalse(Announcement(servers = ["a.b"]).appliesTo("axb"))
        assertTrue(Announcement().appliesTo("anything"), "no servers means all of them")
    }

    @Test
    fun `scan reports new edited and removed keys`() {
        val store = store()
        save(titan, 1_000)
        val first = store.scan()
        assertEquals(["rank-titan" to 1_000L], first.map { it.key to it.modified })
        assertTrue(store.scan().isEmpty(), "nothing changed")

        // What is set apart from the announcements is the file's own, not a change to one of them.
        save("# a comment\n\n$titan\n\n# another\n", 2_000)
        assertTrue(store.scan().isEmpty())

        // A comment written on one is.
        save("# about titan\n$titan\n", 2_500)
        assertEquals(["rank-titan" to 2_500L], store.scan().map { it.key to it.modified })

        save(titan.replace("Titan", "Titan+"), 3_000)
        assertEquals(["rank-titan" to 3_000L], store.scan().map { it.key to it.modified })

        save("", 4_000)
        val removed = store.scan().single()
        assertEquals(Triple("rank-titan", 4_000L, null), Triple(removed.key, removed.modified, removed.json))
        assertTrue(store.announcements.isEmpty())
        assertTrue(store.scan().isEmpty(), "a removal is reported once")
    }

    @Test
    fun `broken file changes nothing`() {
        val store = store()
        save(titan, 1_000)
        store.scan()
        save("rank-titan: [unclosed\n", 2_000)
        assertFailsWith<Exception> { store.scan() }
        assertEquals(setOf("rank-titan"), store.announcements.keys)
    }

    @Test
    fun `broken file leaves the last working one as a backup`() {
        val store = store()
        val backup = directory.resolve("announcements.yml.bak")
        save(titan, 1_000)
        store.scan()
        assertFalse(backup.toFile().exists(), "nothing to keep while the file is fine")

        save("rank-titan: [unclosed\n", 2_000)
        assertFailsWith<Exception> { store.scan() }
        assertEquals(titan, backup.toFile().readText())

        save(titan.replace("yay", "pling"), 3_000)
        store.scan()
        save("still: [broken\n", 4_000)
        assertFailsWith<Exception> { store.scan() }
        assertTrue("pling" in backup.toFile().readText(), "the newer working version is the one kept")
    }

    @Test
    fun `state survives a restart`() {
        save(titan, 1_000)
        store().scan()
        assertTrue(store().scan().isEmpty(), "the key was already known, so a restart reports nothing")
        save(titan.replace("yay", "boo"), 5_000)
        assertEquals(5_000L, store().scan().single().modified, "an edit made while it was down is found")
    }

    @Test
    fun `newest save wins`() {
        val store = store()
        save(titan, 1_000)
        val entry = store.scan().single()
        store.settle(store.pending().single(), 1_000)

        assertFalse(store.apply(Entry("rank-titan", 1_000, entry.json)), "same time")
        assertFalse(store.apply(Entry("rank-titan", 500, entry.json!!.replace("yay", "old"))), "older")
        assertTrue(store.apply(Entry("rank-titan", 2_000, entry.json.replace("yay", "new"))))
        assertEquals(["playsound @a new"], store.announcements.getValue("rank-titan").commands())
        assertEquals(2_000L, store.entry("rank-titan")!!.modified)
        assertFalse(store.apply(Entry("rank-titan", 3_000, "not json")), "an entry that doesn't parse is dropped")

        // A removal also wins a tie, and an older copy can't bring the key back.
        assertTrue(store.apply(Entry("rank-titan", 2_000, null)))
        assertTrue(store.announcements.isEmpty())
        assertFalse(store.apply(Entry("rank-titan", 1_999, entry.json)))
        assertTrue(store.apply(Entry("rank-titan", 2_001, entry.json)), "a newer save does")
    }

    @Test
    fun `a save not yet sent is not compared with another clock`() {
        val store = store()
        save(titan, 1_000)
        val entry = store.scan().single()
        val pending = store.pending().single()
        assertEquals(1_000L, pending.saved, "until it is sent it has the time of the file")
        assertEquals(entry.json, pending.json)

        // Whatever time the shared set claims for its copy, it can't be put over a save that hasn't been sent.
        assertFalse(store.apply(Entry("rank-titan", 9_999_999, entry.json!!.replace("yay", "new"))))
        assertEquals(["playsound @a yay"], store.announcements.getValue("rank-titan").commands())

        // Once it is sent the time is the shared set's, and a copy newer than that is taken.
        store.settle(pending, 5_000)
        assertTrue(store.pending().isEmpty())
        assertEquals(5_000L, store.entry("rank-titan")!!.modified)
        assertFalse(store.apply(Entry("rank-titan", 4_000, entry.json)))
        assertTrue(store.apply(Entry("rank-titan", 6_000, entry.json.replace("yay", "new"))))
    }

    @Test
    fun `a save turned down gives way to the shared copy`() {
        val store = store()
        save(titan, 1_000)
        store.scan()
        store.settle(store.pending().single(), 0)
        assertTrue(store.apply(Entry("rank-titan", 7_000, """{"messages":["theirs"]}""")), "any copy is newer than a turned-down save")
        assertEquals(["theirs"], store.announcements.getValue("rank-titan").lines())
    }

    @Test
    fun `settling ignores a key saved again in the meantime`() {
        val store = store()
        save(titan, 1_000)
        store.scan()
        val sent = store.pending().single()
        save(titan.replace("yay", "boo"), 2_000)
        store.scan()

        store.settle(sent, 8_000)
        val now = store.pending().single()
        assertEquals(2_000L, now.saved, "the newer save is still waiting")
        assertEquals(1, store.pending().size)
    }

    @Test
    fun `pending saves survive a restart and settled ones do not`() {
        save(titan, 1_000)
        store().scan()
        val restarted = store()
        assertEquals(1_000L, restarted.pending().single().saved, "a save sent after the restart is still found")
        restarted.settle(restarted.pending().single(), 3_000)
        assertTrue(store().pending().isEmpty())
        assertEquals(["rank-titan"], store().settledEntries().map { it.key })
    }

    @Test
    fun `a save that slips in before a write is kept`() {
        val store = store()
        save(titan, 1_000)
        store.scan()
        store.settle(store.pending().single(), 1_000)
        assertTrue(store.apply(Entry("other", 2_000, """{"messages":["remote"]}""")))

        // The file is saved after it was read and before the update is written: that save is newer and stays.
        save(titan.replace("yay", "boo"), 3_000)
        assertFalse(store.write(), "the file isn't the one that was read")
        assertTrue(directory.resolve("announcements.yml").readText().contains("boo"))
        // It is a save of a file that lacks "other" (an editor's older copy), so that is read as removing it: what was
        // saved last is what was meant.
        assertEquals(setOf("rank-titan", "other"), store.scan().map { it.key }.toSet(), "and it is picked up as a save")

        assertTrue(store.write(), "once read, the file can be written again")
        assertFalse(directory.resolve("announcements.yml").readText().contains("\"other\":"))
    }

    @Test
    fun `wire JSON leaves out defaults`() {
        val sender = store()
        save("\"hi\":\n  actions:\n  - message: hello\n", 1_000)
        val entry = sender.scan().single()
        assertEquals("""{"actions":[{"message":"hello"}],"yaml":"\"hi\":\n  actions:\n  - message: hello\n"}""", entry.json)

        // The receiver fills the defaults back in and sees nothing to report once it has written the file.
        val receiverDir = createTempDirectory("receiver")
        val receiver = AnnouncementStore(receiverDir.resolve("announcements.yml"), receiverDir.resolve("state.json"))
        assertTrue(receiver.apply(entry))
        assertEquals(Announcement(actions = [Action.Message(["hello"])]), receiver.announcements.getValue("hi"))
        receiver.write()
        assertTrue(receiver.scan().isEmpty())
    }

    @Test
    fun `written entries are not reported again`() {
        val store = store()
        val json = Announcement(actions = [Action.Message(["hi"])]).let { json.encodeToString(Announcement.serializer(), it) }
        assertTrue(store.apply(Entry("hello", 9_000, json)))
        store.write()
        assertTrue(store.scan().isEmpty(), "the file now says what the state says")
        assertEquals(9_000L, store.entry("hello")!!.modified)
    }

    /** A store of a server of its own: its file and state live in a folder beside the master's. */
    private fun holder() = createTempDirectory("holder").let { AnnouncementStore(it.resolve("announcements.yml"), it.resolve("state.json")) }

    private fun AnnouncementStore.take(entries: List<Entry>) = entries.forEach { apply(it) }

    @Test
    fun `server takes its keys and drops the ones that stop naming it`() {
        val master = store()
        save(
            """
            "everywhere":
              actions: [{message: "a"}]
            "skyblock-only":
              servers: ["skyblock-*"]
              actions: [{message: "b"}]
            "survival-only":
              servers: ["survival-1"]
              actions: [{message: "c"}]
            """.trimIndent(),
            1_000,
        )
        master.scan()
        val shared = master.allEntries()

        // The proxy (no server) takes everything; a server only the keys that name it.
        assertEquals(setOf("everywhere", "skyblock-only", "survival-only"), holder().relevant(null, shared).map { it.key }.toSet())
        val skyblock = holder()
        assertEquals(setOf("everywhere", "skyblock-only"), skyblock.relevant("skyblock-2", shared).map { it.key }.toSet())
        skyblock.take(skyblock.relevant("skyblock-2", shared))
        assertEquals(setOf("everywhere", "skyblock-only"), skyblock.announcements.keys)

        // Taking the same set again changes nothing.
        assertEquals(0, skyblock.relevant("skyblock-2", shared).count { skyblock.apply(it) })

        // A key that stops naming the server is a removal there; one the server never held is nothing.
        save(
            """
            "everywhere":
              actions: [{message: "a"}]
            "skyblock-only":
              servers: ["survival-1"]
              actions: [{message: "b"}]
            "survival-only":
              servers: ["survival-1"]
              actions: [{message: "c"}]
            """.trimIndent(),
            2_000,
        )
        master.scan()
        val moved = skyblock.relevant("skyblock-2", master.allEntries())
        assertEquals(["skyblock-only"], moved.filter { it.json == null && it.modified == 2_000L }.map { it.key })
        skyblock.take(moved)
        assertEquals(setOf("everywhere"), skyblock.announcements.keys)
        assertEquals(setOf("everywhere"), holder().also { it.take(it.relevant("skyblock-2", master.allEntries())) }.announcements.keys)

        // Deleted at the master: the removal tells a server still holding it to drop it.
        save("", 3_000)
        master.scan()
        skyblock.take(skyblock.relevant("skyblock-2", master.allEntries()))
        assertTrue(skyblock.announcements.isEmpty())
    }

    @Test
    fun `a key that stopped naming a server is not a removal to the shared set`() {
        val directory = createTempDirectory("holder")
        fun open() = AnnouncementStore(directory.resolve("announcements.yml"), directory.resolve("state.json"))
        val skyblock = open()
        val everywhere = Entry("a", 1_000, json.encodeToString(Announcement.serializer(), Announcement(actions = [Action.Message(["hi"])])))
        skyblock.take(skyblock.relevant("skyblock-2", [everywhere]))
        assertEquals(["a"], skyblock.settledEntries().map { it.key })

        // Saved on another server for survival-1 only: here it is dropped, but the announcement lives on.
        val moved = Entry("a", 2_000, json.encodeToString(Announcement.serializer(), Announcement(servers = ["survival-1"], actions = [Action.Message(["hi"])])))
        skyblock.take(skyblock.relevant("skyblock-2", [moved]))
        assertTrue(skyblock.announcements.isEmpty())
        assertEquals([], skyblock.settledEntries(), "nothing is offered back to the shared set for a key that only left this server")
        assertNull(skyblock.entry("a"))
        skyblock.write()
        assertEquals([], open().settledEntries(), "a restart does not turn the dropped key into a removal either")

        // It is still held back from an older copy, and comes back when a newer one names the server again.
        assertEquals(0, skyblock.relevant("skyblock-2", [everywhere]).count { skyblock.apply(it) })
        val back = Entry("a", 3_000, json.encodeToString(Announcement.serializer(), Announcement(servers = ["skyblock-*"], actions = [Action.Message(["hi"])])))
        assertEquals(1, skyblock.relevant("skyblock-2", [back]).count { skyblock.apply(it) })
        assertEquals(["a"], skyblock.settledEntries().map { it.key })

        // A real deletion is still offered, so that an old copy somewhere can't bring the key back.
        skyblock.take([Entry("a", 4_000, null)])
        assertEquals(["a"], skyblock.settledEntries().map { it.key })
    }

    @Test
    fun `older shared copy does not replace a newer local one`() {
        val server = holder()
        server.take([Entry("a", 5_000, json.encodeToString(Announcement.serializer(), Announcement(actions = [Action.Message(["new"])])))])
        val old = Entry("a", 1_000, json.encodeToString(Announcement.serializer(), Announcement(actions = [Action.Message(["old"])])))
        assertEquals(0, server.relevant("x", [old]).count { server.apply(it) })
        assertEquals(["new"], server.announcements.getValue("a").lines())
    }

    /** The [key] entry a store of its own would send after [text] was saved to it, as of [time]. */
    private fun sentFrom(text: String, key: String, time: Long): Entry {
        val directory = createTempDirectory("sender")
        val file = directory.resolve("announcements.yml")
        file.writeText(text)
        val sent = AnnouncementStore(file, directory.resolve("state.json")).scan().single { it.key == key }
        return Entry(sent.key, time, sent.json)
    }

    private val commented = """
        # Our announcements.

        # Shown to everyone.
        "kept":
          enable: true # even though that is the default
          actions:
          # - message: "last week's"
          - message: "kept # not a comment"


        # Ideas for later.

        "plain":
          repeat: 60
          actions: [{message: "plain"}]

        # The end.

    """.trimIndent()

    @Test
    fun `writing keeps the file as it was but for what changed`() {
        val store = store()
        save(commented, 1_000)
        store.scan()
        store.pending().forEach { store.settle(it, 1_000) }

        assertTrue(store.write())
        assertEquals(commented, file.readText(), "with nothing changed, nothing is touched")

        assertTrue(store.apply(sentFrom("# From the lobby.\n\"plain\":\n  repeat: 90 # slower\n  actions:\n  - message: plain\n", "plain", 2_000)))
        assertTrue(store.apply(sentFrom("# Brand new.\n\"new\":\n  actions:\n  - message: new # hello\n", "new", 2_000)))
        assertTrue(store.write())
        assertEquals(
            commented.replace("\"plain\":\n  repeat: 60\n  actions: [{message: \"plain\"}]\n", "# From the lobby.\n\"plain\":\n  repeat: 90 # slower\n  actions:\n  - message: plain\n")
                .replace("  - message: plain\n", "  - message: plain\n\n# Brand new.\n\"new\":\n  actions:\n  - message: new # hello\n"),
            file.readText(),
        )
        assertTrue(store().scan().isEmpty(), "what was written is what the state holds")

        // One that goes takes its own comments with it and leaves the ones set apart from it.
        assertTrue(store.apply(Entry("plain", 3_000, null)))
        assertTrue(store.write())
        val text = file.readText()
        assertFalse("From the lobby" in text)
        for (comment in listOf("# Our announcements.", "# Shown to everyone.", "# Ideas for later.", "# Brand new.", "# The end.")) assertTrue(comment in text, comment)
        assertTrue(store().scan().isEmpty())

        assertTrue(store.apply(Entry("kept", 4_000, null)))
        assertTrue(store.apply(Entry("new", 4_000, null)))
        assertTrue(store.write())
        assertTrue("# Our announcements." in file.readText() && "# Ideas for later." in file.readText())
        assertTrue(store.apply(sentFrom("\"back\":\n  repeat: 5\n", "back", 5_000)))
        assertTrue(store.write())
        assertTrue(file.readText().trimEnd().endsWith("\"back\":\n  repeat: 5"), "a new one goes below what is left")
        assertTrue(store().scan().isEmpty())
    }

    @Test
    fun `comments travel with their announcement`() {
        val master = store()
        save(commented, 1_000)
        val sent = master.scan()
        val server = holder()
        sent.forEach { assertTrue(server.apply(it)) }
        assertTrue(server.write())
        assertEquals(["kept", "plain"], server.announcements.keys.toList())
        assertEquals([], server.scan(), "nothing is sent back")
        val kept = master.entry("kept")!!.json
        assertEquals(kept, server.entry("kept")!!.json, "and it is passed on as it came")
        assertTrue("# Shown to everyone." in kept!! && "even though that is the default" in kept && "last week's" in kept)
        assertFalse("Ideas for later" in sent.joinToString { it.json!! }, "what is set apart stays where it was written")
    }

    @Test
    fun `an announcement that leans on its file or cannot be cut out is written from what it says`() {
        for (text in listOf(
            "# head\n\n{a: {repeat: 5}, b: {repeat: 6}}\n",
            "  # indented\n  a:\n    repeat: 5 # five\n  b:\n    repeat: 6\n",
            "a:\r\n  repeat: 5 # five\r\nb:\r\n  repeat: 6\r\n",
            "---\na:\n  actions:\n  - message: |\n      # part of the text\n      ...\nb:\n  repeat: 6\n",
            "a:\n  actions:\n  - message: |+\n      kept break\n\nb:\n  repeat: 6\n",
        )) {
            val master = holder()
            val directory = createTempDirectory("odd")
            val odd = directory.resolve("announcements.yml")
            odd.writeText(text)
            val sender = AnnouncementStore(odd, directory.resolve("state.json"))
            sender.scan().forEach { assertTrue(master.apply(it), text) }
            assertEquals(sender.announcements, master.announcements, text)
            assertTrue(master.write())
            assertEquals([], master.scan(), text)
            sender.pending().forEach { sender.settle(it, 1_000) }
            assertTrue(sender.apply(sentFrom("c:\n  repeat: 7\n", "c", 2_000)), text)
            assertTrue(sender.write(), text)
            assertEquals([], sender.scan(), text)
            assertEquals(setOf("a", "b", "c"), sender.announcements.keys, text)
        }
    }

    @Test
    fun `an entry without its lines is written with no defaults`() {
        val store = store()
        for (yaml in listOf("", ""","yaml":"\"a\":\n  repeat: 999\n"""", ""","yaml":"[broken"""")) {
            val time = store.entry("a")?.modified?.plus(1) ?: 1
            assertTrue(store.apply(Entry("a", time, """{"repeat":60$yaml}""")), "lines that say something else are not taken")
            assertTrue(store.write())
            assertTrue(file.readText().endsWith("\n\n\"a\":\n  repeat: 60\n"), file.readText())
        }
    }

    @Test
    fun `the blank line above a removed announcement stays between its neighbors`() {
        val store = store()
        save("a:\n  repeat: 1\n\nb:\n  repeat: 2\n# about c\nc:\n  repeat: 3\n", 1_000)
        store.scan()
        store.pending().forEach { store.settle(it, 1_000) }
        assertTrue(store.apply(Entry("b", 2_000, null)))
        assertTrue(store.write())
        assertEquals("a:\n  repeat: 1\n\n# about c\nc:\n  repeat: 3\n", file.readText())
    }

    @Test
    fun `the state of an earlier version keeps its times`() {
        // 1.4 hashed what an announcement says, not its lines.
        val said = json.encodeToString(Announcement.serializer(), Announcement(repeat = 60))
        val hash = MessageDigest.getInstance("SHA-256").digest(said.toByteArray()).joinToString("") { "%02x".format(it) }
        state.writeText("""{"same":{"hash":"$hash","modified":500},"edited":{"hash":"$hash","modified":500}}""")
        save("# a comment\nsame:\n  repeat: 60\nedited:\n  repeat: 90\n", 9_000)

        val store = store()
        assertEquals(["edited" to 9_000L], store.scan().map { it.key to it.modified })
        assertEquals(500L, store.entry("same")!!.modified)
        assertEquals(["edited"], store.pending().map { it.key })
        assertTrue(store().scan().isEmpty())

        // From here on its lines count.
        save("# another comment\nsame:\n  repeat: 60\nedited:\n  repeat: 90\n", 10_000)
        assertEquals(["same" to 10_000L], store().scan().map { it.key to it.modified })
    }

    @Test
    fun `a file that never parsed is not written over`() {
        save("rank-titan: [unclosed\n", 1_000)
        val store = store()
        assertFailsWith<Exception> { store.scan() }
        assertTrue(store.apply(sentFrom("a:\n  repeat: 5\n", "a", 2_000)))
        assertFalse(store.write())
        assertEquals("rank-titan: [unclosed\n", file.readText())
    }

    @Test
    fun `a file written from nothing explains the settings once and not above every key`() {
        val store = store()
        for (key in listOf("a", "b", "c")) {
            store.apply(Entry(key, 5_000, json.encodeToString(Announcement.serializer(), Announcement(repeat = 60, actions = [Action.Message(["hi $key"])]))))
        }
        store.write()
        val text = file.readText()
        assertEquals([], text.substringAfter("\"a\":").lines().filter { it.trimStart().startsWith("#") }, "no comment is repeated for an announcement")
        assertEquals(1, text.lines().count { it.startsWith("# Settings of an announcement") })
        assertEquals(["a", "b", "c"], store().also { it.scan() }.announcements.keys.toList())
    }

    @Test
    fun `empty store writes a file that scans as nothing`() {
        val store = store()
        assertFalse(store.exists())
        assertFalse(store.hasHistory())
        store.write()
        assertTrue(store.exists())
        assertTrue(store().scan().isEmpty(), "the header-only file holds no announcements")
        assertTrue(store().announcements.isEmpty())
    }

    @Test
    fun `an answer to a first sync creates the file`() {
        val store = store()
        assertTrue(store.apply(Entry("a", 5_000, json.encodeToString(Announcement.serializer(), Announcement(actions = [Action.Message(["hi"])])))))
        store.write()
        val again = store()
        assertEquals([], again.scan().map { it.key }, "what was written is what the state already holds")
        assertEquals(["hi"], again.announcements.getValue("a").lines())
    }

    companion object {
        val json = Json { encodeDefaults = true }
    }
}
