import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.PacketEventsAPI
import com.github.retrooper.packetevents.injector.ChannelInjector
import com.github.retrooper.packetevents.manager.player.PlayerManager
import com.github.retrooper.packetevents.manager.protocol.ProtocolManager
import com.github.retrooper.packetevents.manager.server.ServerManager
import com.github.retrooper.packetevents.manager.server.ServerVersion
import com.github.retrooper.packetevents.netty.NettyManager
import io.github.retrooper.packetevents.netty.NettyManagerImpl
import com.github.retrooper.packetevents.protocol.component.ComponentTypes
import com.github.retrooper.packetevents.protocol.component.PatchableComponentMap
import com.github.retrooper.packetevents.protocol.component.StaticComponentMap
import com.github.retrooper.packetevents.protocol.component.builtin.item.ItemLore
import com.github.retrooper.packetevents.protocol.entity.data.EntityData
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes
import com.xalitoria.util.message.GCOMP
import com.xalitoria.util.message.PLAIN
import mc.xalitoria.chat.paper.external.protocol.PacketEventsHook
import mc.xalitoria.chat.paper.external.protocol.ProtocolBackend
import mc.xalitoria.chat.paper.external.protocol.protocolor
import mc.xalitoria.chat.paper.external.protocol.selectProtocolBackend
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Protocolor {
    private fun Component.flatten(): List<Component> = listOf(this) + children().flatMap { it.flatten() }

    /** The text of a click that carries one (a command, a link, text to copy). */
    private fun ClickEvent<*>.text(): String? = (payload() as? ClickEvent.Payload.Text)?.value()

    @Test
    fun clickValueStaysUnmodified() {
        val command = "/lp group comet meta removeprefix 10 &l{#ffdd22>}ᴄᴏᴍᴇᴛ{#ffff99<}"
        val component = Component.text("[click] &cred").clickEvent(ClickEvent.copyToClipboard(command))
        val result = component.protocolor()
        val clicks = result.flatten().mapNotNull { it.clickEvent() }
        assertEquals(true, clicks.isNotEmpty())
        clicks.forEach { assertEquals(command, it.text()) }
    }

    @Test
    fun otherActionsAndNestedClicksStayUnmodified() {
        val value = "&c/say {#ffdd22>}hi{#ffff99<}"
        val inner = Component.text("inner").clickEvent(ClickEvent.suggestCommand(value))
        val component = Component.text("&aouter ").clickEvent(ClickEvent.runCommand(value))
            .append(inner)
            .hoverEvent(net.kyori.adventure.text.event.HoverEvent.showText(Component.text("tip").clickEvent(ClickEvent.openUrl("https://example.com/&c"))))
        val result = component.protocolor()
        val clicks = result.flatten().mapNotNull { it.clickEvent() }.map { it.action() to it.text() }.toSet()
        assertEquals(setOf<Pair<ClickEvent.Action<*>, String?>>(ClickEvent.Action.RUN_COMMAND to value, ClickEvent.Action.SUGGEST_COMMAND to value), clicks)
        val text = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(result)
        assertEquals("outer inner", text)
    }

    @Test
    fun pageClickSurvives() {
        val result = Component.text("next").clickEvent(ClickEvent.changePage(3)).protocolor()
        val click = result.flatten().firstNotNullOf { it.clickEvent() }
        assertEquals(ClickEvent.Action.CHANGE_PAGE, click.action())
        assertEquals(3, (click.payload() as ClickEvent.Payload.Int).integer())
    }

    @Test
    fun legacyResetInsideStyledComponentDoesNotLeakClosingTags() {
        val styled = Component.text("\"&atest&r\"", NamedTextColor.WHITE)
            .decoration(TextDecoration.OBFUSCATED, false)
            .decoration(TextDecoration.BOLD, false)
            .decoration(TextDecoration.STRIKETHROUGH, false)
            .decoration(TextDecoration.UNDERLINED, false)
            .decoration(TextDecoration.ITALIC, false)
        val result = styled.protocolor()
        assertEquals("\"test\"", PLAIN.serialize(result))
        assertTrue(result.flatten().any { it.color() == NamedTextColor.GREEN })
    }

    @Test
    fun backendAutoDetectionPrefersPacketEventsOverProtocolLib() {
        assertEquals(
            ProtocolBackend.PACKET_EVENTS,
            selectProtocolBackend(enabled = true, packetEventsAvailable = true, protocolLibAvailable = true),
        )
        assertEquals(
            ProtocolBackend.PACKET_EVENTS,
            selectProtocolBackend(enabled = true, packetEventsAvailable = true, protocolLibAvailable = false),
        )
        assertEquals(
            ProtocolBackend.PROTOCOL_LIB,
            selectProtocolBackend(enabled = true, packetEventsAvailable = false, protocolLibAvailable = true),
        )
        assertEquals(
            ProtocolBackend.NONE,
            selectProtocolBackend(enabled = true, packetEventsAvailable = false, protocolLibAvailable = false),
        )
        assertEquals(
            ProtocolBackend.NONE,
            selectProtocolBackend(enabled = false, packetEventsAvailable = true, protocolLibAvailable = true),
        )
    }

    @Test
    fun packetEventsItemColorizesCustomNameAndLore() {
        ensurePacketEventsApi()
        assertFalse(PacketEventsHook.protocolorItem(null))
        assertFalse(PacketEventsHook.protocolorItemComponents(PatchableComponentMap(StaticComponentMap.EMPTY)))

        val loreLines: List<Component> = [Component.text("&7Tier 1"), Component.text("Plain line")]
        val components = PatchableComponentMap(StaticComponentMap.EMPTY).apply {
            set(ComponentTypes.CUSTOM_NAME, Optional.of(Component.text("&cFlame Blade")))
            set(ComponentTypes.LORE, Optional.of(ItemLore(loreLines)))
        }
        assertTrue(PacketEventsHook.protocolorItemComponents(components))

        val name = components.get(ComponentTypes.CUSTOM_NAME)!!
        assertEquals("Flame Blade", PLAIN.serialize(name))
        assertTrue(name.flatten().any { it.color() == NamedTextColor.RED })

        val lore = components.get(ComponentTypes.LORE)!!.lines
        assertEquals(["Tier 1", "Plain line"], lore.map(PLAIN::serialize))
        assertTrue(lore[0].flatten().any { it.color() == NamedTextColor.GRAY })

        // Second pass on already-colored item reports no change.
        assertFalse(PacketEventsHook.protocolorItemComponents(components))
    }

    @Test
    fun packetEventsEntityMetadataColorizesComponentEntriesAndIgnoresOtherTypes() {
        ensurePacketEventsApi()
        val advEntry = EntityData(23, EntityDataTypes.ADV_COMPONENT, Component.text("&aDisplay"))
        val optAdvEntry = EntityData(2, EntityDataTypes.OPTIONAL_ADV_COMPONENT, Optional.of(Component.text("&eBoss")))
        val jsonEntry = EntityData(3, EntityDataTypes.COMPONENT, GCOMP.serialize(Component.text("&bLegacy")))
        val optJsonEntry = EntityData(4, EntityDataTypes.OPTIONAL_COMPONENT, Optional.of(GCOMP.serialize(Component.text("&dOpt"))))
        val intEntry = EntityData(0, EntityDataTypes.INT, 42)
        val strEntry = EntityData(5, EntityDataTypes.STRING, "&cuntouched")

        val list: List<EntityData<*>> = [advEntry, optAdvEntry, jsonEntry, optJsonEntry, intEntry, strEntry]
        assertTrue(PacketEventsHook.protocolorEntityData(list))

        assertEquals("Display", PLAIN.serialize(advEntry.value))
        assertTrue(advEntry.value.flatten().any { it.color() == NamedTextColor.GREEN })

        val optAdv = optAdvEntry.value.orElseThrow()
        assertEquals("Boss", PLAIN.serialize(optAdv))
        assertTrue(optAdv.flatten().any { it.color() == NamedTextColor.YELLOW })

        val parsedJson = GCOMP.deserialize(jsonEntry.value)
        assertEquals("Legacy", PLAIN.serialize(parsedJson))
        assertTrue(parsedJson.flatten().any { it.color() == NamedTextColor.AQUA })

        val parsedOptJson = GCOMP.deserialize(optJsonEntry.value.orElseThrow())
        assertEquals("Opt", PLAIN.serialize(parsedOptJson))
        assertTrue(parsedOptJson.flatten().any { it.color() == NamedTextColor.LIGHT_PURPLE })

        assertEquals(42, intEntry.value)
        assertEquals("&cuntouched", strEntry.value)

        // Second pass reports no further changes.
        assertFalse(PacketEventsHook.protocolorEntityData(list))
    }

    private fun ensurePacketEventsApi() {
        if (PacketEvents.getAPI() != null) return
        val servers = ServerManager { ServerVersion.V_26_1 }
        val netty = NettyManagerImpl()
        PacketEvents.setAPI(object : PacketEventsAPI<Unit>() {
            override fun load() {}
            override fun isLoaded(): Boolean = true
            override fun init() {}
            override fun isInitialized(): Boolean = true
            override fun terminate() {}
            override fun isTerminated(): Boolean = false
            override fun getPlugin(): Unit = Unit
            override fun getServerManager(): ServerManager = servers
            override fun getProtocolManager(): ProtocolManager = throw UnsupportedOperationException()
            override fun getPlayerManager(): PlayerManager = throw UnsupportedOperationException()
            override fun getNettyManager(): NettyManager = netty
            override fun getInjector(): ChannelInjector = throw UnsupportedOperationException()
        })
    }
}
