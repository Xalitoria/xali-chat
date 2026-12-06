package mc.xalitoria.chat.paper.util

import com.xalitoria.chat.protocol.Message
import com.xalitoria.chat.spy.SpyPriority
import com.xalitoria.chat.spy.SpyPriority.Kind
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.external.VanishAPI
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.bukkit.permissions.Permissible
import java.util.UUID

/**
 * What the spies of this server may read: the priority of a player for each spy (see [SpyPriority]) from their operator status and the `xalichat.admin.spy.<command|social>.<n>` nodes they hold now.
 * A command and a private message are stored with the priority of the players in them, so that the history, which reads them long after the players have gone, applies the same rule as the live spies.
 */
object SpyPriorities {
    /** The [kind] priority of [who]: [SpyPriority.OPERATOR] for an operator (and the console), else the highest `xalichat.admin.spy.<kind>.<n>`, else 0. */
    fun of(who: Permissible, kind: Kind): Int {
        if (who.isOp) return SpyPriority.OPERATOR
        val prefix = kind.node
        val prefixLen = prefix.length
        var best = SpyPriority.NONE
        for (info in who.effectivePermissions) {
            if (!info.value) continue
            val node = info.permission
            if (!node.startsWith(SpyPriority.ALL, ignoreCase = true)) continue
            if (node.equals("${SpyPriority.ALL}*", ignoreCase = true)) return SpyPriority.OPERATOR
            if (node.length <= prefixLen || !node.startsWith(prefix, ignoreCase = true)) continue
            if (node.length == prefixLen + 1 && node[prefixLen] == '*') return SpyPriority.OPERATOR
            val number = node.substring(prefixLen).toLongOrNull()?.takeIf { it >= 0 } ?: continue
            best = maxOf(best, number.coerceAtMost((SpyPriority.OPERATOR - 1).toLong()).toInt())
        }
        return best
    }

    /** The [kind] priority of the player with [id] when they are on this server, else 0. */
    fun of(plugin: XaliChat, id: UUID?, kind: Kind): Int = id?.let { plugin.server.getPlayer(it) }?.let { of(it, kind) } ?: SpyPriority.NONE

    /** The larger [kind] priority of [sender] and [other] (nobody counts for 0): the priority of a message between them. */
    fun of(sender: CommandSender, other: CommandSender?, kind: Kind): Int = maxOf(of(sender, kind), other?.let { of(it, kind) } ?: SpyPriority.NONE)

    /** Whether [viewer] may read a line of [kind] whose most senior player has [subject] priority. */
    fun mayRead(viewer: Player, kind: Kind, subject: Int): Boolean = SpyPriority.mayRead(of(viewer, kind), subject)

    /** Tells the proxy what [player]'s priorities and vanish state are. Nothing is sent without a proxy. */
    fun report(plugin: XaliChat, player: Player, vanished: Boolean = VanishAPI.isVanished(player)) {
        plugin.messenger.send(Message.PriorityReport(player.uniqueId, of(player, Kind.COMMAND), of(player, Kind.SOCIAL), vanished))
    }
}
