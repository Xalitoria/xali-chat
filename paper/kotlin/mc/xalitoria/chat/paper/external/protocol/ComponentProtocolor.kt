package mc.xalitoria.chat.paper.external.protocol

import com.xalitoria.util.message.MINI
import com.xalitoria.util.message.toComponent
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TranslatableComponent
import net.kyori.adventure.text.TranslationArgument
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.event.HoverEvent
import org.bukkit.inventory.ItemStack

private const val CLICK_TOKEN = "xalicolorclick"

/** Packet interception backend selected for `protocolor`. */
internal enum class ProtocolBackend(val displayName: String) {
    PACKET_EVENTS("PacketEvents"),
    PROTOCOL_LIB("ProtocolLib"),
    NONE("none"),
}

/** Auto-detects the packet backend to use for `protocolor`, preferring PacketEvents over ProtocolLib. */
internal fun selectProtocolBackend(
    enabled: Boolean,
    packetEventsAvailable: Boolean,
    protocolLibAvailable: Boolean,
): ProtocolBackend = when {
    !enabled -> ProtocolBackend.NONE
    packetEventsAvailable -> ProtocolBackend.PACKET_EVENTS
    protocolLibAvailable -> ProtocolBackend.PROTOCOL_LIB
    else -> ProtocolBackend.NONE
}

/**
 * Colors the component by a round trip through MiniMessage. Click values are not text to color: a copied or suggested
 * command must reach the player as it was, so they leave the component for the round trip and come back after it.
 *
 * Kept separate from the ProtocolLib helpers in [Utils.kt] and the PacketEvents hook in [PacketEventsHook.kt] so
 * callers that only use Adventure (such as `/chatlog`) never load classes from either optional packet plugin.
 */
internal fun Component.protocolor(): Component {
    val clicks = ArrayList<ClickEvent<*>>()
    val shielded = mapClicks { event ->
        // Only a text value (a command, a link, text to copy) is shielded; a page number or a callback has nothing to color.
        if (event.payload() !is ClickEvent.Payload.Text) return@mapClicks event
        clicks += event
        @Suppress("UNCHECKED_CAST")
        ClickEvent.clickEvent(event.action() as ClickEvent.Action<ClickEvent.Payload.Text>, ClickEvent.Payload.string("$CLICK_TOKEN${clicks.lastIndex}"))
    }
    if (clicks.isEmpty()) return MINI.serialize(this).toComponent()
    return MINI.serialize(shielded).toComponent().mapClicks { event ->
        val value = (event.payload() as? ClickEvent.Payload.Text)?.value()
        val index = value?.removePrefix(CLICK_TOKEN)?.takeIf { value != it }?.toIntOrNull()
        clicks.getOrNull(index ?: return@mapClicks event) ?: event
    }
}

/** Every click event in the component, its children, its hover text and its translation arguments, mapped. */
private fun Component.mapClicks(transform: (ClickEvent<*>) -> ClickEvent<*>): Component {
    var result = this
    clickEvent()?.let { result = result.clickEvent(transform(it)) }
    hoverEvent()?.let { hover ->
        val value = hover.value()
        if (hover.action() == HoverEvent.Action.SHOW_TEXT && value is Component)
            result = result.hoverEvent(HoverEvent.showText(value.mapClicks(transform)))
    }
    if (children().isNotEmpty()) result = result.children(children().map { it.mapClicks(transform) })
    if (result is TranslatableComponent && result.arguments().isNotEmpty())
        result = result.arguments(result.arguments().map { argument ->
            val value = argument.value()
            if (value is Component) TranslationArgument.component(value.mapClicks(transform)) else argument
        })
    return result
}

/** Returns a cloned [ItemStack] with its custom display name and lore colorized via [protocolor], or [this] when unchanged. */
internal fun ItemStack.protocolor(): ItemStack {
    if (type.isAir || !hasItemMeta()) return this
    val meta = itemMeta ?: return this
    val hasName = meta.hasCustomName()
    val hasLore = meta.hasLore()
    if (!hasName && !hasLore) return this
    var changed = false
    if (hasName) {
        val oldName = meta.customName()
        val newName = oldName?.protocolor()
        if (newName != oldName) {
            meta.customName(newName)
            changed = true
        }
    }
    if (hasLore) {
        val oldLore = meta.lore()
        if (!oldLore.isNullOrEmpty()) {
            val newLore = ArrayList<Component>(oldLore.size)
            var loreChanged = false
            for (line in oldLore) {
                val colored = line.protocolor()
                if (colored != line) loreChanged = true
                newLore.add(colored)
            }
            if (loreChanged) {
                meta.lore(newLore)
                changed = true
            }
        }
    }
    if (!changed) return this
    return clone().apply { itemMeta = meta }
}
