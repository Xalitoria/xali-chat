import com.xalitoria.util.message.PLAIN
import com.xalitoria.util.message.toComponent
import mc.xalitoria.chat.paper.util.ChatFormat
import mc.xalitoria.chat.paper.util.Colorizer
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.event.HoverEvent
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.Style
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.permissions.Permissible
import org.bukkit.permissions.PermissionAttachmentInfo
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Colorizer {
    /** A player who is not an operator, with [nodes] set on them (which `hasPermission` and the effective permissions both say). */
    private fun holding(vararg nodes: String): Permissible {
        lateinit var self: Permissible
        self = Proxy.newProxyInstance(Permissible::class.java.classLoader, arrayOf(Permissible::class.java)) { _, method, args ->
            when (method.name) {
                "hasPermission" -> args[0] in nodes || nodes.any { it.endsWith(".*") && (args[0] as String).startsWith(it.removeSuffix("*")) }
                "isOp" -> false
                "getEffectivePermissions" -> nodes.map { PermissionAttachmentInfo(self, it, null, true) }.toSet()
                else -> error("unexpected ${method.name}")
            }
        } as Permissible
        return self
    }

    /** Every component in the tree, the root first. */
    private fun Component.flatten(): List<Component> = listOf(this) + children().flatMap { it.flatten() }

    /** Every component with the style it ends up with, a child taking its parent's where it sets nothing itself. */
    private fun Component.styled(inherited: Style = Style.empty()): List<Pair<Component, Style>> {
        val style = style().merge(inherited, Style.Merge.Strategy.IF_ABSENT_ON_TARGET)
        return listOf(this to style) + children().flatMap { it.styled(style) }
    }

    @Test
    fun `trusted text keeps all formatting`() {
        val component = Colorizer.parse("&cRed &lbold &#00ff00green <gradient:red:blue>fade</gradient>")
        assertEquals("Red bold green fade", PLAIN.serialize(component))
        val red = component.flatten().first { (it as? TextComponent)?.content() == "Red " }
        assertEquals(NamedTextColor.RED, red.color())
        val bold = component.flatten().first { (it as? TextComponent)?.content() == "bold " }
        assertEquals(TextDecoration.State.TRUE, bold.decoration(TextDecoration.BOLD))
        assertTrue(component.flatten().any { it.color()?.asHexString().equals("#00ff00", ignoreCase = true) })
    }

    @Test
    fun `template fills placeholder with color`() {
        val component = Colorizer.parse("&8[&6Broadcast&8] &f{0}", "&aHello")
        assertEquals("[Broadcast] Hello", PLAIN.serialize(component))
        assertTrue(component.flatten().any { (it as? TextComponent)?.content() == "Hello" && it.color() == NamedTextColor.GREEN })
    }

    @Test
    fun `denied formatting is stripped`() {
        val sender = holding("xalichat.format.broadcast.color")
        val component = Colorizer.parse("{0}", "&cred &lbold <click:run_command:/op me>click</click> <hover:show_text:hi>hover</hover>", sender)
        assertEquals("red bold click hover", PLAIN.serialize(component))
        val parts = component.flatten()
        assertTrue(parts.any { it.color() == NamedTextColor.RED })
        assertTrue(parts.none { it.decoration(TextDecoration.BOLD) == TextDecoration.State.TRUE })
        assertTrue(parts.none { it.clickEvent() != null || it.hoverEvent() != null })
    }

    @Test
    fun `allowed formatting stays`() {
        val sender = holding("xalichat.format.broadcast.decor.bold", "xalichat.format.broadcast.tag.click")
        val component = Colorizer.parse("{0}", "&lbold <click:open_url:https://example.com>link</click> &cnot red", sender)
        val parts = component.flatten()
        assertTrue(parts.any { it.decoration(TextDecoration.BOLD) == TextDecoration.State.TRUE })
        assertTrue(parts.any { it.clickEvent()?.action() == ClickEvent.Action.OPEN_URL })
        assertTrue(parts.none { it.color() == NamedTextColor.RED })
    }

    @Test
    fun `stripped tag cannot build a code`() {
        // "&<b>c" loses the tag and must stay the literal text "&c", not turn into a red color code afterwards.
        val component = Colorizer.parse("{0}", "&<b>c", holding())
        assertEquals("&c", PLAIN.serialize(component))
        assertNull(component.flatten().firstNotNullOfOrNull { it.color() })
        assertNotNull(component)
    }

    @Test
    fun `a wildcard allows no risky tag`() {
        for (node in listOf("xalichat.format.broadcast.tag.*", "xalichat.format.broadcast.*", "xalichat.*", "*")) {
            val component = Colorizer.parse("{0}", "<click:run_command:/say hi>x</click><font:uniform>y</font>", holding(node))
            assertEquals("xy", PLAIN.serialize(component), node)
            assertTrue(component.flatten().none { it.clickEvent() != null || it.style().font() != null }, node)
        }
    }

    @Test
    fun `color codes keep an open click event`() {
        val component = Colorizer.parse("<click:open_url:'https://discord.gg/myserver'>&b&lClick Here to Join the &9&lDiscord</click>")
        assertEquals("Click Here to Join the Discord", PLAIN.serialize(component))
        val parts = component.styled().filter { (it.first as? TextComponent)?.content()?.isNotEmpty() == true }
        assertEquals(2, parts.size)
        assertTrue(parts.all { it.second.clickEvent()?.action() == ClickEvent.Action.OPEN_URL })
        assertEquals(NamedTextColor.AQUA, parts[0].second.color())
        assertEquals(NamedTextColor.BLUE, parts[1].second.color())
        assertTrue(parts.all { it.second.decoration(TextDecoration.BOLD) == TextDecoration.State.TRUE })
    }

    @Test
    fun `hex and named colors keep an open click event`() {
        for (colors in listOf("&#ff0000A &#0000ffB", "{#red}A {#blue}B", "&x&f&f&0&0&0&0A &x&0&0&f&f&0&0B")) {
            val component = Colorizer.parse("<click:open_url:'https://example.com'>$colors</click>")
            assertEquals("A B", PLAIN.serialize(component), colors)
            val parts = component.styled().filter { (it.first as? TextComponent)?.content()?.isNotEmpty() == true }
            assertTrue(parts.all { it.second.clickEvent()?.action() == ClickEvent.Action.OPEN_URL }, colors)
        }
    }

    @Test
    fun `a color code ends earlier decorations`() {
        for (code in listOf("&c", "&#ff0000", "{#red}")) {
            val component = Colorizer.parse("&lbold ${code}plain")
            val plain = component.styled().first { (it.first as? TextComponent)?.content() == "plain" }
            assertTrue(plain.second.decoration(TextDecoration.BOLD) != TextDecoration.State.TRUE, code)
        }
    }

    @Test
    fun `legacy reset inside hover and click keeps tags open`() {
        val nick = "\u00a7atest\u00a7r"
        val format = "&#FFB58Bᴀᴅᴍɪɴ &r<click:suggest_command:'/msg {0} '><hover:show_text:\"ᴀᴅᴍɪɴ $nick<newline>&8&m   &r<newline>&7click\">$nick</hover></click>&7: &r{1}"
        val component = ChatFormat.fill(format, "audizian", "a").toComponent()
        assertEquals("ᴀᴅᴍɪɴ test: a", PLAIN.serialize(component))
        val namePart = component.styled().first { (it.first as? TextComponent)?.content() == "test" }
        assertEquals(NamedTextColor.GREEN, namePart.second.color())
        assertEquals(ClickEvent.Action.SUGGEST_COMMAND, namePart.second.clickEvent()?.action())
        assertEquals(HoverEvent.Action.SHOW_TEXT, namePart.second.hoverEvent()?.action())
    }
}
