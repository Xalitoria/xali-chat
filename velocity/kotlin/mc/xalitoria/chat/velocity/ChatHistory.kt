package mc.xalitoria.chat.velocity

import com.xalitoria.chat.logs.LogFilter
import com.xalitoria.chat.logs.LogKind
import com.xalitoria.chat.logs.LogRepository
import com.xalitoria.chat.logs.LogRow
import com.xalitoria.chat.spy.SpyPriority
import kotlinx.coroutines.runBlocking
import net.xalitoria.staff.StaffChannel
import net.xalitoria.staff.StaffRegistration
import net.xalitoria.staff.history.HistoryEntry
import net.xalitoria.staff.history.HistoryPage
import net.xalitoria.staff.history.HistoryQuery
import net.xalitoria.staff.history.StaffHistory
import net.xalitoria.staff.history.StaffHistoryProvider
import java.util.UUID

/**
 * XaliChat's logs as a source of XaliStaff's history: the chat, the commands and (when [messages] says so) the private messages the servers wrote to the database. XaliStaff decides who is
 * shown a line, by the tab and the permission each one names here: chat is in the general tab, commands in the command spy's, private messages in the social spy's and need `xalichat.messages`.
 * Chat and commands need `xalichat.log`, the node the log page of Plan uses, so who reads the log is the same people everywhere.
 *
 * Commands and private messages also carry the spy priority of the players in them (see [SpyPriority]: the command spy's for a command, the social spy's for a message), as the server stored it,
 * and are shown only to a staff member whose own of that kind is at least that: what the live command and social spy do, so the history is not a way round them. The priority of a staff member is what the server
 * they are on reported ([viewerPriority], 0 when it has not); an operator's outranks every number, and the chat has no priority.
 *
 * Implements [StaffHistoryProvider] so sparse word searches that hit [MAX_BATCHES] return an explicit [HistoryPage.continueFrom] cursor instead of ending the log early,
 * and exhausted queries stop paging immediately. Only this class and [Hook] touch XaliStaff's classes, after XaliChat has checked it is loaded.
 *
 * @param search runs the query on the log; the database, in use. A seam so the mapping can be tested without one.
 * @param viewerPriority the priority of that [SpyPriority.Kind] of the player with that uuid, as their server reported it, [SpyPriority.NONE] when it hasn't.
 */
class ChatHistory(
    private val messages: () -> Boolean,
    private val search: suspend (LogFilter, Int) -> List<LogRow> = { filter, limit -> LogRepository.search(filter, limit) },
    private val viewerPriority: (UUID, SpyPriority.Kind) -> Int = { _, _ -> SpyPriority.NONE },
) : StaffHistoryProvider {
    override fun id() = ID

    override fun name() = "XaliChat"

    override fun search(query: HistoryQuery): HistoryPage {
        val thread = Thread.currentThread()
        val previous = thread.contextClassLoader
        thread.contextClassLoader = ChatHistory::class.java.classLoader
        return try {
            searchPageInContext(query)
        } finally {
            thread.contextClassLoader = previous
        }
    }

    private fun searchPageInContext(query: HistoryQuery): HistoryPage {
        val kinds = if (messages()) LogKind.entries.toSet() else LogKind.entries.toSet() - LogKind.MESSAGE
        val chosen = kinds.filter {
            (query.channel == null || channel(it).equals(query.channel, ignoreCase = true)) &&
                (query.kind == null || kind(it).equals(query.kind, ignoreCase = true))
        }.toSet()
        if (chosen.isEmpty()) return HistoryPage.empty()
        // The database matches one piece of text, and that in names too; the words are checked on what comes back, which is also where XaliStaff looks again. So a batch can hold fewer
        // matches than rows: batches are read, each one starting where the last was settled, until there are enough, or the log has no more (a short batch), or [MAX_BATCHES] have been read.
        val found = ArrayList<HistoryEntry>()
        var until = query.until.takeIf { it > 0 }?.minus(1)
        val batch = if (query.words.isEmpty()) query.limit else (query.limit * 4).coerceAtMost(800).coerceAtLeast(query.limit)
        var exhausted = false
        val commands = viewerPriority(query.viewer, SpyPriority.Kind.COMMAND)
        val social = viewerPriority(query.viewer, SpyPriority.Kind.SOCIAL)
        // Commands are stored in command_log without a leading slash, so strip `/` when pushing down to SQL while still verifying exact words on entry.text.
        val dbText = query.words.firstOrNull()?.let { if (it.startsWith("/") && it.length > 1) it.removePrefix("/") else it }
        for (round in 1..MAX_BATCHES) {
            val filter = LogFilter(
                kinds = chosen,
                player = query.player,
                server = null,
                text = dbText,
                from = query.from.takeIf { it > 0 },
                until = until,
                playerContains = true,
                maxCommandPriority = commands,
                maxMessagePriority = social,
            )
            val rows = runBlocking { search(filter, batch) }
            // Rows come newest first. A full batch may end in the middle of the rows of one millisecond: those wait for the next batch, which starts at that time again (unless the whole
            // batch is of one time, which cannot move on, and then it is all taken).
            val oldest = rows.minOfOrNull { it.timestampMillis }
            if (oldest == null) {
                exhausted = true
                break
            }
            val full = rows.size >= batch
            val settled = if (full && round < MAX_BATCHES && rows.any { it.timestampMillis > oldest }) rows.filter { it.timestampMillis > oldest } else rows
            for (row in settled) {
                val entry = entry(row)
                val searchable = if (row.username.isBlank()) entry.text else "${row.username} ${entry.text}"
                if (query.matchesWords(searchable) && found.size < query.limit) found.add(entry)
            }
            if (!full) {
                exhausted = true
                break
            }
            if (found.size >= query.limit) break
            until = if (settled.size < rows.size) oldest else oldest - 1
        }
        if (exhausted) return HistoryPage.exhausted(found)
        if (found.size >= query.limit) return HistoryPage.of(found)
        val nextCursor = (until ?: -1L) + 1L
        return if (nextCursor > 0L && (query.until <= 0L || nextCursor < query.until)) {
            HistoryPage.more(found, nextCursor)
        } else {
            HistoryPage.exhausted(found)
        }
    }

    /** [row] as XaliStaff wants it. */
    fun entry(row: LogRow): HistoryEntry {
        val text = when (row.kind) {
            CHAT -> row.text
            COMMAND -> "/${row.text}"
            MESSAGE -> "-> ${row.target.orEmpty()}: ${row.text}"
        }
        return HistoryEntry.builder(row.timestampMillis, channel(row.kind), text)
            .sender(row.username, row.uniqueId)
            .server(row.server)
            .permission(if (row.kind == LogKind.MESSAGE) MESSAGES else LOG)
            .kind(kind(row.kind))
            .build()
    }

    /** Puts [ChatHistory] in and out of XaliStaff's registry; a class of its own so that the one that has to be loaded without XaliStaff doesn't name it. */
    object Hook {
        private var registration: StaffRegistration? = null

        fun register(provider: ChatHistory) {
            unregister()
            registration = StaffHistory.register(provider)
        }

        fun unregister() {
            registration?.close()
            registration = null
        }
    }

    companion object {
        const val ID = "xalichat"
        const val LOG = "xalichat.log"
        const val MESSAGES = "xalichat.messages"

        /** How many batches of the log one query reads at most, which bounds how long a rare word can keep the database busy. */
        const val MAX_BATCHES = 5

        fun channel(kind: LogKind): String = when (kind) {
            CHAT -> StaffChannel.GENERAL
            COMMAND -> StaffChannel.COMMAND_SPY
            MESSAGE -> StaffChannel.SOCIAL_SPY
        }

        /** The `kind:` filter value for [kind]. */
        fun kind(kind: LogKind): String = when (kind) {
            CHAT -> "chat"
            COMMAND -> "command"
            MESSAGE -> "message"
        }
    }
}
