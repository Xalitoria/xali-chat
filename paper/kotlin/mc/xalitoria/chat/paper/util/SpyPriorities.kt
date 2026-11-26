package mc.xalitoria.chat.paper.util

import com.xalitoria.chat.protocol.Message
import com.xalitoria.chat.spy.SpyPriority
import mc.xalitoria.chat.paper.XaliChat
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.bukkit.permissions.Permissible

/**
 * What the spies of this server may read: the priority of a player (see [SpyPriority]) from their operator status and the `xalichat.spy.priority.<n>` nodes they hold now.
 * A command and a private message are stored with the priority of the players in them, so that the history, which reads them long after the players have gone, applies the same rule as the live spies.
 */
object SpyPriorities {
    /** The priority of [who]: [SpyPriority.OPERATOR] for an operator (and the console), else the highest `xalichat.spy.priority.<n>`, else 0. */
    fun of(who: Permissible): Int =
        SpyPriority.of(who.isOp, who.effectivePermissions.asSequence().filter { it.value }.map { it.permission }.asIterable())

    /** The priority of the player with [id] when they are on this server, else 0. */
    fun of(plugin: XaliChat, id: java.util.UUID?): Int = id?.let { plugin.server.getPlayer(it) }?.let(::of) ?: SpyPriority.NONE

    /** Whether [viewer] may read a line whose most senior player has [subject] priority. */
    fun mayRead(viewer: Player, subject: Int): Boolean = SpyPriority.mayRead(of(viewer), subject)

    /** Tells the proxy what [player]'s priority is, for the history there. Nothing is sent without a proxy. */
    fun report(plugin: XaliChat, player: Player) {
        plugin.messenger.send(Message.PriorityReport(player.uniqueId, of(player)))
    }

    /** [of] for a sender that may be the console: the larger of the two, for the priority of a message between them. */
    fun of(sender: CommandSender, other: CommandSender?): Int = maxOf(of(sender), other?.let(::of) ?: SpyPriority.NONE)
}
