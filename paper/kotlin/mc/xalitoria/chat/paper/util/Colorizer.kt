package mc.xalitoria.chat.paper.util

import com.xalitoria.util.message.escapeUnclosedTags
import com.xalitoria.util.color.componentColors
import com.xalitoria.util.message.MINI
import mc.xalitoria.chat.paper.data.constants.Permissions
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.text.minimessage.MiniMessage
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver
import net.kyori.adventure.text.minimessage.tag.standard.StandardTags
import org.bukkit.permissions.Permissible

/**
 * Turns `&` codes, hex codes, CMI gradients and MiniMessage tags into a [Component]; the color module's
 * `componentColors()` turns the codes into tags. Only broadcasts and announcements use it; everything else still goes
 * through the shared color parser, which is being reworked.
 */
object Colorizer {
    /** Each tag with the `<prefix>.` permission suffixes that allow it; holding any one of them is enough. */
    private val gated: List<Pair<List<String>, TagResolver>> = listOf(
        listOf("color") to StandardTags.color(),
        listOf("shadow") to StandardTags.shadowColor(),
        listOf("gradient") to StandardTags.gradient(),
        listOf("gradient") to StandardTags.rainbow(),
        Permissions.DECOR_OBFUSCATED.map { "decor.$it" } + "decor.*" to StandardTags.decorations(TextDecoration.OBFUSCATED),
        Permissions.DECOR_BOLD.map { "decor.$it" } + "decor.*" to StandardTags.decorations(TextDecoration.BOLD),
        Permissions.DECOR_STRIKETHROUGH.map { "decor.$it" } + "decor.*" to StandardTags.decorations(TextDecoration.STRIKETHROUGH),
        Permissions.DECOR_UNDERLINE.map { "decor.$it" } + "decor.*" to StandardTags.decorations(TextDecoration.UNDERLINED),
        Permissions.DECOR_ITALIC.map { "decor.$it" } + "decor.*" to StandardTags.decorations(TextDecoration.ITALIC),
        Permissions.DECOR_RESET.map { "decor.$it" } + "decor.*" to StandardTags.reset(),
    )

    /** [text] without the tags [stripper] knows, stripped again for as long as what a tag stood between forms another. */
    private tailrec fun stripAll(stripper: MiniMessage, text: String): String {
        val stripped = stripper.stripTags(text)
        return if (stripped == text) text else stripAll(stripper, stripped)
    }

    private val NAMED = Regex("""\{(?:message|0)}""")
    private val POSITION = Regex("""\{0}""")

    /**
     * Parses [template], a trusted string, with [text] in place of its `{message}` (or `{0}`, as it was written before). When [sender] is given, [text] keeps only
     * the formatting `<prefix>.*` permissions allow them (e.g. `xalichat.format.broadcast.color`) and the rest is
     * stripped; without one, [text] is as trusted as the template. Codes are converted before the two are joined, so
     * text can't build a code out of the gap a stripped tag leaves.
     */
    fun parse(
        template: String,
        text: String = "",
        sender: Permissible? = null,
        prefix: String = Permissions.FORMAT_BROADCAST,
    ): Component {
        var body = text.componentColors()
        if (sender != null && ('<' in body || '>' in body)) {
            // The tags that do more than color text are the exact node's or an operator's, never a wildcard's (Permissions.deniedTags).
            Permissions.colorizerStripper(sender, prefix)?.let { stripper ->
                if ('<' in body) body = stripAll(stripper, body)
            }
            body = body.escapeUnclosedTags()
        }
        // With no text there is nothing a `{message}` could stand for, and it stays as written (an announcement's line).
        val coloredTemplate = template.componentColors()
        if ('{' !in coloredTemplate) return MINI.deserialize(coloredTemplate)
        val slot = if (text.isEmpty()) POSITION else NAMED
        return MINI.deserialize(slot.replace(coloredTemplate) { body })
    }
}
