package mc.xalitoria.chat.paper.data.constants

import com.xalitoria.util.message.escapeUnclosedTags
import com.xalitoria.util.message.verbatim
import com.xalitoria.util.color.*
import com.xalitoria.util.bukkit.hasAnyPermission
import com.xalitoria.util.bukkit.hasPermission
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.text.minimessage.MiniMessage
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver
import net.kyori.adventure.text.minimessage.tag.standard.StandardTags
import org.bukkit.permissions.Permissible

object Permissions {

    const val IGNORE = "xalichat.ignore"

    const val FORMAT_GLOBAL = "xalichat.format.global"
    const val FORMAT_NICKNAME = "xalichat.format.nickname"
    const val FORMAT_NICKNAME_OTHERS = "xalichat.format.nickname.others"
    const val FORMAT_SIGN = "xalichat.format.sign"
    const val FORMAT_DISCORD = "xalichat.format.discord"
    const val FORMAT_MESSAGE = "xalichat.format.message"
    const val FORMAT_BROADCAST = "xalichat.format.broadcast"

    const val NICKNAME = "xalichat.command.nickname"
    const val NICKNAME_OTHERS = "xalichat.command.nickname.others"

    const val MESSAGE = "xalichat.message"
    const val SPAM = "xalichat.spam"
    const val RELOAD = "xalichat.reload"

    const val SET_MUTE = "xalichat.setting.mute"
    const val SET_MUTE_PLAYERS = "xalichat.setting.mute.players"
    const val SET_MUTE_BROADCASTS = "xalichat.setting.mute.broadcasts"
    const val SET_MUTE_MESSAGES = "xalichat.setting.mute.messages"

    const val BYP_MSG_IGNORE = "xalichat.bypass.message.ignore"
    const val BYP_MUTE_PLAYERS = "xalichat.bypass.mute.players"
    const val BYP_MUTE_BROADCASTS = "xalichat.bypass.mute.broadcasts"
    const val BYP_CHARACTERS = "xalichat.bypass.characters"

    const val CMD_ADMIN_SPY_COMMAND = "xalichat.admin.spy.command"
    const val CMD_ADMIN_SPY_SOCIAL = "xalichat.admin.spy.social"

    const val CMD_ADMIN_CHATLOG = "xalichat.admin.chatlog"
    const val CMD_ADMIN_CHATLOG_EXPORT = "xalichat.admin.chatlog.export"
    const val CMD_ADMIN_CHATLOG_IMPORT = "xalichat.admin.chatlog.import"
    const val CMD_ADMIN_BROADCAST = "xalichat.admin.broadcast"
    const val CMD_ADMIN_ALERT_CHARACTERS = "xalichat.admin.alert.characters"
    const val CMD_ADMIN_BROADCAST_GLOBAL = "xalichat.admin.broadcast.global"
    const val CMD_ADMIN_ANNOUNCE = "xalichat.admin.announce"
    const val CMD_ADMIN_ANNOUNCE_GLOBAL = "xalichat.admin.announce.global"

    const val INTERACTIVE_ITEM = "xalichat.interactive.item"
    const val INTERACTIVE_INVENTORY = "xalichat.interactive.inventory"
    const val INTERACTIVE_ENDER = "xalichat.interactive.ender"
    const val INTERACTIVE_PING = "xalichat.interactive.ping"

    val DECOR_OBFUSCATED = [ "obfuscated", "magic", "k" ]
    val DECOR_BOLD = [ "bold", "b", "l" ]
    val DECOR_STRIKETHROUGH = [ "strikethrough", "st", "m" ]
    val DECOR_UNDERLINE = [ "underline", "u", "n" ]
    val DECOR_ITALIC = [ "italic", "i", "em", "o" ]
    val DECOR_RESET = [ "reset", "r" ]

    val TAG_NBT = ["data", "nbt"]
    val TAG_SELECTOR = ["selector", "sel"]
    val TAG_LANG = ["lang", "tr", "translate", "lang_or", "tr_or", "translate_or"]

    /**
     * Every tag that does more than color text, with the `<prefix>.tag.<name>` nodes that allow it (any of them). These are only
     * for players who hold such a node themselves, see [holdsExactly] and [deniedTags].
     */
    private val RISKY_TAGS: List<Pair<List<String>, List<TagResolver>>> = listOf(
        listOf("click") to listOf(StandardTags.clickEvent()),
        listOf("hover") to listOf(StandardTags.hoverEvent()),
        listOf("insert") to listOf(StandardTags.insertion()),
        listOf("key") to listOf(StandardTags.keybind()),
        listOf("score") to listOf(StandardTags.score()),
        TAG_NBT to listOf(StandardTags.nbt()),
        TAG_SELECTOR to listOf(StandardTags.selector()),
        listOf("head") to listOf(StandardTags.sequentialHead()),
        listOf("sprite") to listOf(StandardTags.sprite()),
        listOf("font") to listOf(StandardTags.font()),
        listOf("newline") to listOf(StandardTags.newline()),
        TAG_LANG to listOf(StandardTags.translatable(), StandardTags.translatableFallback()),
    )

    /**
     * Whether [this] holds one of [nodes] by itself: set to true for them on its own (a group's or a player's own entry), or
     * they are an operator who has not been denied them. A wildcard never counts: `*`, `xalichat.*`, `<prefix>.tag.*` and
     * whatever a permissions plugin expands them to are not the node, so granting everything does not grant this.
     */
    fun Permissible.holdsExactly(vararg nodes: String): Boolean =
        holdsExactly(effectiveMap(this), isOp, *nodes)

    private fun effectiveMap(target: Permissible): Map<String, Boolean> {
        val perms = target.effectivePermissions ?: return emptyMap()
        val map = HashMap<String, Boolean>(perms.size * 2)
        for (info in perms) map[info.permission.lowercase()] = info.value
        return map
    }

    private fun holdsExactly(effective: Map<String, Boolean>, isOp: Boolean, vararg nodes: String): Boolean {
        var foundAny = false
        for (node in nodes) {
            val value = effective[node.lowercase()] ?: continue
            foundAny = true
            if (value) return true
        }
        return isOp && !foundAny
    }

    /**
     * The tags [target] may not use under [permissionPrefix], for a resolver that strips them. Colors and decorations follow their own
     * nodes (`.color`, `.decor.<name>`...); rainbow, transition and pride follow `<prefix>.gradient`; every tag of [RISKY_TAGS] is
     * denied unless [target] holds its exact `<prefix>.tag.<name>` node ([holdsExactly]): `<prefix>.tag.*` and any other wildcard
     * are ignored, for every prefix.
     */
    fun deniedTags(target: Permissible, permissionPrefix: String): List<TagResolver> =
        deniedTags(target, permissionPrefix, target.hasPermission(permissionPrefix, "gradient"))

    private fun deniedTags(target: Permissible, permissionPrefix: String, allowGradient: Boolean): List<TagResolver> {
        val denied = ArrayList<TagResolver>()
        if (!allowGradient) denied.addAll(listOf(StandardTags.rainbow(), StandardTags.transition(), StandardTags.pride()))
        val effective = effectiveMap(target)
        val op = target.isOp
        for (risky in RISKY_TAGS) {
            val nodes = Array(risky.first.size) { "$permissionPrefix.tag.${risky.first[it]}" }
            if (!holdsExactly(effective, op, *nodes)) denied.addAll(risky.second)
        }
        return denied
    }

    /**
     * Whether web addresses typed by [this] under [permissionPrefix] become clickable links (`<prefix>.link`). A separate node
     * from `<prefix>.tag.click`, which allows typing the tag itself.
     */
    fun Permissible.mayLink(permissionPrefix: String = FORMAT_GLOBAL): Boolean = hasPermission(permissionPrefix, "link")

    private val GRADIENT_STRIPPER: MiniMessage = MiniMessage.builder().tags(StandardTags.gradient()).build()

    /**
     * [this] with the formatting [target] may not use under [permissionPrefix] removed: colors, gradients, decorations and, for
     * the tags that do more than color text, only what [deniedTags] leaves (an exact node or an operator, never a wildcard).
     */
    fun String.stripColors(
        target: Permissible,
        permissionPrefix: String = FORMAT_GLOBAL,
    ): String {
        if ('&' !in this && '{' !in this && '<' !in this && '\u00a7' !in this) return this
        val allowGradient = target.hasPermission(permissionPrefix, "gradient")
        val stripper = buildStripper(target, permissionPrefix, allowGradient)
        // What is taken out can leave its two sides forming a tag or a code (`<cl<red>ick:...>`), so what is left is checked again until
        // nothing changes. Text that is still changing after many passes was made to do that, and is shown as typed, with no formatting.
        var text = this
        repeat(STRIP_PASSES) {
            val stripped = text.stripOnce(allowGradient, stripper)
            // A tag left open could be finished by what follows the text in a message.
            if (stripped == text) return text.escapeUnclosedTags()
            text = stripped
        }
        return verbatim()
    }

    private const val STRIP_PASSES = 32

    private fun buildStripper(target: Permissible, permissionPrefix: String, allowGradient: Boolean): MiniMessage? {
        val tagsToStrip = mutableSetOf<TagResolver>()
        if (!target.hasPermission(permissionPrefix, "color"))
            tagsToStrip += StandardTags.color()
        if (!target.hasPermission(permissionPrefix, "shadow"))
            tagsToStrip += StandardTags.shadowColor()

        val decorPermission = "$permissionPrefix.decor"
        if (!target.hasPermission(decorPermission, "*")) {
            if (!target.hasAnyPermission(decorPermission, DECOR_OBFUSCATED))
                tagsToStrip += StandardTags.decorations(TextDecoration.OBFUSCATED)
            if (!target.hasAnyPermission(decorPermission, DECOR_BOLD))
                tagsToStrip += StandardTags.decorations(TextDecoration.BOLD)
            if (!target.hasAnyPermission(decorPermission, DECOR_STRIKETHROUGH))
                tagsToStrip += StandardTags.decorations(TextDecoration.STRIKETHROUGH)
            if (!target.hasAnyPermission(decorPermission, DECOR_UNDERLINE))
                tagsToStrip += StandardTags.decorations(TextDecoration.UNDERLINED)
            if (!target.hasAnyPermission(decorPermission, DECOR_ITALIC))
                tagsToStrip += StandardTags.decorations(TextDecoration.ITALIC)
            if (!target.hasAnyPermission(decorPermission, DECOR_RESET))
                tagsToStrip += StandardTags.reset()
        }

        tagsToStrip.addAll(deniedTags(target, permissionPrefix, allowGradient))
        if (tagsToStrip.isEmpty()) return null
        return MiniMessage.builder().tags(TagResolver.resolver(tagsToStrip)).build()
    }

    private fun String.stripOnce(allowGradient: Boolean, stripper: MiniMessage?): String {
        // '<' catches raw MiniMessage tags (e.g. a typed <click:...>), which use neither '&' nor '{'.
        if ('&' !in this && '{' !in this && '<' !in this && '\u00a7' !in this) return this
        val message = (if (allowGradient) applyColors() else GRADIENT_STRIPPER.stripTags(stripCmiGradients())).componentColors()
        return stripper?.stripTags(message) ?: message
    }
}
