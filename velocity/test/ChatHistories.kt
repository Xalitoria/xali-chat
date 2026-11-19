import com.xalitoria.chat.logs.LogFilter
import com.xalitoria.chat.logs.LogKind
import com.xalitoria.chat.logs.LogRow
import mc.xalitoria.chat.velocity.ChatHistory
import net.xalitoria.staff.history.HistoryQuery
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What XaliChat's log says to XaliStaff: which tab and permission each kind of line carries, and what is asked of the database. */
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

    private fun query(vararg words: String, player: String? = null, tab: String? = null, from: Long = 0, limit: Int = 50) =
        HistoryQuery(words.toList(), player, tab, from, limit, UUID(9, 9))

    @Test
    fun `each kind of line is in its own tab and asks for the permission of its log`() {
        val entries = provider().search(query()).associateBy { it.time }
        assertEquals("general" to "xalichat.log", entries[300]?.let { it.tab to it.permission })
        assertEquals("command-spy" to "xalichat.log", entries[200]?.let { it.tab to it.permission })
        assertEquals("social-spy" to "xalichat.messages", entries[100]?.let { it.tab to it.permission })
        assertEquals("/home base", entries[200]?.text)
        assertEquals("-> Bob: psst", entries[100]?.text)
        assertEquals("survival", entries[300]?.server)
        assertEquals(id, entries[300]?.senderId)
    }

    @Test
    fun `private messages are not asked for when the config leaves them out`() {
        assertEquals(setOf(LogKind.CHAT, LogKind.COMMAND), provider(messages = false).also { it.search(query()) }.let { seen?.kinds })
    }

    @Test
    fun `a tab filter looks at the kinds of that tab, and at none for a tab the log has no lines of`() {
        provider().search(query(tab = "command-spy"))
        assertEquals(setOf(LogKind.COMMAND), seen?.kinds)
        seen = null
        assertEquals(emptyList(), provider().search(query(tab = "economy-spy")))
        assertNull(seen, "no query is made for a tab that can't have lines")
    }

    @Test
    fun `the player, the first word and the start of the time go to the database, the other words are checked on what comes back`() {
        val found = provider().search(query("diamonds", "sale", player = "Alice", from = 150))
        assertEquals("Alice", seen?.player)
        assertEquals("diamonds", seen?.text)
        assertEquals(150L, seen?.from)
        assertEquals(listOf(300L), found.map { it.time })
        assertEquals(200, limit, "more rows are fetched when words are filtered afterwards")
    }

    @Test
    fun `no time limit is no from`() {
        provider().search(query())
        assertNull(seen?.from)
        assertEquals(50, limit)
    }
}
