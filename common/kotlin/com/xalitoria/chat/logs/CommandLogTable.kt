package com.xalitoria.chat.logs

import org.jetbrains.exposed.v1.core.Table

/** One row per command a player ran, as typed (without the leading slash). */
object CommandLogTable : Table(LogStorage.tableName("command_log")) {
    val id = long("id").autoIncrement()

    /** Null for rows written before servers were tracked. */
    val server = reference("server_id", ServerTable.id).nullable()
    val timestamp = long("timestamp")
    val uniqueId = uuid("unique_id")
    val username = varchar("username", 32)
    val command = text("command")

    /** The command [com.xalitoria.chat.spy.SpyPriority] of the player when they ran it; the spies and the history show a command only to a spy of at least this. 0 for rows from before it was kept. */
    val priority = integer("priority").default(0)

    override val primaryKey = PrimaryKey(id)

    init {
        // Matches the searches: one server (or one player) over a time range, newest first.
        index(false, timestamp)
        index(false, server, timestamp)
        index(false, uniqueId, timestamp)
    }
}
