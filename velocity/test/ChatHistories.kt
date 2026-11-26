import com.xalitoria.chat.logs.ChatLogTable
import com.xalitoria.chat.logs.CommandLogTable
import com.xalitoria.chat.logs.LogFilter
import com.xalitoria.chat.logs.LogKind
import com.xalitoria.chat.logs.LogRow
import com.xalitoria.chat.logs.LogStorage
import com.xalitoria.chat.logs.MessageLogTable
import com.xalitoria.chat.logs.ServerTable
import com.xalitoria.chat.spy.SpyPriority
import kotlinx.coroutines.runBlocking
import mc.xalitoria.chat.velocity.ChatHistory
import mc.xalitoria.chat.velocity.LogDatabase
import mc.xalitoria.chat.velocity.ProxyConfig
import net.xalitoria.staff.history.HistoryQuery
import org.jetbrains.exposed.v1.jdbc.insert
import java.net.URLClassLoader
import java.nio.file.Files
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.uuid.toKotlinUuid

/** What XaliChat's log says to XaliStaff: which channel and permission each kind of line carries, and what is asked of the database. */
class ChatHistories {
    private val id = UUID(1, 1)
    private val rows = listOf(
        LogRow(LogKind.CHAT, 1, 300, id, "Alice", "diamonds for sale", null, "survival"),
        LogRow(LogKind.COMMAND, 2, 200, id, "Alice", "home base", null, "survival"),
        LogRow(LogKind.MESSAGE, 3, 100, id, "Alice", "psst", "Bob", null),
    )
    private var seen: LogFilter? = null
    private var limit = 0

    private fun provider(messages: Boolean = true) = ChatHistory({ messages }, { filter, count ->
        seen = filter
        limit = count
        rows.filter { it.kind in filter.kinds }
    })

    private fun query(vararg words: String, player: String? = null, channel: String? = null, from: Long = 0, limit: Int = 50, until: Long = 0, kind: String? = null) =
        HistoryQuery(words.toList(), player, channel, from, limit, UUID(9, 9), until, kind)

    @Test
    fun `each kind of line is in its own channel and asks for the permission of its log`() {
        val entries = provider().search(query()).entries.associateBy { it.time }
        assertEquals("general" to "xalichat.log", entries[300]?.let { it.channel to it.permission })
        assertEquals("command-spy" to "xalichat.log", entries[200]?.let { it.channel to it.permission })
        assertEquals("social-spy" to "xalichat.messages", entries[100]?.let { it.channel to it.permission })
        assertEquals("/home base", entries[200]?.text)
        assertEquals("-> Bob: psst", entries[100]?.text)
        assertEquals("survival", entries[300]?.server)
        assertEquals(id, entries[300]?.senderId)
    }

    @Test
    fun `the priority of the staff member asking limits what is read, one for the commands and one for the messages, and nobody the servers have not vouched for reads above 0`() {
        val reads = mutableListOf<Pair<Int?, Int?>>()
        val asked = ChatHistory({ true }, { filter, _ -> reads += filter.maxCommandPriority to filter.maxMessagePriority; rows }, viewerPriority = { id, kind ->
            if (id != UUID(9, 9)) 0 else if (kind == SpyPriority.Kind.COMMAND) 40 else 70
        })
        asked.search(query())
        assertEquals(listOf<Pair<Int?, Int?>>(40 to 70), reads)
        val stranger = ChatHistory({ true }, { filter, _ -> reads += filter.maxCommandPriority to filter.maxMessagePriority; rows })
        stranger.search(query())
        assertEquals(listOf<Pair<Int?, Int?>>(40 to 70, 0 to 0), reads)
    }

    @Test
    fun `private messages are not asked for when the config leaves them out`() {
        assertEquals(setOf(LogKind.CHAT, LogKind.COMMAND), provider(messages = false).also { it.search(query()) }.let { seen?.kinds })
    }

    @Test
    fun `a channel filter looks at the kinds of that channel, and at none for a channel the log has no lines of`() {
        provider().search(query(channel = "command-spy"))
        assertEquals(setOf(LogKind.COMMAND), seen?.kinds)
        seen = null
        assertEquals(emptyList(), provider().search(query(channel = "economy-spy")).entries)
        assertNull(seen, "no query is made for a tab that can't have lines")
    }

    @Test
    fun `the player, the first word and the start of the time go to the database, the other words are checked on what comes back`() {
        val found = provider().search(query("diamonds", "sale", player = "Alice", from = 150)).entries
        assertEquals("Alice", seen?.player)
        assertEquals("diamonds", seen?.text)
        assertEquals(150L, seen?.from)
        assertEquals(listOf(300L), found.map { it.time })
        assertEquals(200, limit, "more rows are fetched when words are filtered afterwards")
        assertNull(seen?.until)
    }

    @Test
    fun `no time limit is no from`() {
        provider().search(query())
        assertNull(seen?.from)
        assertEquals(50, limit)
    }

    @Test
    fun `a page asks for the rows before the time it is given`() {
        provider().search(query(until = 250))
        assertEquals(249L, seen?.until, "the log's until is inclusive, a page's is not")
    }

    @Test
    fun `batches are read until there are enough matches, each one older than the last`() {
        val log = (1..10).map { LogRow(LogKind.CHAT, it.toLong(), 1000L - it, id, "Alice", if (it % 5 == 0) "needle $it" else "hay $it", null, "s") }
        val untils = ArrayList<Long?>()
        val provider = ChatHistory({ false }, { filter, count ->
            untils.add(filter.until)
            log.filter { it.timestampMillis <= (filter.until ?: Long.MAX_VALUE) }.take(count)
        })
        // Four rows per batch (limit 1 x 4): the first match (needle 5, time 995) is in the second batch.
        val found = provider.search(query("needle", limit = 1)).entries
        assertEquals(listOf(995L), found.map { it.time })
        // A full batch ends among the rows of one time, so its oldest time is read again by the next one.
        assertEquals(listOf(null, 996L), untils)
        // Nothing matches: it stops when the log runs out, not after the five batches.
        untils.clear()
        assertEquals(emptyList(), provider.search(query("absent", limit = 1)).entries)
        assertEquals(4, untils.size)
    }

    @Test
    fun `rows that share a millisecond are not lost when a batch ends among them`() {
        // Five rows at 1000 and a batch of four (limit 1 x 4): only the fifth has both words, and it is not in the first batch.
        val log = (1..5).map { LogRow(LogKind.CHAT, it.toLong(), 1000L, id, "Alice", if (it == 5) "needle target" else "needle $it", null, "s") } +
            LogRow(LogKind.CHAT, 6L, 900L, id, "Alice", "other", null, "s")
        val untils = ArrayList<Long?>()
        val provider = ChatHistory({ false }, { filter, count ->
            untils.add(filter.until)
            log.filter { it.timestampMillis <= (filter.until ?: Long.MAX_VALUE) }.sortedByDescending { it.timestampMillis }.take(count)
        })
        // The whole first batch is of one time, which cannot move on: it is taken, and the rest of that time is given up.
        assertEquals(emptyList(), provider.search(query("needle", "target", limit = 1)).entries)
        // A batch that ends among the rows of a time while older rows are in it: that time is read again, from its start.
        val mixed = (1..3).map { LogRow(LogKind.CHAT, it.toLong(), 1000L, id, "Alice", "needle $it", null, "s") } +
            LogRow(LogKind.CHAT, 4L, 900L, id, "Alice", "needle old", null, "s") + LogRow(LogKind.CHAT, 5L, 900L, id, "Alice", "needle target", null, "s")
        untils.clear()
        val again = ChatHistory({ false }, { filter, count ->
            untils.add(filter.until)
            mixed.filter { it.timestampMillis <= (filter.until ?: Long.MAX_VALUE) }.sortedByDescending { it.timestampMillis }.take(count)
        })
        assertEquals(listOf("needle target"), again.search(query("needle", "target", limit = 1)).entries.map { it.text })
        assertEquals(listOf(null, 900L), untils)
    }

    @Test
    fun `entries carry their kind and kind filters narrow the database query`() {
        val entries = provider().search(query()).entries.associateBy { it.time }
        assertEquals("chat", entries[300]?.kind)
        assertEquals("command", entries[200]?.kind)
        assertEquals("message", entries[100]?.kind)

        provider().search(query(kind = "command"))
        assertEquals(setOf(LogKind.COMMAND), seen?.kinds)

        seen = null
        val none = provider().search(query(kind = "payment"))
        assertEquals(emptyList(), none.entries)
        assertEquals(true, none.exhausted)
        assertNull(seen, "an unknown kind avoids querying the database")
    }

    @Test
    fun `search returns an explicit cursor when MAX_BATCHES hits on sparse matches and marks exhaustion when the log ends`() {
        // 25 rows (time 1025 down to 1001), only the oldest (1001) matches both words.
        // With limit=1, batch=4, 5 batches scan rows 1025..1006 (wait: 3 settled per batch -> 1025..1011, last batch takes 4 -> 1010..1007).
        val log = (1..25).map { i ->
            val time = 1026L - i
            LogRow(LogKind.CHAT, i.toLong(), time, id, "Alice", if (i == 25) "needle rare" else "needle $i", null, "s")
        }
        val provider = ChatHistory({ false }, { filter, count ->
            log.filter { it.timestampMillis <= (filter.until ?: Long.MAX_VALUE) }.take(count)
        })
        val first = provider.search(query("needle", "rare", limit = 1))
        assertEquals(emptyList(), first.entries)
        assertEquals(false, first.exhausted, "more log rows remain after MAX_BATCHES")
        assertEquals(true, first.continueFrom > 1001L, "cursor points to the unscanned remainder")

        val second = provider.search(query("needle", "rare", limit = 1, until = first.continueFrom))
        assertEquals(listOf(1001L), second.entries.map { it.time })
        assertEquals(true, second.exhausted, "reaching the end of the log stops paging even when limit is filled")
    }

    @Test
    fun `a bare player name word matches rows sent by that player and leading slash command searches strip slash for SQL`() {
        val found = provider().search(query("Alice")).entries
        assertEquals(listOf(300L, 200L, 100L), found.map { it.time })

        val cmd = provider().search(query("/home")).entries
        assertEquals("home", seen?.text, "command_log stores commands without leading slash")
        assertEquals(listOf(200L), cmd.map { it.time })
    }

    @Test
    fun `real sqlite database serves chat, command and message logs with partial player matching and legacy servers schema`() {
        val dir = Files.createTempDirectory("xalichat-history")
        val db = LogDatabase.connect(ProxyConfig.Database(type = "sqlite", tablePrefix = "xalichat_", sqlite = ProxyConfig.Database.Sqlite("test.db")), dir)
        try {
            val senderUuid = id.toKotlinUuid()
            runBlocking {
                LogStorage.transaction {
                    // Simulate a legacy servers table without version/seen columns to verify LogRepository only selects ServerTable.name.
                    exec("CREATE TABLE xalichat_servers (id INTEGER PRIMARY KEY AUTOINCREMENT, name VARCHAR(64) NOT NULL UNIQUE)")
                    exec("CREATE TABLE xalichat_chat_log (id INTEGER PRIMARY KEY AUTOINCREMENT, server_id INTEGER, timestamp BIGINT NOT NULL, unique_id BLOB NOT NULL, username VARCHAR(32) NOT NULL, message TEXT NOT NULL)")
                    exec("CREATE TABLE xalichat_command_log (id INTEGER PRIMARY KEY AUTOINCREMENT, server_id INTEGER, timestamp BIGINT NOT NULL, unique_id BLOB NOT NULL, username VARCHAR(32) NOT NULL, command TEXT NOT NULL, priority INTEGER NOT NULL DEFAULT 0)")
                    exec("CREATE TABLE xalichat_message_log (id INTEGER PRIMARY KEY AUTOINCREMENT, server_id INTEGER, timestamp BIGINT NOT NULL, sender_id BLOB, sender VARCHAR(32) NOT NULL, receiver_id BLOB, receiver VARCHAR(32) NOT NULL, message TEXT NOT NULL, priority INTEGER NOT NULL DEFAULT 0)")
                    val sid = ServerTable.insert { it[name] = "skyblock" }[ServerTable.id]
                    ChatLogTable.insert {
                        it[server] = sid; it[timestamp] = 3_000L; it[uniqueId] = senderUuid; it[username] = "Audizian"; it[message] = "hello everyone"
                    }
                    CommandLogTable.insert {
                        it[server] = sid; it[timestamp] = 2_000L; it[uniqueId] = senderUuid; it[username] = "Audizian"; it[command] = "spawn"
                    }
                    CommandLogTable.insert {
                        it[server] = sid; it[timestamp] = 2_500L; it[uniqueId] = senderUuid; it[username] = "Admin"; it[command] = "op secret"; it[priority] = 100
                    }
                    MessageLogTable.insert {
                        it[server] = sid; it[timestamp] = 1_500L; it[senderId] = null; it[sender] = "Admin"; it[receiverId] = null; it[receiver] = "zZer0_"; it[message] = "for your eyes"; it[priority] = 100
                    }
                    MessageLogTable.insert {
                        it[server] = sid; it[timestamp] = 1_000L; it[senderId] = senderUuid; it[sender] = "Audizian"; it[receiverId] = null; it[receiver] = "zZer0_"; it[message] = "hi there"
                    }
                }
            }
            val live = ChatHistory({ true })
            // A viewer the server never vouched for has priority 0: what an administrator (100) said is not theirs to read, in commands or private messages, but the chat is.
            assertEquals(listOf(3_000L, 2_000L, 1_000L), live.search(query()).entries.map { it.time })
            val mod = ChatHistory({ true }, viewerPriority = { _, _ -> 50 })
            assertEquals(listOf(3_000L, 2_000L, 1_000L), mod.search(query()).entries.map { it.time }, "a priority 50 spy does not read a priority 100 player")
            val admin = ChatHistory({ true }, viewerPriority = { _, _ -> 100 })
            assertEquals(listOf(3_000L, 2_500L, 2_000L, 1_500L, 1_000L), admin.search(query()).entries.map { it.time })
            // Each spy has its own: a command priority of 100 with a social one of 0 reads the admin's command but not their message.
            val commandsOnly = ChatHistory({ true }, viewerPriority = { _, kind -> if (kind == SpyPriority.Kind.COMMAND) 100 else 0 })
            assertEquals(listOf(3_000L, 2_500L, 2_000L, 1_000L), commandsOnly.search(query()).entries.map { it.time })
            val op = ChatHistory({ true }, viewerPriority = { _, _ -> Int.MAX_VALUE })
            assertEquals(5, op.search(query()).entries.size, "an operator reads everyone")
            // Verify search succeeds even when invoked from another plugin's thread with an isolated contextClassLoader.
            val thread = Thread.currentThread()
            val prevCl = thread.contextClassLoader
            val isolated = URLClassLoader(emptyArray(), null)
            val all = try {
                thread.contextClassLoader = isolated
                live.search(query())
            } finally {
                thread.contextClassLoader = prevCl
                isolated.close()
            }
            assertEquals(listOf(3_000L, 2_000L, 1_000L), all.entries.map { it.time })
            assertEquals(listOf("general", "command-spy", "social-spy"), all.entries.map { it.channel })
            assertEquals(listOf("skyblock", "skyblock", "skyblock"), all.entries.map { it.server })

            val partialPlayer = live.search(query(player = "audi"))
            assertEquals(3, partialPlayer.entries.size, "partial player: filter should match Audizian")
            val partialRecipient = live.search(query(player = "zer0"))
            assertEquals(listOf(1_000L), partialRecipient.entries.map { it.time }, "partial player: filter should match PM receiver")
            val slashCmd = live.search(query("/spawn"))
            assertEquals(listOf("/spawn"), slashCmd.entries.map { it.text })
        } finally {
            db.close()
            dir.toFile().deleteRecursively()
        }
    }
}
