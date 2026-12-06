package mc.xalitoria.chat.paper.external.protocol

import com.comphenix.protocol.PacketType.Play.Server.ENTITY_METADATA
import com.comphenix.protocol.PacketType.Play.Server.SPAWN_ENTITY
import com.comphenix.protocol.events.ListenerPriority
import com.comphenix.protocol.events.PacketAdapter
import com.comphenix.protocol.events.PacketEvent
import com.comphenix.protocol.wrappers.WrappedDataValue
import mc.xalitoria.chat.paper.XaliChat

/** ProtocolLib packet adapter re-coloring entity custom names inside metadata and spawn packets. */
class EntityListener(plugin: XaliChat) : PacketAdapter(
    plugin,
    ListenerPriority.HIGHEST,
    ENTITY_METADATA,
    SPAWN_ENTITY
) {
    override fun onPacketSending(event: PacketEvent) {
        val packet = event.packet
        when (event.packetType) {
            ENTITY_METADATA -> {
                // 1. Modern Minecraft (1.19.3+) uses List<WrappedDataValue>
                val modList = packet.dataValueCollectionModifier
                if (modList.size() > 0) {
                    val list = modList.readSafely(0) ?: return
                    var newList: ArrayList<WrappedDataValue>? = null
                    for (i in list.indices) {
                        val value = list[i]
                        val orig = value.value
                        val newValue = orig?.protocolor()
                        if (newValue !== orig && newValue != orig) {
                            val out = newList ?: ArrayList<WrappedDataValue>(list.size).also { copy ->
                                for (j in 0 until i) copy.add(list[j])
                                newList = copy
                            }
                            out.add(WrappedDataValue(value.index, value.serializer, newValue))
                        } else {
                            newList?.add(value)
                        }
                    }
                    if (newList != null) modList.write(0, newList)
                    return
                }

                // 2. Fallback WrappedDataWatcher
                val listMod = packet.watchableCollectionModifier.takeIf { it.size() > 0 } ?: return
                val list = listMod.readSafely(0) ?: return
                var changed = false
                for (item in list) {
                    item ?: continue
                    val orig = item.value ?: continue
                    val new = orig.protocolor()
                    if (new !== orig && new != orig) {
                        item.value = new
                        changed = true
                    }
                }
                if (changed) listMod.write(0, list)
            }
            SPAWN_ENTITY -> {
                val mod = packet.dataWatcherModifier
                if (mod.size() > 0) {
                    val watcher = mod.readSafely(0) ?: return
                    if (watcher.protocolorInPlace()) mod.write(0, watcher)
                }
            }
        }
    }
}
