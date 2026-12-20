package mc.xalitoria.chat.paper.external.protocol

import com.comphenix.protocol.PacketType.Play.Server.DISGUISED_CHAT
import com.comphenix.protocol.PacketType.Play.Server.OPEN_WINDOW
import com.comphenix.protocol.PacketType.Play.Server.SET_ACTION_BAR_TEXT
import com.comphenix.protocol.PacketType.Play.Server.SET_SUBTITLE_TEXT
import com.comphenix.protocol.PacketType.Play.Server.SET_TITLE_TEXT
import com.comphenix.protocol.PacketType.Play.Server.SYSTEM_CHAT
import com.comphenix.protocol.events.ListenerPriority
import com.comphenix.protocol.events.PacketAdapter
import com.comphenix.protocol.events.PacketEvent
import mc.xalitoria.chat.paper.XaliChat

/** ProtocolLib packet adapter re-coloring system chat, title, subtitle, action bar, and window title packets. */
class ChatComponentListener(instance: XaliChat) : PacketAdapter(
    instance,
    ListenerPriority.HIGHEST,
    SYSTEM_CHAT,
    DISGUISED_CHAT,
    SET_TITLE_TEXT,
    SET_SUBTITLE_TEXT,
    SET_ACTION_BAR_TEXT,
    OPEN_WINDOW
) {
    override fun onPacketSending(event: PacketEvent) {
        event.packet.chatComponents?.protocolor()
    }
}
