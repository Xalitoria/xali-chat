package mc.xalitoria.chat.paper.external.protocol

import com.comphenix.protocol.ProtocolLibrary
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug

/**
 * Registers or removes the ProtocolLib packet listeners when ProtocolLib is installed and used as the fallback backend.
 * Only ProtocolLib-specific files touch ProtocolLib classes, and only after checking the plugin is enabled.
 */
internal object ProtocolHook {
    fun apply(plugin: XaliChat): Boolean {
        val manager = ProtocolLibrary.getProtocolManager() ?: return false
        manager.removePacketListeners(plugin)
        if (!plugin.config.data.protocolor) {
            debug("Packet listeners disabled by config")
            return false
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
        plugin.logger.info("Packet listeners registered (ProtocolLib)")
        return true
    }

    fun clear(plugin: XaliChat) {
        ProtocolLibrary.getProtocolManager()?.removePacketListeners(plugin)
    }
}
