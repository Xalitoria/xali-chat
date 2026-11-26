import com.xalitoria.util.message.MINI
import mc.xalitoria.chat.paper.data.constants.Permissions
import mc.xalitoria.chat.paper.data.constants.Permissions.holdsExactly
import mc.xalitoria.chat.paper.data.constants.Permissions.stripColors
import net.kyori.adventure.text.Component
import org.bukkit.permissions.Permissible
import org.bukkit.permissions.PermissionAttachmentInfo
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What is kept of the formatting a sender typed: private messages ([Permissions.FORMAT_MESSAGE]), and every other prefix by the same rule. */
class PrivateFormat {
    /**
     * A player as a permissions plugin shows them: [granted] are the nodes set on them (listed as effective permissions),
     * and `hasPermission` also says yes to anything a wildcard in [granted] covers, as LuckPerms does. [denied] are nodes set to false.
     */
    private fun player(granted: List<String> = listOf(), denied: List<String> = listOf(), op: Boolean = false): Permissible {
        lateinit var self: Permissible
        self = Proxy.newProxyInstance(Permissible::class.java.classLoader, arrayOf(Permissible::class.java)) { _, method, args ->
            when (method.name) {
                "isOp" -> op
                "hasPermission" -> {
                    val node = args[0] as String
                    node !in denied && (op || granted.any { it == node || (it.endsWith(".*") && node.startsWith(it.removeSuffix("*"))) || it == "*" })
                }
                "getEffectivePermissions" -> (granted.map { PermissionAttachmentInfo(self, it, null, true) } +
                    denied.map { PermissionAttachmentInfo(self, it, null, false) }).toSet()
                else -> error("unexpected ${method.name}")
            }
        } as Permissible
        return self
    }

    private fun strip(sender: Permissible, text: String): String = text.stripColors(sender, Permissions.FORMAT_MESSAGE)

    private fun plain(text: String): String = Component.empty().append(MINI.deserialize(text)).let(com.xalitoria.util.message.PLAIN::serialize)

    private val risky = listOf(
        "<click:run_command:/op me>x</click>", "<hover:show_text:'y'>x</hover>", "<insert:/op me>x</insert>", "<key:key.jump>",
        "<score:a:b>", "<nbt:block:0 0 0:Items>", "<data:block:0 0 0:Items>", "<sel:@a>", "<selector:@a>", "<head:Notch>", "<sprite:x>", "<font:uniform>x</font>",
        "<newline>", "<lang:chat.type.text>", "<tr:chat.type.text>", "<translate:chat.type.text>", "<transition:red:blue:0.5>x", "<pride>x", "<rainbow>x",
    )

    @Test
    fun aPlayerWithNothingKeepsOnlyText() {
        // Not a tag of them is left in the text for the later pass that renders the line.
        for (tag in risky) assertFalse("<" in strip(player(), "hi $tag there"), tag)
        assertEquals("hi x", plain(strip(player(), "hi <click:run_command:/op me>x</click>")))
    }

    @Test
    fun aWildcardIsNotTheNode() {
        for (granted in listOf("*", "xalichat.*", "xalichat.format.*", "xalichat.format.message.*", "xalichat.format.message.tag.*")) {
            val sender = player(listOf(granted))
            assertFalse(sender.holdsExactly("xalichat.format.message.tag.click"), granted)
            assertEquals("x", plain(strip(sender, "<click:run_command:/op me>x</click>")), granted)
        }
    }

    @Test
    fun theExactNodeOrAnOperatorKeepsTheTag() {
        val allowed = player(listOf("xalichat.format.message.tag.click"))
        assertTrue(allowed.holdsExactly("xalichat.format.message.tag.click"))
        assertTrue(strip(allowed, "<click:run_command:/op me>x</click>").contains("<click"))
        // Only that tag: the others the player was not given are still removed.
        assertFalse(strip(allowed, "<hover:show_text:'y'>x</hover>").contains("<hover"))

        val op = player(op = true)
        assertTrue(strip(op, "<click:run_command:/say hi>x</click> <font:uniform>y</font>").let { it.contains("<click") && it.contains("<font") })
    }

    @Test
    fun anOperatorWhoWasDeniedTheNodeDoesNotKeepIt() {
        val op = player(denied = listOf("xalichat.format.message.tag.click"), op = true)
        assertFalse(op.holdsExactly("xalichat.format.message.tag.click"))
        assertEquals("x", plain(strip(op, "<click:run_command:/say hi>x</click>")))
    }

    @Test
    fun aliasesOfOneTagAreEachTheNode() {
        assertTrue(strip(player(listOf("xalichat.format.message.tag.nbt")), "<nbt:block:0 0 0:Items>").contains("<nbt"))
        assertTrue(strip(player(listOf("xalichat.format.message.tag.sel")), "<selector:@a>").contains("<selector"))
        assertFalse(strip(player(listOf("xalichat.format.message.tag.nbt")), "<selector:@a>").contains("<selector"))
    }

    @Test
    fun colorsStillFollowTheirOwnNodes() {
        val colors = player(listOf("xalichat.format.message.color", "xalichat.format.message.decor.bold"))
        val out = strip(colors, "&cred &lbold &oitalic")
        assertTrue("<red>" in out || "red" in out)
        assertEquals("red bold italic", plain(out))
        assertFalse("<italic" in out)
        assertEquals("hi", plain(strip(player(), "&chi")))
    }

    @Test
    fun everyPrefixHasTheSameRule() {
        for (prefix in listOf(Permissions.FORMAT_GLOBAL, Permissions.FORMAT_DISCORD, Permissions.FORMAT_SIGN, Permissions.FORMAT_NICKNAME, Permissions.FORMAT_BROADCAST)) {
            val wild = player(listOf("$prefix.tag.*", "$prefix.*"))
            assertFalse("<" in "hi <click:run_command:/say hi>x</click> <newline><font:uniform>y</font>".stripColors(wild, prefix), prefix)
            val exact = player(listOf("$prefix.tag.click"))
            assertTrue("<click" in "<click:run_command:/say hi>x</click>".stripColors(exact, prefix), prefix)
        }
    }
}
