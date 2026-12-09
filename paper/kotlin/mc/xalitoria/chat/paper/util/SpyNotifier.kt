package mc.xalitoria.chat.paper.util

import com.xalitoria.chat.spy.SpyPriority
import com.xalitoria.util.bukkit.SenderPlayer
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.data.constants.Permissions
import mc.xalitoria.chat.paper.external.StaffHook
import net.kyori.adventure.text.Component
import net.xalitoria.staff.StaffChannel
import org.bukkit.entity.Player

/**
 * Tells socialspy watchers about a delivered DM, when their social [SpyPriority] is at least [priority] (the highest of the players in it; operators outrank everyone).
 * Proxied DMs only reach spies on this server.
 */
object SpyNotifier {
    fun notify(
        plugin: XaliChat,
        senderName: String,
        targetName: String,
        message: String,
        priority: Int,
        subject: SenderPlayer? = null,
        body: Component? = null,
        exclude: (Player) -> Boolean = { false },
    ) {
        if (SpyState.socialSpies.isEmpty()) return
        val msg = plugin.messageConfig.data.commands.socialSpy
        val hasRelational = subject != null && msg.hasRelationalPlaceholders
        val shared = if (hasRelational) {
            null
        } else if (body != null) {
            PrivateMessageFormat.composeInfo(body) { sentinel -> msg.format(senderName, targetName, sentinel) { it.resolvePlaceholders(subject, null) } }
        } else {
            StaffHook.renderInfo(msg.format(senderName, targetName, message) { it.resolvePlaceholders(subject, null) })
        }
        SpyState.socialSpies.forEach { id ->
            val viewer = plugin.server.getPlayer(id) ?: return@forEach
            if (!viewer.hasPermission(Permissions.CMD_ADMIN_SPY_SOCIAL) || exclude(viewer) || !SpyPriorities.mayRead(viewer, SpyPriority.Kind.SOCIAL, priority)) return@forEach
            when {
                shared != null -> StaffHook.sendComponent(viewer, StaffChannel.SOCIAL_SPY, shared)
                body != null -> StaffHook.sendComponent(
                    viewer,
                    StaffChannel.SOCIAL_SPY,
                    PrivateMessageFormat.composeInfo(body) { sentinel -> msg.format(senderName, targetName, sentinel) { it.resolvePlaceholders(subject, viewer) } },
                )
                else -> StaffHook.info(viewer, StaffChannel.SOCIAL_SPY, msg.format(senderName, targetName, message) { it.resolvePlaceholders(subject, viewer) })
            }
        }
    }
}
