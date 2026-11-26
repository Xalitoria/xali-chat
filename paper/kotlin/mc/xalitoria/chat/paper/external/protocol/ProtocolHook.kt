package mc.xalitoria.chat.paper.external.protocol

import com.comphenix.protocol.ProtocolLibrary
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug

/**
 * Registers or removes the ProtocolLib packet listeners when ProtocolLib is installed.
 * Only this package touches ProtocolLib classes, and only after checking the plugin is enabled.
 */
internal object ProtocolHook {
    fun apply(plugin: XaliChat) {
        val manager = ProtocolLibrary.getProtocolManager() ?: return
        manager.removePacketListeners(plugin)
        if (!plugin.config.data.protocolor) {
            debug("Packet listeners disabled by config")
            return
        }
        listOf(
            BossBarListener(plugin),
            ChatSessionDebugListener(plugin),
            ChatComponentListener(plugin),
            EntityListener(plugin),
            ItemContainerListener(plugin),
            ScoreboardListener(plugin),
            TabListListener(plugin),
        ).forEach(manager::addPacketListener)
        plugin.logger.info("Packet listeners registered")
    }

    fun clear(plugin: XaliChat) {
        ProtocolLibrary.getProtocolManager()?.removePacketListeners(plugin)
    }
}
