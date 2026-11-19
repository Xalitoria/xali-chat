package mc.xalitoria.chat.velocity

import com.xalitoria.chat.logs.LogFilter
import com.xalitoria.chat.logs.LogKind
import com.xalitoria.chat.logs.LogRepository
import com.xalitoria.chat.logs.LogRow
import kotlinx.coroutines.runBlocking
import net.xalitoria.staff.StaffTab
import net.xalitoria.staff.history.HistoryEntry
import net.xalitoria.staff.history.HistoryQuery
import net.xalitoria.staff.history.StaffHistory
import net.xalitoria.staff.history.StaffHistoryProvider

/**
 * XaliChat's logs as a source of XaliStaff's history: the chat, the commands and (when [messages] says so) the private messages the servers wrote to the database. XaliStaff decides who is
 * shown a line, by the tab and the permission each one names here: chat is in the general tab, commands in the command spy's, private messages in the private tab and need `xalichat.messages`.
 * Chat and commands need `xalichat.log`, the node the log page of Plan uses, so who reads the log is the same people everywhere.
 *
 * Only this class and [Hook] touch XaliStaff's classes, after XaliChat has checked it is loaded.
 *
 * @param search runs the query on the log; the database, in use. A seam so the mapping can be tested without one.
 */
class ChatHistory(
    private val messages: () -> Boolean,
    private val search: suspend (LogFilter, Int) -> List<LogRow> = { filter, limit -> LogRepository.search(filter, limit) },
) : StaffHistoryProvider {
    override fun id() = ID

    override fun name() = "XaliChat"

    override fun search(query: HistoryQuery): List<HistoryEntry> {
        val kinds = if (messages()) LogKind.entries.toSet() else LogKind.entries.toSet() - LogKind.MESSAGE
        if (query.tab != null && kinds.none { tab(it).equals(query.tab, ignoreCase = true) }) return []
        val chosen = kinds.filter { query.tab == null || tab(it).equals(query.tab, ignoreCase = true) }.toSet()
        // The database matches one piece of text; the other words are looked for in what comes back, which is also where XaliStaff looks again.
        val filter = LogFilter(chosen, query.player, null, query.words.firstOrNull(), query.from.takeIf { it > 0 })
        // Rows for other words are filtered after the limit, so ask for more when there are some.
        val rows = runBlocking { search(filter, if (query.words.size > 1) (query.limit * 4).coerceAtMost(800) else query.limit) }
        return rows.map(::entry).filter { query.matchesWords(it.text) }.take(query.limit)
    }

    /** [row] as XaliStaff wants it. */
    fun entry(row: LogRow): HistoryEntry = when (row.kind) {
        LogKind.CHAT -> HistoryEntry(row.timestampMillis, tab(row.kind), row.username, row.uniqueId, row.text, row.server, LOG)
        LogKind.COMMAND -> HistoryEntry(row.timestampMillis, tab(row.kind), row.username, row.uniqueId, "/${row.text}", row.server, LOG)
        LogKind.MESSAGE -> HistoryEntry(row.timestampMillis, tab(row.kind), row.username, row.uniqueId, "-> ${row.target.orEmpty()}: ${row.text}", row.server, MESSAGES)
    }

    /** Puts [ChatHistory] in and out of XaliStaff's registry; a class of its own so that the one that has to be loaded without XaliStaff doesn't name it. */
    object Hook {
        private var registered: ChatHistory? = null

        fun register(provider: ChatHistory) {
            unregister()
            registered = provider
            StaffHistory.register(provider)
        }

        fun unregister() {
            registered?.let { StaffHistory.unregister(it) }
            registered = null
        }
    }

    companion object {
        const val ID = "xalichat"
        const val LOG = "xalichat.log"
        const val MESSAGES = "xalichat.messages"

        fun tab(kind: LogKind): String = when (kind) {
            LogKind.CHAT -> StaffTab.GENERAL
            LogKind.COMMAND -> StaffTab.COMMAND_SPY
            LogKind.MESSAGE -> StaffTab.SOCIAL_SPY
        }
    }
}
