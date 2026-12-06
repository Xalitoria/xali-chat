package mc.xalitoria.chat.paper.listener

import com.xalitoria.chat.spy.SpyPriority
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug
import mc.xalitoria.chat.paper.data.constants.CommandAliases
import mc.xalitoria.chat.paper.data.constants.Permissions
import mc.xalitoria.chat.paper.external.StaffHook
import net.xalitoria.staff.StaffChannel
import mc.xalitoria.chat.paper.util.SpyPriorities
import mc.xalitoria.chat.paper.util.SpyState
import mc.xalitoria.chat.paper.util.resolvePlaceholders
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerCommandPreprocessEvent

/**
 * Shows players' commands to commandspy watchers whose command [SpyPriority] is at least the player's (operators outrank everyone). Message commands are skipped; socialspy covers them.
 */
class CommandSpyEvent(private val plugin: XaliChat) : Listener {

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onCommandPreprocess(event: PlayerCommandPreprocessEvent) {
        if (SpyState.commandSpies.isEmpty()) return

        val player = event.player
        val raw = event.message.removePrefix("/")
        // `/xalichat msg ...` is a message command too, so look past the root label.
        val words = raw.lowercase().split(' ')
        val label = words[0].substringAfter(':')
        if ((if (label in CommandAliases.XALICHAT) words.getOrElse(1) { "" }.substringAfter(':') else label) in CommandAliases.PRIVATE) return

        debug("Command spy: /{0} by {1} shown to {2} watchers", raw.substringBefore(' '), player.name, SpyState.commandSpies.size)
        val msg = plugin.messageConfig.data.commands.commandSpy
        val priority = SpyPriorities.of(player, SpyPriority.Kind.COMMAND)
        // Hoist non-relational formatting and component parsing outside the viewer loop.
        val shared = if (msg.hasRelationalPlaceholders) null else StaffHook.renderInfo(msg.format(player.name, raw) { it.resolvePlaceholders(player, null) })
        SpyState.commandSpies.forEach { id ->
            val viewer = plugin.server.getPlayer(id) ?: return@forEach
            if (viewer.uniqueId == player.uniqueId || !viewer.hasPermission(Permissions.CMD_ADMIN_SPY_COMMAND)) return@forEach
            // A spy reads only players of their own priority or lower; operators read everyone.
            if (!SpyPriorities.mayRead(viewer, SpyPriority.Kind.COMMAND, priority)) return@forEach
            if (shared != null) StaffHook.sendComponent(viewer, StaffChannel.COMMAND_SPY, shared)
            else StaffHook.info(viewer, StaffChannel.COMMAND_SPY, msg.format(player.name, raw) { it.resolvePlaceholders(player, viewer) })
        }
    }
}
