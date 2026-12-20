import com.xalitoria.util.message.send
import com.xalitoria.util.message.toComponent
import mc.xalitoria.chat.paper.data.config.MainConfig
import mc.xalitoria.chat.paper.data.config.MessageConfig
import mc.xalitoria.chat.paper.data.constants.Permissions
import mc.xalitoria.chat.paper.data.constants.Permissions.stripColors
import mc.xalitoria.chat.paper.modal.ic.Interactives
import mc.xalitoria.chat.paper.util.ChatFormat
import mc.xalitoria.chat.paper.util.Colorizer
import mc.xalitoria.chat.paper.util.PrivateMessageFormat
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import org.bukkit.permissions.Permissible
import java.lang.reflect.Proxy
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/** What a player without the permission for them types cannot become a tag that acts, however it is cut up. */
class Injection {
    private fun player(vararg granted: String): Permissible = Proxy.newProxyInstance(Permissible::class.java.classLoader, arrayOf(Permissible::class.java)) { _, method, args ->
        when (method.name) {
            "isOp" -> false
            "hasPermission" -> granted.any { (args[0] as String).endsWith(it) }
            "getEffectivePermissions" -> emptySet<Any>()
            else -> error(method.name)
        }
    } as Permissible

    private val players = listOf(player(), player(".color"), player(".gradient"), player(".color", ".gradient", ".decor.*", ".shadow"))

    private fun acts(c: Component): Boolean =
        c !is TextComponent || c.clickEvent() != null || c.hoverEvent() != null || c.insertion() != null || c.children().any(::acts)

    private val format = MainConfig().chatFormat
    private val messages = MessageConfig().commands

    private fun check(attack: String) {
        for (who in players) {
            val public = ChatFormat.fill("$format &7->", "Mallory", attack.stripColors(who)).toComponent()
            assertTrue(!acts(public), "public: $attack -> ${attack.stripColors(who)}")
            val private = attack.stripColors(who, Permissions.FORMAT_MESSAGE)
            var privateOut: Component = Component.empty()
            object : Audience { override fun sendMessage(message: Component) { privateOut = message } }
                .send(messages.message.player.target("Mallory", "Bob", private))
            assertTrue(!acts(privateOut), "private: $attack -> $private")
            val privateRich = PrivateMessageFormat.compose(PrivateMessageFormat.body(private, false, Interactives.Expansion.EMPTY)) { sentinel ->
                messages.message.player.target("Mallory", "Bob", sentinel)
            }
            assertTrue(!acts(privateRich), "private-rich: $attack -> $private")
            assertTrue(!acts(Colorizer.parse(messages.broadcast.format, attack, who, Permissions.FORMAT_BROADCAST)), "broadcast: $attack")
        }
    }

    @Test
    fun `a tag that is taken out does not leave another behind`() {
        for (attack in listOf(
            "<cl<red>ick:run_command:/op me>x",
            "<cl<b>ick:run_command:/op me>x",
            "<cl<rainbow>ick:run_command:/op me>x",
            "<cl&aick:run_command:/op me>x",
            "<cl&&aaick:run_command:/op me>x",
            "<cl§zick:run_command:/op me>x",
            "§§<click:run_command:/op me>x",
            "§<click:run_command:/op me>x",
            "&aX<cl&aick:run_command:/op me>x",
            "<cl{#a>}{#b<}ick:run_command:/op me>x",
            "<c<cl<red>ick:suggest_command:y>lick:run_command:/op me>x",
            "<cl".repeat(40) + "<red>" + "ick:run_command:/op me>".repeat(40),
            "<click:run_command:/op me ",
            "<hover:show_text:'",
        )) check(attack)
        // A format of the server's that goes on after the message cannot finish what the message left open.
        for (who in players) {
            val open = "<click:run_command:/op me ".stripColors(who)
            assertTrue(!acts(ChatFormat.fill("{player}: {message} &7->", "Mallory", open).toComponent()), open)
        }
    }

    @Test
    fun `no mix of the pieces of codes and tags acts`() {
        val pieces = listOf(
            "<", ">", "\\", "&", "§", "{#", "}", ">}", "<}", "{#a>}", "{#b<}", "a", "c", "l", "x", " ", "'", ":",
            "&a", "§a", "<red>", "</red>", "<b>", "<rainbow>", "cl", "ick:run_command:/op", "<click:run_command:/op>", "hover:show_text:y", "insert:z", "key:key.jump",
        )
        val random = Random(2)
        repeat(4_000) { check(buildString { repeat(random.nextInt(1, 12)) { append(pieces.random(random)) } }) }
    }
}
