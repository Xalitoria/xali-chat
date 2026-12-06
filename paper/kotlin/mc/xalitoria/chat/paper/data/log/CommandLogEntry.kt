package mc.xalitoria.chat.paper.data.log

import com.xalitoria.util.serial.UniqueId
import kotlinx.serialization.Serializable

/** One buffered or queried player command execution log record. */
@Serializable
data class CommandLogEntry(
    val timestampMillis: Long,
    val uniqueId: UniqueId,
    val username: String,
    /** The command as typed, without the leading slash. */
    val command: String,
    /** The [com.xalitoria.chat.spy.SpyPriority] of the player, which decides who of the spies reads it. */
    val priority: Int = 0,
)
