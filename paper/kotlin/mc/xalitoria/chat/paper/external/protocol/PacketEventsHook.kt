package mc.xalitoria.chat.paper.external.protocol

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.event.PacketListenerAbstract
import com.github.retrooper.packetevents.event.PacketListenerCommon
import com.github.retrooper.packetevents.event.PacketListenerPriority
import com.github.retrooper.packetevents.event.PacketReceiveEvent
import com.github.retrooper.packetevents.event.PacketSendEvent
import com.github.retrooper.packetevents.protocol.component.ComponentTypes
import com.github.retrooper.packetevents.protocol.component.PatchableComponentMap
import com.github.retrooper.packetevents.protocol.component.builtin.item.ItemLore
import com.github.retrooper.packetevents.protocol.entity.data.EntityData
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes
import com.github.retrooper.packetevents.protocol.item.ItemStack as PacketItemStack
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Client.CHAT_SESSION_UPDATE
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Server.ACTION_BAR
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Server.BOSS_BAR
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Server.DISGUISED_CHAT
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Server.ENTITY_METADATA
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Server.OPEN_WINDOW
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Server.PLAYER_INFO_UPDATE
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Server.PLAYER_LIST_HEADER_AND_FOOTER
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Server.SCOREBOARD_OBJECTIVE
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Server.SET_CURSOR_ITEM
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Server.SET_PLAYER_INVENTORY
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Server.SET_SLOT
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Server.SET_TITLE_SUBTITLE
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Server.SET_TITLE_TEXT
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Server.SYSTEM_CHAT_MESSAGE
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Server.TEAMS
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Server.UPDATE_SCORE
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Server.WINDOW_ITEMS
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerActionBar
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBossBar
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDisguisedChat
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerOpenWindow
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerListHeaderAndFooter
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerScoreboardObjective
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetCursorItem
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetPlayerInventory
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetSlot
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetTitleSubtitle
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetTitleText
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSystemChatMessage
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTeams
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerUpdateScore
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerWindowItems
import com.xalitoria.util.message.GCOMP
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug
import net.kyori.adventure.text.Component
import java.util.Optional

/**
 * Registers or removes the PacketEvents packet listeners when PacketEvents is installed.
 * Only this file touches PacketEvents classes, and only after checking the `packetevents` plugin is enabled.
 */
internal object PacketEventsHook {
    private val registrations = ArrayList<PacketListenerCommon>()

    @Synchronized
    fun apply(plugin: XaliChat): Boolean {
        clear()
        if (!plugin.config.data.protocolor) {
            debug("Packet listeners disabled by config")
            return false
        }
        val api = PacketEvents.getAPI()?.takeIf { it.isLoaded || it.isInitialized } ?: return false
        val eventManager = api.eventManager
        registrations.add(eventManager.registerListener(PacketEventsColorListener()))
        registrations.add(eventManager.registerListener(PacketEventsChatSessionDebugListener(plugin)))
        plugin.logger.info("Packet listeners registered (PacketEvents)")
        return true
    }

    @Synchronized
    fun clear() {
        if (registrations.isEmpty()) return
        PacketEvents.getAPI()?.eventManager?.let { manager -> registrations.forEach(manager::unregisterListener) }
        registrations.clear()
    }

    /** Re-colorizes a PacketEvents [PacketItemStack]'s custom name and lore in place. Returns whether anything changed. */
    internal fun protocolorItem(item: PacketItemStack?): Boolean {
        if (item == null || item.isEmpty || !item.hasComponentPatches()) return false
        return protocolorItemComponents(item.components)
    }

    /** Re-colorizes `CUSTOM_NAME` and `LORE` patches in [components] in place. Returns whether anything changed. */
    internal fun protocolorItemComponents(components: PatchableComponentMap): Boolean {
        if (!components.has(ComponentTypes.CUSTOM_NAME) && !components.has(ComponentTypes.LORE)) return false
        var changed = false
        val oldName = components.get(ComponentTypes.CUSTOM_NAME)
        if (oldName != null) {
            val newName = oldName.protocolor()
            if (newName != oldName) {
                components.set(ComponentTypes.CUSTOM_NAME, Optional.of(newName))
                changed = true
            }
        }
        val oldLore = components.get(ComponentTypes.LORE)
        if (oldLore != null && oldLore.lines.isNotEmpty()) {
            val lines = oldLore.lines
            val newLines = ArrayList<Component>(lines.size)
            var loreChanged = false
            for (line in lines) {
                val colored = line.protocolor()
                if (colored != line) loreChanged = true
                newLines.add(colored)
            }
            if (loreChanged) {
                components.set(ComponentTypes.LORE, Optional.of(ItemLore(newLines)))
                changed = true
            }
        }
        return changed
    }

    /** Re-colorizes text-bearing entries in an entity metadata list in place. Returns whether any entry changed. */
    @Suppress("UNCHECKED_CAST", "DEPRECATION")
    internal fun protocolorEntityData(entries: List<EntityData<*>>): Boolean {
        var changed = false
        for (entry in entries) {
            val type = entry.type
            if (type !== EntityDataTypes.ADV_COMPONENT &&
                type !== EntityDataTypes.OPTIONAL_ADV_COMPONENT &&
                type !== EntityDataTypes.COMPONENT &&
                type !== EntityDataTypes.OPTIONAL_COMPONENT
            ) continue
            // Dispatch on runtime value type too: ADV_COMPONENT and COMPONENT share a protocol ID and compare equal().
            when (val orig = entry.value) {
                is Component -> {
                    val colored = orig.protocolor()
                    if (colored != orig) {
                        (entry as EntityData<Component>).value = colored
                        changed = true
                    }
                }
                is String -> {
                    if (orig.isNotBlank()) {
                        val colored = protocolorJson(orig)
                        if (colored != orig) {
                            (entry as EntityData<String>).value = colored
                            changed = true
                        }
                    }
                }
                is Optional<*> -> {
                    when (val present = orig.orElse(null)) {
                        is Component -> {
                            val colored = present.protocolor()
                            if (colored != present) {
                                (entry as EntityData<Optional<Component>>).value = Optional.of(colored)
                                changed = true
                            }
                        }
                        is String -> {
                            if (present.isNotBlank()) {
                                val colored = protocolorJson(present)
                                if (colored != present) {
                                    (entry as EntityData<Optional<String>>).value = Optional.of(colored)
                                    changed = true
                                }
                            }
                        }
                    }
                }
            }
        }
        return changed
    }

    private fun protocolorJson(rawJson: String): String {
        val component = GCOMP.deserialize(rawJson)
        val colored = component.protocolor()
        return if (colored == component) rawJson else GCOMP.serialize(colored)
    }
}

/** Outgoing PacketEvents listener re-coloring chat, titles, action bar, boss bars, tab list, scoreboards, entities, and items. */
private class PacketEventsColorListener : PacketListenerAbstract(PacketListenerPriority.HIGHEST) {
    override fun onPacketSend(event: PacketSendEvent) {
        if (event.isCancelled) return
        when (event.packetType) {
            BOSS_BAR -> {
                val packet = WrapperPlayServerBossBar(event)
                val action = packet.action
                if (action != WrapperPlayServerBossBar.Action.ADD && action != WrapperPlayServerBossBar.Action.UPDATE_TITLE) return
                val orig = packet.title ?: return
                val colored = orig.protocolor()
                if (colored != orig) {
                    packet.title = colored
                    event.markForReEncode(true)
                }
            }

            SYSTEM_CHAT_MESSAGE -> {
                val packet = WrapperPlayServerSystemChatMessage(event)
                val orig = packet.message ?: return
                val colored = orig.protocolor()
                if (colored != orig) {
                    packet.message = colored
                    event.markForReEncode(true)
                }
            }

            DISGUISED_CHAT -> {
                val packet = WrapperPlayServerDisguisedChat(event)
                val orig = packet.message ?: return
                val colored = orig.protocolor()
                if (colored != orig) {
                    packet.message = colored
                    event.markForReEncode(true)
                }
            }

            SET_TITLE_TEXT -> {
                val packet = WrapperPlayServerSetTitleText(event)
                val orig = packet.title ?: return
                val colored = orig.protocolor()
                if (colored != orig) {
                    packet.title = colored
                    event.markForReEncode(true)
                }
            }

            SET_TITLE_SUBTITLE -> {
                val packet = WrapperPlayServerSetTitleSubtitle(event)
                val orig = packet.subtitle ?: return
                val colored = orig.protocolor()
                if (colored != orig) {
                    packet.subtitle = colored
                    event.markForReEncode(true)
                }
            }

            ACTION_BAR -> {
                val packet = WrapperPlayServerActionBar(event)
                val orig = packet.actionBarText ?: return
                val colored = orig.protocolor()
                if (colored != orig) {
                    packet.actionBarText = colored
                    event.markForReEncode(true)
                }
            }

            OPEN_WINDOW -> {
                val packet = WrapperPlayServerOpenWindow(event)
                val orig = packet.title ?: return
                val colored = orig.protocolor()
                if (colored != orig) {
                    packet.title = colored
                    event.markForReEncode(true)
                }
            }

            PLAYER_LIST_HEADER_AND_FOOTER -> {
                val packet = WrapperPlayServerPlayerListHeaderAndFooter(event)
                var changed = false
                packet.header?.let { orig ->
                    val colored = orig.protocolor()
                    if (colored != orig) {
                        packet.header = colored
                        changed = true
                    }
                }
                packet.footer?.let { orig ->
                    val colored = orig.protocolor()
                    if (colored != orig) {
                        packet.footer = colored
                        changed = true
                    }
                }
                if (changed) event.markForReEncode(true)
            }

            PLAYER_INFO_UPDATE -> {
                val packet = WrapperPlayServerPlayerInfoUpdate(event)
                val actions = packet.actions
                val entries = packet.entries
                debug(
                    "PLAYER_INFO_UPDATE to {0}: actions={1}, entries={2}, withChatSession={3}",
                    event.user.name, actions, entries.size, entries.count { it.chatSession != null },
                )
                // Only touch display names when UPDATE_DISPLAY_NAME is present so chat-session packets stay untouched.
                if (WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_DISPLAY_NAME !in actions) return
                var changed = false
                for (entry in entries) {
                    val orig = entry.displayName ?: continue
                    val colored = orig.protocolor()
                    if (colored != orig) {
                        entry.displayName = colored
                        changed = true
                    }
                }
                if (changed) {
                    debug("PLAYER_INFO_UPDATE to {0}: rewrote display names, actions={1}", event.user.name, actions)
                    event.markForReEncode(true)
                }
            }

            SCOREBOARD_OBJECTIVE -> {
                val packet = WrapperPlayServerScoreboardObjective(event)
                val mode = packet.mode
                if (mode != WrapperPlayServerScoreboardObjective.ObjectiveMode.CREATE &&
                    mode != WrapperPlayServerScoreboardObjective.ObjectiveMode.UPDATE
                ) return
                val orig = packet.displayName ?: return
                val colored = orig.protocolor()
                if (colored != orig) {
                    packet.displayName = colored
                    event.markForReEncode(true)
                }
            }

            TEAMS -> {
                val info = WrapperPlayServerTeams(event).teamInfo.orElse(null) ?: return
                var changed = false
                info.displayName?.let { orig ->
                    val colored = orig.protocolor()
                    if (colored != orig) {
                        info.displayName = colored
                        changed = true
                    }
                }
                info.prefix?.let { orig ->
                    val colored = orig.protocolor()
                    if (colored != orig) {
                        info.prefix = colored
                        changed = true
                    }
                }
                info.suffix?.let { orig ->
                    val colored = orig.protocolor()
                    if (colored != orig) {
                        info.suffix = colored
                        changed = true
                    }
                }
                if (changed) event.markForReEncode(true)
            }

            UPDATE_SCORE -> {
                val packet = WrapperPlayServerUpdateScore(event)
                val orig = packet.entityDisplayName ?: return
                val colored = orig.protocolor()
                if (colored != orig) {
                    packet.entityDisplayName = colored
                    event.markForReEncode(true)
                }
            }

            ENTITY_METADATA -> {
                val metadata = WrapperPlayServerEntityMetadata(event).entityMetadata ?: return
                if (PacketEventsHook.protocolorEntityData(metadata)) event.markForReEncode(true)
            }

            SET_SLOT -> if (PacketEventsHook.protocolorItem(WrapperPlayServerSetSlot(event).item)) event.markForReEncode(true)

            WINDOW_ITEMS -> {
                val packet = WrapperPlayServerWindowItems(event)
                var changed = false
                for (item in packet.items) if (PacketEventsHook.protocolorItem(item)) changed = true
                if (PacketEventsHook.protocolorItem(packet.carriedItem.orElse(null))) changed = true
                if (changed) event.markForReEncode(true)
            }

            SET_CURSOR_ITEM -> if (PacketEventsHook.protocolorItem(WrapperPlayServerSetCursorItem(event).stack)) event.markForReEncode(true)

            SET_PLAYER_INVENTORY -> if (PacketEventsHook.protocolorItem(WrapperPlayServerSetPlayerInventory(event).stack)) event.markForReEncode(true)

            else -> Unit
        }
    }
}

/** Logs each client chat-session update (debug only), to tell a client or proxy key problem from a plugin one. Never changes packets. */
private class PacketEventsChatSessionDebugListener(private val plugin: XaliChat) : PacketListenerAbstract(PacketListenerPriority.MONITOR) {
    override fun onPacketReceive(event: PacketReceiveEvent) {
        if (event.packetType != CHAT_SESSION_UPDATE) return
        debug(
            "CHAT_SESSION_UPDATE from {0}: canceled={1}, online-mode={2}, enforce-secure-profile={3}",
            event.user.name, event.isCancelled, plugin.server.onlineMode,
            plugin.server.isEnforcingSecureProfiles,
        )
    }
}
