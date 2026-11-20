package mc.xalitoria.chat.velocity

import com.xalitoria.chat.logs.LogFilter
import com.xalitoria.chat.logs.LogKind
import com.xalitoria.chat.logs.LogRepository
import com.xalitoria.chat.logs.LogRow
import kotlinx.coroutines.runBlocking
import net.xalitoria.staff.StaffChannel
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
        if (query.channel != null && kinds.none { channel(it).equals(query.channel, ignoreCase = true) }) return []
        val chosen = kinds.filter { query.channel == null || channel(it).equals(query.channel, ignoreCase = true) }.toSet()
        // The database matches one piece of text, and that in names too; the words are checked on what comes back, which is also where XaliStaff looks again. So a batch can hold fewer
        // matches than rows: batches are read, each one starting where the last was settled, until there are enough, or the log has no more (a short batch), or [MAX_BATCHES] have been read.
        val found = ArrayList<HistoryEntry>()
        var until = query.until.takeIf { it > 0 }?.minus(1)
        val batch = if (query.words.isEmpty()) query.limit else (query.limit * 4).coerceAtMost(800).coerceAtLeast(query.limit)
        for (round in 1..MAX_BATCHES) {
            val filter = LogFilter(chosen, query.player, null, query.words.firstOrNull(), query.from.takeIf { it > 0 }, until)
            val rows = runBlocking { search(filter, batch) }
            // Rows come newest first. A full batch may end in the middle of the rows of one millisecond: those wait for the next batch, which starts at that time again (unless the whole
            // batch is of one time, which cannot move on, and then it is all taken).
            val oldest = rows.minOfOrNull { it.timestampMillis } ?: break
            val full = rows.size >= batch
            val settled = if (full && round < MAX_BATCHES && rows.any { it.timestampMillis > oldest }) rows.filter { it.timestampMillis > oldest } else rows
            for (row in settled) {
                val entry = entry(row)
                if (query.matchesWords(entry.text) && found.size < query.limit) found.add(entry)
            }
            if (found.size >= query.limit || !full) break
            until = if (settled.size < rows.size) oldest else oldest - 1
        }
        return found
    }

    /** [row] as XaliStaff wants it. */
    fun entry(row: LogRow): HistoryEntry = when (row.kind) {
        LogKind.CHAT -> HistoryEntry(row.timestampMillis, channel(row.kind), row.username, row.uniqueId, row.text, row.server, LOG)
        LogKind.COMMAND -> HistoryEntry(row.timestampMillis, channel(row.kind), row.username, row.uniqueId, "/${row.text}", row.server, LOG)
        LogKind.MESSAGE -> HistoryEntry(row.timestampMillis, channel(row.kind), row.username, row.uniqueId, "-> ${row.target.orEmpty()}: ${row.text}", row.server, MESSAGES)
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

        /** How many batches of the log one query reads at most, which bounds how long a rare word can keep the database busy. */
        const val MAX_BATCHES = 5

        fun channel(kind: LogKind): String = when (kind) {
            LogKind.CHAT -> StaffChannel.GENERAL
            LogKind.COMMAND -> StaffChannel.COMMAND_SPY
            LogKind.MESSAGE -> StaffChannel.SOCIAL_SPY
        }
    }
}
