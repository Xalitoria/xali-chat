package com.xalitoria.chat.logs

import org.jetbrains.exposed.v1.core.Table

/**
 * One row per private message that was delivered, on the sender's server. The console has no id, and neither does a
 * receiver on another server, which the sender's server only knows by name.
 */
object MessageLogTable : Table(LogStorage.tableName("message_log")) {
    val id = long("id").autoIncrement()

    /** Null for rows written before servers were tracked. */
    val server = reference("server_id", ServerTable.id).nullable()
    val timestamp = long("timestamp")
    val senderId = uuid("sender_id").nullable()
    val sender = varchar("sender", 32)
    val receiverId = uuid("receiver_id").nullable()
    val receiver = varchar("receiver", 32)
    val message = text("message")

    /** The highest social [com.xalitoria.chat.spy.SpyPriority] of the two players, as far as the sender's server knew it; the social spy and the history show a message only to a spy of at least this. 0 for rows from before it was kept. */
    val priority = integer("priority").default(0)

    override val primaryKey = PrimaryKey(id)

    init {
        index(false, timestamp)
        index(false, server, timestamp)
        index(false, senderId, timestamp)
        index(false, receiverId, timestamp)
    }
}
