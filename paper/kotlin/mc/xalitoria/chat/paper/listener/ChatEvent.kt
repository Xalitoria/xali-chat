package mc.xalitoria.chat.paper.listener

import com.xalitoria.util.message.PLAIN
import com.xalitoria.util.message.fail
import com.xalitoria.util.message.toComponent
import com.xalitoria.util.message.warn
import io.papermc.paper.event.player.AsyncChatEvent
import mc.xalitoria.chat.paper.util.ChatFormat
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug
import mc.xalitoria.chat.paper.data.constants.Permissions
import mc.xalitoria.chat.paper.data.constants.Permissions.mayLink
import mc.xalitoria.chat.paper.data.constants.Permissions.stripColors
import mc.xalitoria.chat.paper.data.db.IgnoreCache
import mc.xalitoria.chat.paper.data.db.SettingCache
import mc.xalitoria.chat.paper.data.log.ChatLogEntry
import mc.xalitoria.chat.paper.external.NexoHook
import mc.xalitoria.chat.paper.util.CharacterCheck
import mc.xalitoria.chat.paper.util.checkCharacters
import mc.xalitoria.chat.paper.util.linkified
import mc.xalitoria.chat.paper.util.withPlaceholders
import mc.xalitoria.chat.paper.util.withRelationalPlaceholders
import mc.xalitoria.chat.paper.util.withoutCharacters
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener

/** Paper [AsyncChatEvent] listener enforcing character rules, expanding interactive chat tokens, applying formatting, and filtering ignored recipients. */
class ChatEvent(private val plugin: XaliChat) : Listener {

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    fun onAsyncChat(event: AsyncChatEvent) {
        val player = event.player

        val decoratedGlyphs = NexoHook.collectDecoratedGlyphs(event.message())
        val current = PLAIN.serialize(event.message()).trim()
        plugin.logs.chat(ChatLogEntry(System.currentTimeMillis(), player.uniqueId, player.name, current))

        val rawText = limitCharacters(event, player, current) ?: return

        // Placeholders and Nexo tags expand on the template before the message goes in, so typed text is never resolved.
        val template = NexoHook.expandTags(plugin.config.data.chatFormat.withPlaceholders(player))
        val tokens = plugin.interactive.expand(player, rawText)
        val links = player.mayLink()
        val typed = rawText.stripColors(player)
        fun render(viewer: CommandSender?) = ChatFormat.fill(
            NexoHook.expandTags(template.withRelationalPlaceholders(viewer, player)),
            player.name,
            typed,
        )
            .toComponent()
            .let { if (decoratedGlyphs.isEmpty()) it else NexoHook.restoreDecoratedGlyphs(it, decoratedGlyphs) }
            .let { if (links) it.linkified() else it }
            .let { if (tokens.isEmpty) it else with(plugin.interactive) { it.expandTokens(tokens) } }

        // Only relational placeholders differ per viewer; otherwise one component serves everyone.
        val shared = if ("%rel_" in template) null else render(null)
        //chatLogger.info(PLAIN.serialize(shared ?: render(null)))
        event.renderer { _, _, _, viewer -> shared ?: render(viewer as? CommandSender) }

        // Senders with a bypass permission stay visible to viewers who ignore or mute chat.
        val bypassesIgnore = player.hasPermission(Permissions.BYP_MSG_IGNORE)
        val bypassesMute = player.hasPermission(Permissions.BYP_MUTE_PLAYERS)
        val before = event.viewers().size
        event.viewers().removeIf { viewer ->
            viewer is Player && (
                IgnoreCache.hidesFrom(viewer.uniqueId, player, bypassesIgnore) ||
                    (!bypassesMute && SettingCache.isEnabled(viewer.uniqueId, MUTE_PLAYERS))
                )
        }
        debug(
            "Chat from {0}: {1} tokens, per-viewer render={2}, {3}/{4} viewers hidden (bypassIgnore={5}, bypassMute={6})",
            player.name, tokens.size, shared == null, before - event.viewers().size, before, bypassesIgnore, bypassesMute,
        )
    }

    /**
     * Applies `characters` to what the player typed (`originalMessage`, so what other plugins turned it into doesn't
     * count). Returns the text to send, which is [current] unless it was stripped, or null when the message is refused.
     */
    private fun limitCharacters(event: AsyncChatEvent, player: Player, current: String): String? {
        val original = if (event.message() === event.originalMessage()) current else PLAIN.serialize(event.originalMessage()).trim()
        when (val check = plugin.checkCharacters(player, original, privateMessage = false)) {
            CharacterCheck.Allowed, is CharacterCheck.Alerted -> return current
            is CharacterCheck.Strip -> {
                // On the component, so that what other plugins put in the message keeps its colors and events.
                val stripped = event.message().withoutCharacters(check.remove)
                val plain = PLAIN.serialize(stripped).trim()
                if (plain.isEmpty()) return refuse(event, player, check.characters)
                debug("Chat from {0} had characters removed: {1}", player.name, check.characters)
                player warn plugin.messageConfig.data.commands.characters.stripped(check.characters)
                event.message(stripped)
                return plain
            }
            is CharacterCheck.Block -> return refuse(event, player, check.characters)
        }
    }

    private fun refuse(event: AsyncChatEvent, player: Player, characters: String): String? {
        debug("Chat from {0} blocked for characters: {1}", player.name, characters)
        event.isCancelled = true
        player fail plugin.messageConfig.data.commands.characters.blocked(characters)
        return null
    }
}
