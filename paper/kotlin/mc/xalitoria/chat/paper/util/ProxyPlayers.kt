package mc.xalitoria.chat.paper.util

import com.xalitoria.chat.protocol.Message
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.external.VanishAPI
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

/**
 * Everyone on the proxy, as the proxy last told this server, for tab completion. Empty until the first list arrives
 * (a player joining the proxy sends it), in which case only this server's players are completed.
 */
object ProxyPlayers {
    @Volatile
    private var names: List<String> = []

    @Volatile
    private var byLower: Map<String, String> = emptyMap()

    /** A vanished player's name to the names of the players on this server who can't see them. */
    @Volatile
    private var hidden: Map<String, Set<String>> = emptyMap()

    fun update(players: Message.Players) {
        names = players.names
        byLower = players.names.associateBy { it.lowercase() }
        hidden = players.hidden.mapValues { it.value.toSet() }
    }

    /** The names [viewer] may know about, themselves left out; the console sees everyone. */
    fun visibleTo(viewer: CommandSender): List<String> {
        if (!XaliChat.INSTANCE.config.data.crossServerMessages) return emptyList()
        val isPlayer = viewer is Player
        val seesVanished = isPlayer && VanishAPI.seesVanished(viewer)
        return names.filter { name ->
            name != viewer.name && (!isPlayer || canSeePlayer(viewer, seesVanished, name))
        }
    }

    /** Whether [name] is on the proxy and [viewer] may know it; this server's players always count, vanish aside. */
    fun isOnline(name: String, viewer: Player?): Boolean {
        val local = XaliChat.INSTANCE.server.getPlayerExact(name)
        if (local != null) return if (viewer != null) VanishAPI.canSee(viewer, local) else !VanishAPI.isVanished(local)
        if (!XaliChat.INSTANCE.config.data.crossServerMessages) return false
        val key = byLower[name.lowercase()] ?: return false
        return if (viewer == null) key !in hidden else canSeePlayer(viewer, VanishAPI.seesVanished(viewer), key)
    }

    private fun canSeePlayer(viewer: Player, seesVanished: Boolean, key: String): Boolean {
        if (viewer.name.equals(key, ignoreCase = true)) return true
        val blocked = hidden[key] ?: return true
        return seesVanished && viewer.name !in blocked
    }
}
