package mc.xalitoria.chat.paper.data.db.repository

import com.xalitoria.chat.logs.CommandLogTable
import mc.xalitoria.chat.paper.data.db.DatabaseManager
import mc.xalitoria.chat.paper.data.db.DatabaseManager.dbTransaction
import mc.xalitoria.chat.paper.data.log.CommandLogEntry
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.compoundAnd
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.selectAll
import java.util.UUID
import kotlin.uuid.toJavaUuid
import kotlin.uuid.toKotlinUuid

/** Database persistence and search queries for command log entries. */
object CommandLogRepository {
    suspend fun insertAll(entries: List<CommandLogEntry>) {
        dbTransaction {
            CommandLogTable.batchInsert(entries, shouldReturnGeneratedValues = false) { entry ->
                this[CommandLogTable.server] = DatabaseManager.serverId
                this[CommandLogTable.timestamp] = entry.timestampMillis
                this[CommandLogTable.uniqueId] = entry.uniqueId.toKotlinUuid()
                this[CommandLogTable.username] = entry.username
                this[CommandLogTable.command] = entry.command
                this[CommandLogTable.priority] = entry.priority
            }
        }
    }

    /** How many commands [playerId] ran on this server (everyone when null), since [sinceMillis] if given. */
    suspend fun count(playerId: UUID?, sinceMillis: Long?): Long = dbTransaction {
        fun countWith(serverCond: Op<Boolean>): Long {
            val conditions = mutableListOf<Op<Boolean>>(serverCond)
            if (playerId != null) conditions += CommandLogTable.uniqueId eq playerId.toKotlinUuid()
            if (sinceMillis != null) conditions += CommandLogTable.timestamp greaterEq sinceMillis
            return CommandLogTable.selectAll().where { conditions.compoundAnd() }.count()
        }
        countWith(CommandLogTable.server eq DatabaseManager.serverId) + countWith(CommandLogTable.server.isNull())
    }

    /** [playerId]'s newest commands on this server, newest first. */
    suspend fun recent(playerId: UUID, limit: Int): List<CommandLogEntry> = dbTransaction {
        val kUuid = playerId.toKotlinUuid()
        fun fetch(serverCond: Op<Boolean>): List<CommandLogEntry> = CommandLogTable.selectAll()
            .where { (CommandLogTable.uniqueId eq kUuid) and serverCond }
            .orderBy(CommandLogTable.timestamp to SortOrder.DESC, CommandLogTable.id to SortOrder.DESC)
            .limit(limit)
            .map {
                CommandLogEntry(
                    it[CommandLogTable.timestamp],
                    it[CommandLogTable.uniqueId].toJavaUuid(),
                    it[CommandLogTable.username],
                    it[CommandLogTable.command],
                )
            }
        val current = fetch(CommandLogTable.server eq DatabaseManager.serverId)
        val legacy = fetch(CommandLogTable.server.isNull())
        if (legacy.isEmpty()) current
        else (current + legacy).sortedByDescending { it.timestampMillis }.take(limit)
    }
}
