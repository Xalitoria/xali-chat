package mc.xalitoria.chat.paper.external

import com.nexomc.nexo.NexoPlugin
import com.nexomc.nexo.api.NexoItems
import com.nexomc.nexo.api.events.NexoItemsLoadedEvent
import com.nexomc.nexo.api.events.resourcepack.NexoPackFinishedEvent
import com.nexomc.nexo.glyphs.GlyphTag
import com.nexomc.nexo.glyphs.ShiftTag
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.text.TextReplacementConfig
import net.kyori.adventure.text.format.Style
import net.kyori.adventure.text.minimessage.MiniMessage
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.inventory.ItemStack
import team.unnamed.creative.base.Writable
import team.unnamed.creative.serialize.minecraft.MinecraftResourcePackWriter
import team.unnamed.creative.serialize.minecraft.fs.FileTreeWriter
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.regex.Pattern

/**
 * Optional Nexo bridge: expands `<glyph:...>` / `<shift:...>` MiniMessage tags in admin templates and tooltips,
 * snapshots Nexo's live in-memory `ResourcePack` (bypassing on-disk `PackObfuscator` ZIP corruption), reloads assets
 * on `NexoPackFinishedEvent` / `NexoItemsLoadedEvent`, and strips private-use glyph/shift characters from plain-text
 * Discord fields while keeping them intact in PNG renders.
 *
 * Every Nexo / Creative class reference is isolated inside [Bridge] and [PackListener] so this object is safe to call
 * when Nexo is not installed.
 */
object NexoHook {
    private val TAG = Regex("<(?:shift|s|glyph|g):[^>]+>")
    private val SHIFT_TAG = Regex("^<(?:shift|s):([^>]+)>$", RegexOption.IGNORE_CASE)
    private val TAG_PATTERN: Pattern = TAG.toPattern()
    private val DEFAULT_FONT_KEY = Key.key("minecraft", "default")
    private val MULTI_SPACE = Regex(" {2,}")
    internal const val MAX_SHIFT_PIXELS = 256

    /** Returns false for oversized/malformed `<shift:N>` tags so untrusted item names cannot trigger huge tooltip allocations. */
    internal fun isSafeTag(tag: String): Boolean {
        val shift = SHIFT_TAG.matchEntire(tag) ?: return true
        val pixels = shift.groupValues[1].trim().toIntOrNull() ?: return false
        return pixels in -MAX_SHIFT_PIXELS..MAX_SHIFT_PIXELS
    }

    @Volatile
    var enabled: Boolean = false
        private set

    /** Hooks Nexo if enabled and registers a pack-reload listener. Safe when Nexo is absent. */
    fun hook(plugin: XaliChat, onPackReload: () -> Unit): Boolean {
        if (enabled) return true
        if (!plugin.server.pluginManager.isPluginEnabled("Nexo")) return false
        return try {
            plugin.server.pluginManager.registerEvents(PackListener(onPackReload), plugin)
            enabled = true
            debug("Hooked Nexo for glyphs, live resource pack assets, and reload sync")
            true
        } catch (e: LinkageError) {
            debug("Nexo API is not compatible: {0}", e)
            false
        }
    }

    /** Resets hook state on plugin disable. */
    fun clear() {
        enabled = false
    }

    /** True when Nexo is enabled and [text] contains a `<glyph:...>` / `<g:...>` / `<shift:...>` / `<s:...>` tag. */
    fun hasTags(text: String): Boolean = enabled && '<' in text && TAG.containsMatchIn(text)

    /** Expands Nexo `<glyph:...>` and `<shift:...>` tags in admin-authored MiniMessage strings; unresolved tags stay as written. */
    fun expandTags(text: String): String {
        if (!hasTags(text)) return text
        return try {
            Bridge.expandTags(text)
        } catch (_: LinkageError) {
            text
        } catch (_: RuntimeException) {
            text
        }
    }

    /** Expands literal `<glyph:...>` / `<shift:...>` tags inside an Adventure [Component] (e.g. item tooltips or titles). */
    fun expandComponent(component: Component): Component {
        if (!enabled) return component
        return try {
            Bridge.expandComponent(component)
        } catch (_: LinkageError) {
            component
        } catch (_: RuntimeException) {
            component
        }
    }

    /**
     * Captures Nexo's live in-memory `ResourcePack` into an archive path -> bytes map (excluding `.ogg` audio files).
     * Returns null when Nexo is absent or has not built its pack yet.
     */
    fun captureResourcePack(): Map<String, ByteArray>? {
        if (!enabled) return null
        return try {
            Bridge.captureResourcePack()
        } catch (_: LinkageError) {
            null
        } catch (e: Exception) {
            debug("Could not snapshot live Nexo resource pack: {0}", e)
            null
        }
    }

    /** Returns Nexo's custom item id for [stack], or null if not a Nexo item or Nexo is absent. */
    fun itemId(stack: ItemStack): String? {
        if (!enabled) return null
        return try {
            Bridge.itemId(stack)
        } catch (_: LinkageError) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    /**
     * Removes Nexo shift characters and private-use glyph code points from plain-text Discord labels (embed titles,
     * select menu options, chat stand-ins) so Discord never shows broken tofu boxes. PNG renders keep all glyphs intact.
     */
    fun sanitizeDiscordText(text: String): String {
        if (text.isEmpty()) return text
        val nexoChars = if (enabled) {
            try {
                Bridge.knownGlyphChars()
            } catch (_: LinkageError) {
                emptySet()
            } catch (_: RuntimeException) {
                emptySet()
            }
        } else emptySet()

        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (cp == '\u00A7'.code) {
                if (i + 1 >= text.length) break
                i += 1 + Character.charCount(text.codePointAt(i + 1))
                continue
            }
            val count = Character.charCount(cp)
            val isPrivateUse = cp in 0xE000..0xF8FF || cp in 0xF0000..0xFFFFD || cp in 0x100000..0x10FFFD
            val isKnownNexo = count == 1 && text[i] in nexoChars
            if (!isPrivateUse && !isKnownNexo) sb.appendCodePoint(cp)
            i += count
        }
        return MULTI_SPACE.replace(sb.toString(), " ").trim()
    }

    /**
     * Collects glyph components that Nexo's `AsyncChatDecorateEvent` already resolved and permission-checked on an
     * incoming chat component (nodes carrying an explicit non-default font, or an explicit font on PUA characters),
     * so XaliChat's chat-format pass preserves their font, color, and shadow styling.
     */
    fun collectDecoratedGlyphs(component: Component): Map<String, Component> {
        val out = LinkedHashMap<String, Component>()
        collectStyledFonts(component, Style.empty(), out)
        return out
    }

    /** Restores decorated glyph components collected by [collectDecoratedGlyphs] onto unstyled matching runs. */
    fun restoreDecoratedGlyphs(component: Component, glyphs: Map<String, Component>): Component {
        if (glyphs.isEmpty()) return component
        val pattern = Pattern.compile(glyphs.keys.sortedByDescending { it.length }.joinToString("|") { Pattern.quote(it) })
        return restoreOnUnstyled(component, pattern, glyphs)
    }

    private fun collectStyledFonts(component: Component, inherited: Style, out: MutableMap<String, Component>) {
        val style = component.style().merge(inherited, Style.Merge.Strategy.IF_ABSENT_ON_TARGET)
        if (component is TextComponent) {
            val content = component.content()
            val font = style.font()
            if (content.isNotEmpty() && font != null && (font != DEFAULT_FONT_KEY || content.any { it.code in 0xE000..0xF8FF })) {
                out.putIfAbsent(content, Component.text(content, style))
            }
        }
        for (child in component.children()) collectStyledFonts(child, style, out)
    }

    private fun restoreOnUnstyled(component: Component, pattern: Pattern, glyphs: Map<String, Component>): Component {
        if (component.style().font() != null) return component
        val updatedChildren = component.children().map { restoreOnUnstyled(it, pattern, glyphs) }
        val base = if (updatedChildren == component.children()) component else component.children(updatedChildren)
        if (base !is TextComponent || base.content().isEmpty() || !pattern.matcher(base.content()).find()) return base
        return base.children(emptyList()).replaceText(
            TextReplacementConfig.builder()
                .match(pattern)
                .replacement { match, _ -> glyphs[match.group()] ?: Component.text(match.group()) }
                .build()
        ).let { replaced ->
            if (updatedChildren.isEmpty()) replaced else replaced.children(replaced.children() + updatedChildren)
        }
    }

    private class PackListener(private val onPackReload: () -> Unit) : Listener {
        @EventHandler
        fun onPackFinished(event: NexoPackFinishedEvent) {
            onPackReload()
        }

        @EventHandler
        fun onItemsLoaded(event: NexoItemsLoadedEvent) {
            onPackReload()
        }
    }

    private object Bridge {
        private val MINI = MiniMessage.miniMessage()

        fun expandTags(text: String): String = TAG.replace(text) { match ->
            val tag = match.value
            if (!isSafeTag(tag)) return@replace tag
            try {
                MINI.serialize(MINI.deserialize(tag, resolverFor(tag)))
            } catch (_: RuntimeException) {
                tag
            }
        }

        fun expandComponent(component: Component): Component = component.replaceText(
            TextReplacementConfig.builder()
                .match(TAG_PATTERN)
                .replacement { match, _ ->
                    val tag = match.group()
                    if (!isSafeTag(tag)) return@replacement Component.text(tag)
                    try {
                        MINI.deserialize(tag, resolverFor(tag))
                    } catch (_: RuntimeException) {
                        Component.text(tag)
                    }
                }
                .build()
        )

        fun captureResourcePack(): Map<String, ByteArray>? {
            val pack = NexoPlugin.instance().packGeneratorOrNull()?.resourcePack() ?: return null
            val entries = LinkedHashMap<String, ByteArray>(256)
            MinecraftResourcePackWriter.minecraft().write(MemoryFileTreeWriter(entries), pack)
            return entries.takeIf { it.isNotEmpty() }
        }

        fun itemId(stack: ItemStack): String? = NexoItems.idFromItem(stack)

        fun knownGlyphChars(): Set<Char> = NexoPlugin.instance().fontManager().unicodeGlyphMap.keys

        private fun resolverFor(tag: String) =
            if (tag.startsWith("<shift:") || tag.startsWith("<s:")) ShiftTag.RESOLVER else GlyphTag.RESOLVER
    }

    private class MemoryFileTreeWriter(private val entries: MutableMap<String, ByteArray>) : FileTreeWriter {
        override fun exists(path: String): Boolean = normalize(path) in entries

        override fun openStream(path: String): OutputStream {
            val key = normalize(path)
            if (shouldSkip(key)) return OutputStream.nullOutputStream()
            return object : ByteArrayOutputStream() {
                override fun close() {
                    super.close()
                    entries[key] = toByteArray()
                }
            }
        }

        override fun write(path: String, data: Writable) {
            val key = normalize(path)
            if (shouldSkip(key)) return
            entries[key] = data.toByteArray()
        }

        override fun close() {}

        private fun normalize(path: String): String = path.removePrefix("/")

        private fun shouldSkip(path: String): Boolean =
            path.endsWith(".ogg", ignoreCase = true) ||
                path.endsWith(".wav", ignoreCase = true) ||
                path.endsWith(".mp3", ignoreCase = true)
    }
}
