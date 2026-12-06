package mc.xalitoria.chat.paper.external.protocol

import com.comphenix.protocol.PacketType.Play.Server.SET_SLOT
import com.comphenix.protocol.PacketType.Play.Server.WINDOW_ITEMS
import com.comphenix.protocol.events.ListenerPriority
import com.comphenix.protocol.events.PacketAdapter
import com.comphenix.protocol.events.PacketEvent
import mc.xalitoria.chat.paper.XaliChat

/** ProtocolLib packet adapter re-coloring item display names and lore in container slot packets. */
class ItemContainerListener(plugin: XaliChat) : PacketAdapter(
    plugin,
    ListenerPriority.HIGHEST,
    SET_SLOT,
    WINDOW_ITEMS
) {
    override fun onPacketSending(event: PacketEvent) {
        val packet = event.packet
        when (event.packetType) {
            SET_SLOT -> {
                val mod = packet.itemModifier
                val orig = mod.readSafely(0) ?: return
                val colored = orig.protocolor()
                if (colored !== orig) mod.write(0, colored)
            }
            WINDOW_ITEMS -> {
                val list = packet.itemListModifier
                val items = list.readSafely(0) ?: return
                var updated: ArrayList<org.bukkit.inventory.ItemStack>? = null
                for (i in items.indices) {
                    val orig = items[i]
                    val colored = orig.protocolor()
                    if (colored !== orig) {
                        val copy = updated ?: ArrayList<org.bukkit.inventory.ItemStack>(items.size).also { out ->
                            for (j in 0 until i) out.add(items[j])
                            updated = out
                        }
                        copy.add(colored)
                    } else {
                        updated?.add(orig)
                    }
                }
                if (updated != null) list.write(0, updated)
            }
        }
    }
}
