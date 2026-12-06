package com.xalitoria.chat.logs

import org.jetbrains.exposed.v1.core.Column
import org.jetbrains.exposed.v1.core.JoinType
import org.jetbrains.exposed.v1.core.LikePattern
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.compoundAnd
import org.jetbrains.exposed.v1.core.count
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.like
import org.jetbrains.exposed.v1.core.lowerCase
import org.jetbrains.exposed.v1.core.max
import org.jetbrains.exposed.v1.core.min
import org.jetbrains.exposed.v1.core.minus
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.core.rem
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import java.util.UUID
import kotlin.uuid.Uuid
import kotlin.uuid.toJavaUuid

/** The three logs, which the log page shows as one. [code] prefixes a row's key. */
enum class LogKind(val code: Char) {
    CHAT('c'),
    COMMAND('k'),
    MESSAGE('m');

    companion object {
        fun of(code: Char): LogKind? = entries.firstOrNull { it.code == code }
    }
}

/**
 * One entry of any log. [text] is the message, the command without its slash or the private message; [target] is the
 * receiver of a private message and null otherwise. [server] is null for rows from before servers were tracked.
 */
data class LogRow(
    val kind: LogKind,
    val id: Long,
    val timestampMillis: Long,
    val uniqueId: UUID?,
    val username: String,
    val text: String,
    val target: String?,
    val server: String?,
    /** What a spy has to have to read it, see [com.xalitoria.chat.spy.SpyPriority] (the command spy's for a command, the social spy's for a message); always 0 for a chat line, which has none. */
    val priority: Int = 0,
) {
    /** Names the row across the three tables, whose ids overlap. */
    val key get() = "${kind.code}$id"
}

/**
 * What to look for. [player] is a name or a uuid (a private message matches on either end), [server] a server name,
 * [text] a case-insensitive substring of the text or of a name. [from] and [until] bound the time, both inclusive.
 * When [playerContains] is true, a non-UUID [player] matches as a case-insensitive substring rather than an exact name.
 * [maxCommandPriority] and [maxMessagePriority], when set, leave out the commands, or the private messages, whose [LogRow.priority] is above it (chat has none and is untouched): what a command spy, or a social spy, of that priority may read.
 */
data class LogFilter(
    val kinds: Set<LogKind> = LogKind.entries.toSet(),
    val player: String? = null,
    val server: String? = null,
    val text: String? = null,
    val from: Long? = null,
    val until: Long? = null,
    val playerContains: Boolean = false,
    val maxCommandPriority: Int? = null,
    val maxMessagePriority: Int? = null,
)

/**
 * How many entries of each log there are per stretch of time, for the timeline over the list: [counts] has the start of
 * a stretch ([bucketMillis] long, a multiple of it since the epoch) and the number of entries of each kind in it, the
 * stretches without any left out. [from] and [to] are the first and the last entry's time.
 */
class LogHistogram(val from: Long, val to: Long, val bucketMillis: Long, val counts: Map<Long, Map<LogKind, Long>>) {
    companion object {
        private val SIZES = listOf(1L, 5, 15, 30, 60, 120, 360, 720, 1440, 2880, 10080).map { it * 60_000 }

        /** The smallest of a few round lengths of time that splits [span] into no more than [buckets] stretches. */
        fun bucketFor(span: Long, buckets: Int): Long = SIZES.firstOrNull { span / it < buckets } ?: SIZES.last()
    }
}

/** A server as the logs know it: the plugin [version] it last reported at [seen] (milliseconds), null when it never has. */
class ServerInfo(val name: String, val version: String?, val seen: Long?)

/** Cross-platform database queries for chat, command, and private-message logs shared by Paper, Velocity, and Plan. */
object LogRepository {
    /** The oldest first, whatever a search's order is, so a window reads top to bottom. */
    val chronological: Comparator<LogRow> = compareBy<LogRow>({ it.timestampMillis }, { it.kind.ordinal }, { it.id })

    /** Up to [limit] matching rows, newest first or oldest first. The same millisecond may repeat across two pages. */
    suspend fun search(filter: LogFilter, limit: Int, newestFirst: Boolean = true): List<LogRow> =
        LogStorage.transaction { query(filter, limit, newestFirst) }

    suspend fun find(kind: LogKind, id: Long): LogRow? = LogStorage.transaction { find0(kind, id) }

    /** How many entries of the [LogFilter.kinds] logs match [filter], all of them together. */
    suspend fun count(filter: LogFilter): Long = LogStorage.transaction {
        val serverId = resolveServerId(filter.server)
        if (filter.server != null && serverId == null) return@transaction 0L
        sources.filter { it.kind in filter.kinds }.sumOf { it.total(filter, serverId) }
    }

    /** Fast existence check (`LIMIT 1`) for whether any row of [kind] exists in the database. */
    suspend fun hasAny(kind: LogKind): Boolean = LogStorage.transaction {
        val source = sources.first { it.kind == kind }
        source.table.select(source.id).limit(1).any()
    }

    /**
     * The servers with the version they reported. A server on an older release has not added the columns yet, in which
     * case the names are all there is and every version is unknown.
     */
    suspend fun serverInfos(): List<ServerInfo> = try {
        LogStorage.transaction { ServerTable.selectAll().map { ServerInfo(it[ServerTable.name], it[ServerTable.version], it[ServerTable.seen]) } }
    } catch (e: Exception) {
        servers().map { ServerInfo(it, null, null) }
    }

    /** The names of the servers that have written to these logs. */
    suspend fun servers(): List<String> = LogStorage.transaction { ServerTable.select(ServerTable.name).map { it[ServerTable.name] } }

    /**
     * The entries of [filter] (its [LogFilter.from] and [LogFilter.until] are ignored: the timeline shows all of it) counted
     * per stretch of time, about [buckets] of them over the whole log. Null when nothing matches.
     */
    suspend fun histogram(filter: LogFilter, buckets: Int): LogHistogram? = LogStorage.transaction {
        val all = filter.copy(from = null, until = null)
        val serverId = resolveServerId(all.server)
        if (all.server != null && serverId == null) return@transaction null
        val chosen = sources.filter { it.kind in all.kinds }
        val bounds = chosen.mapNotNull { it.bounds(all, serverId) }
        if (bounds.isEmpty()) return@transaction null
        val from = bounds.minOf { it.first }
        val to = bounds.maxOf { it.second }
        val size = LogHistogram.bucketFor(to - from, buckets)
        val counts = HashMap<Long, MutableMap<LogKind, Long>>()
        for (source in chosen) source.counts(all, size, serverId).forEach { entry -> counts.getOrPut(entry.key) { HashMap() }[source.kind] = entry.value }
        LogHistogram(from, to, size, counts)
    }

    /**
     * The row [kind]/[id] and the up to [radius] matching rows on each side of it in time, oldest first. The row is in
     * even when it doesn't match [filter]. Unless [filter] names a server the window is the row's own server. Null when
     * there is no such row.
     */
    suspend fun around(kind: LogKind, id: Long, filter: LogFilter, radius: Int): List<LogRow>? = LogStorage.transaction {
        val focus = find0(kind, id) ?: return@transaction null
        val scoped = if (filter.server != null) filter else filter.copy(server = focus.server)
        val older = query(scoped.copy(until = focus.timestampMillis), radius + 1, newestFirst = true)
        val newer = query(scoped.copy(from = focus.timestampMillis), radius + 1, newestFirst = false)
        (older + newer + focus).distinctBy { it.key }.sortedWith(chronological)
    }

    private fun resolveServerId(serverName: String?): Int? {
        if (serverName == null) return null
        return ServerTable.select(ServerTable.id)
            .where { ServerTable.name.lowerCase() eq serverName.lowercase() }
            .limit(1)
            .singleOrNull()
            ?.get(ServerTable.id)
    }

    private fun query(filter: LogFilter, limit: Int, newestFirst: Boolean): List<LogRow> {
        val serverId = resolveServerId(filter.server)
        if (filter.server != null && serverId == null) return emptyList()
        val merged = sources.filter { it.kind in filter.kinds }.flatMap { it.select(filter, limit, newestFirst, serverId) }
        return merged.sortedWith(if (newestFirst) chronological.reversed() else chronological).take(limit)
    }

    private fun find0(kind: LogKind, id: Long): LogRow? =
        sources.first { it.kind == kind }.let { source ->
            source.joined().select(source.selectColumns).where { source.id eq id }.limit(1).map(source.read).singleOrNull()
        }

    /** Escapes `%`, `_` and `\` so a substring filter matches literally in SQL LIKE. */
    private fun containsPattern(text: String): LikePattern {
        val escaped = text.lowercase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        return LikePattern("%$escaped%", '\\')
    }

    /** What differs between the tables, so one query serves all of them. */
    private class Source(
        val kind: LogKind,
        val table: Table,
        val id: Column<Long>,
        val server: Column<Int?>,
        val timestamp: Column<Long>,
        val username: Column<String>,
        val text: Column<String>,
        val target: Column<String>?,
        /** The column of the spy priority of a row, null for a log that has none. */
        val priority: Column<Int>?,
        /** Whether a row involves the player, by uuid or by name (lowercase; substring when `contains` is true). */
        val byPlayer: (Uuid?, String, Boolean) -> Op<Boolean>,
        val read: (ResultRow) -> LogRow,
    ) {
        /** Select only the log table's columns plus [ServerTable.name] so older schemas without `version`/`seen` still work. */
        val selectColumns: List<Column<*>> = table.columns + ServerTable.name

        fun joined() = table.join(ServerTable, JoinType.LEFT, server, ServerTable.id)

        private fun conditions(filter: LogFilter, serverId: Int?): List<Op<Boolean>> {
            val conditions = mutableListOf<Op<Boolean>>()
            if (serverId != null) conditions += server eq serverId
            filter.player?.let { conditions += byPlayer(runCatching { Uuid.parse(it) }.getOrNull(), it.lowercase(), filter.playerContains) }
            val max = when (kind) {
                LogKind.COMMAND -> filter.maxCommandPriority
                LogKind.MESSAGE -> filter.maxMessagePriority
                LogKind.CHAT -> null
            }
            if (max != null) priority?.let { conditions += it lessEq max }
            filter.from?.let { conditions += timestamp greaterEq it }
            filter.until?.let { conditions += timestamp lessEq it }
            filter.text?.let { text ->
                val pattern = containsPattern(text)
                val matches: List<Op<Boolean>> = listOfNotNull(this.text, username, target).map { it.lowerCase() like pattern }
                conditions += matches.reduce { a, b -> a or b }
            }
            return conditions
        }

        fun select(filter: LogFilter, limit: Int, newestFirst: Boolean, serverId: Int?): List<LogRow> {
            val conditions = conditions(filter, serverId)
            val order = if (newestFirst) SortOrder.DESC else SortOrder.ASC
            val selected = if (conditions.isEmpty()) joined().select(selectColumns) else joined().select(selectColumns).where { conditions.compoundAnd() }
            return selected.orderBy(timestamp to order, id to order).limit(limit).map(read)
        }

        /** The first and the last time of a matching row, null when none match. */
        fun bounds(filter: LogFilter, serverId: Int?): Pair<Long, Long>? {
            val conditions = conditions(filter, serverId)
            val pred = if (conditions.isEmpty()) Op.TRUE else conditions.compoundAnd()
            // Use indexed LIMIT 1 lookups instead of MIN/MAX full scans when no substring scan is requested.
            if (filter.text == null && !filter.playerContains) {
                val first = table.select(timestamp).where { pred }.orderBy(timestamp to SortOrder.ASC).limit(1).singleOrNull()?.get(timestamp)
                    ?: return null
                val last = table.select(timestamp).where { pred }.orderBy(timestamp to SortOrder.DESC).limit(1).singleOrNull()?.get(timestamp)
                    ?: first
                return first to last
            }
            val first = timestamp.min()
            val last = timestamp.max()
            val row = table.select(first, last).where { pred }.single()
            val a = row[first] ?: return null
            return a to (row[last] ?: a)
        }

        /** How many rows match. */
        fun total(filter: LogFilter, serverId: Int?): Long {
            val n = id.count()
            val conditions = conditions(filter, serverId)
            return table.select(n).where { if (conditions.isEmpty()) Op.TRUE else conditions.compoundAnd() }.single()[n]
        }

        /** Matching rows per stretch of [size] milliseconds, by the start of the stretch. */
        fun counts(filter: LogFilter, size: Long, serverId: Int?): Map<Long, Long> {
            val start = timestamp - (timestamp % size)
            val n = id.count()
            val conditions = conditions(filter, serverId)
            return table.select(start, n).where { if (conditions.isEmpty()) Op.TRUE else conditions.compoundAnd() }.groupBy(start)
                .associate { it[start] to it[n] }
        }
    }

    private val sources = listOf(
        Source(
            LogKind.CHAT, ChatLogTable, ChatLogTable.id, ChatLogTable.server, ChatLogTable.timestamp,
            ChatLogTable.username, ChatLogTable.message, null, null,
            byPlayer = { id, name, contains ->
                when {
                    id != null -> ChatLogTable.uniqueId eq id
                    contains -> ChatLogTable.username.lowerCase() like containsPattern(name)
                    else -> ChatLogTable.username.lowerCase() eq name
                }
            },
            read = {
                LogRow(
                    LogKind.CHAT, it[ChatLogTable.id], it[ChatLogTable.timestamp], it[ChatLogTable.uniqueId].toJavaUuid(),
                    it[ChatLogTable.username], it[ChatLogTable.message], null, it.getOrNull(ServerTable.name),
                )
            },
        ),
        Source(
            LogKind.COMMAND, CommandLogTable, CommandLogTable.id, CommandLogTable.server, CommandLogTable.timestamp,
            CommandLogTable.username, CommandLogTable.command, null, CommandLogTable.priority,
            byPlayer = { id, name, contains ->
                when {
                    id != null -> CommandLogTable.uniqueId eq id
                    contains -> CommandLogTable.username.lowerCase() like containsPattern(name)
                    else -> CommandLogTable.username.lowerCase() eq name
                }
            },
            read = {
                LogRow(
                    LogKind.COMMAND, it[CommandLogTable.id], it[CommandLogTable.timestamp], it[CommandLogTable.uniqueId].toJavaUuid(),
                    it[CommandLogTable.username], it[CommandLogTable.command], null, it.getOrNull(ServerTable.name), it[CommandLogTable.priority],
                )
            },
        ),
        Source(
            LogKind.MESSAGE, MessageLogTable, MessageLogTable.id, MessageLogTable.server, MessageLogTable.timestamp,
            MessageLogTable.sender, MessageLogTable.message, MessageLogTable.receiver, MessageLogTable.priority,
            byPlayer = { id, name, contains ->
                when {
                    id != null -> (MessageLogTable.senderId eq id) or (MessageLogTable.receiverId eq id)
                    contains -> {
                        val pattern = containsPattern(name)
                        (MessageLogTable.sender.lowerCase() like pattern) or (MessageLogTable.receiver.lowerCase() like pattern)
                    }
                    else -> (MessageLogTable.sender.lowerCase() eq name) or (MessageLogTable.receiver.lowerCase() eq name)
                }
            },
            read = {
                LogRow(
                    LogKind.MESSAGE, it[MessageLogTable.id], it[MessageLogTable.timestamp], it[MessageLogTable.senderId]?.toJavaUuid(),
                    it[MessageLogTable.sender], it[MessageLogTable.message], it[MessageLogTable.receiver], it.getOrNull(ServerTable.name), it[MessageLogTable.priority],
                )
            },
        ),
    )
}
