package net.xalitoria.chat

import org.bukkit.entity.Player
import java.util.UUID

/**
 * A say in who may send a private message to whom, for plugins such as a friend list. Register an implementation in
 * Bukkit's services manager, and XaliChat consults every registered gate before delivering a message to a player on
 * this server (whether sent locally or relayed through the proxy).
 *
 * A message goes through only if every registered gate allows it. Senders with `xalichat.bypass.message.ignore` skip
 * gates, as they skip a player's ignore list. Registrations are removed automatically when the owning plugin disables.
 */
fun interface PrivateMessageGate {
    /**
     * Whether [sender] may message [receiver], who is on this server. [sender] is null for the console and for anything
     * that isn't a player. It is asked on the server's main thread for every message, so it must answer from memory.
     */
    fun allows(sender: UUID?, receiver: Player): Boolean
}
