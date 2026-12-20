package mc.xalitoria.chat.paper.modal.ic

import com.discordsrv.api.DiscordSRV
import com.discordsrv.api.color.Color as DiscordColor
import com.discordsrv.api.component.MinecraftComponent
import com.discordsrv.api.discord.entity.interaction.component.ComponentIdentifier
import com.discordsrv.api.discord.entity.interaction.component.component.ActionRowComponent
import com.discordsrv.api.discord.entity.interaction.component.impl.DiscordButton
import com.discordsrv.api.discord.entity.interaction.component.impl.DiscordOptionSelectMenu
import com.discordsrv.api.discord.entity.message.DiscordMessageEmbed
import com.discordsrv.api.discord.entity.message.SendableDiscordMessage
import com.discordsrv.api.eventbus.Subscribe
import com.discordsrv.api.events.discord.interaction.component.DiscordButtonInteractionEvent
import com.discordsrv.api.events.discord.interaction.component.DiscordSelectMenuInteractionEvent
import com.discordsrv.api.events.message.postprocess.discord.DiscordChatMessagePostProcessEvent
import com.discordsrv.api.events.message.postprocess.game.GameChatMessagePostProcessEvent
import com.discordsrv.api.events.message.preprocess.game.GameChatMessagePreProcessEvent
import com.xalitoria.util.color.stripCmiGradients
import com.xalitoria.util.color.stripColors
import com.xalitoria.util.message.MINI
import com.xalitoria.util.message.PLAIN
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug
import mc.xalitoria.chat.paper.data.constants.Permissions
import mc.xalitoria.chat.paper.data.db.IgnoreCache
import mc.xalitoria.chat.paper.data.db.SettingCache
import mc.xalitoria.chat.paper.data.db.tables.Setting
import mc.xalitoria.chat.paper.external.NexoHook
import mc.xalitoria.chat.paper.modal.ic.ItemDetails.BookSnapshot
import mc.xalitoria.chat.paper.modal.ic.ItemDetails.InteractiveCapture
import mc.xalitoria.chat.paper.modal.ic.ItemDetails.ItemSnapshot
import mc.xalitoria.chat.paper.util.CHAT_MINI
import mc.xalitoria.chat.paper.util.linkified
import net.kyori.adventure.text.Component
import org.bukkit.permissions.Permissible
import org.bukkit.permissions.PermissibleBase
import java.io.ByteArrayInputStream
import java.util.Collections
import java.util.IdentityHashMap
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.uuid.Uuid
import mc.xalitoria.chat.paper.data.constants.Permissions.mayLink
import mc.xalitoria.chat.paper.data.constants.Permissions.stripColors as stripFormat

/**
 * DiscordSRV Ascension (3.0) bridge, loaded only when DiscordSRV-Ascension is present.
 *
 * - Game -> Discord: strips formatting tags, replaces `[item]`/`[inv]`/`[ender]`/`[ping]` with readable stand-ins,
 *   and attaches rendered Minecraft PNG embeds (item icon + tooltip, player inventory GUI, ender chest GUI, shulker
 *   box contents) plus interactive Discord slot-picker select menus and book pagination buttons directly onto the
 *   outgoing [SendableDiscordMessage].
 * - Discord -> Game: parses a permission-checked subset of MiniMessage and skips players who muted chat.
 */
class DiscordSRVAddon(
    private val plugin: XaliChat,
    private val interactive: Interactives,
    private val assets: MinecraftAssets,
) {
    private val images = MinecraftImages(assets)

    /** Unique per-JVM tag embedded in component IDs so multiple servers on one Discord bot never race on interactions. */
    private val instanceId: String = newSessionId()

    /** Bridges [GameChatMessagePreProcessEvent] -> [GameChatMessagePostProcessEvent] by event identity. */
    private val pending: MutableMap<GameChatMessagePreProcessEvent, InteractiveCapture> =
        Collections.synchronizedMap(IdentityHashMap())
    private val embedCooldowns = ConcurrentHashMap<UUID, Long>()

    private class SlotSession(val owner: String, val slots: Map<Int, ItemSnapshot>, val expiresAt: Long)
    private class BookSession(val owner: String, val book: BookSnapshot, val color: DiscordColor, val expiresAt: Long)

    private val slotSessions: MutableMap<String, SlotSession> = Collections.synchronizedMap(
        object : LinkedHashMap<String, SlotSession>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SlotSession>) = size > MAX_SESSIONS
        }
    )

    private val bookSessions: MutableMap<String, BookSession> = Collections.synchronizedMap(
        object : LinkedHashMap<String, BookSession>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, BookSession>) = size > MAX_SESSIONS
        }
    )

    @Volatile
    private var subscribed = false

    fun register(): Boolean {
        if (subscribed || !DiscordSRV.isAvailable()) return subscribed
        DiscordSRV.get().eventBus().subscribe(this)
        subscribed = true
        return true
    }

    fun unregister() {
        if (!subscribed) return
        DiscordSRV.optional().ifPresent { it.eventBus().unsubscribe(this) }
        subscribed = false
        pending.clear()
        embedCooldowns.clear()
        slotSessions.clear()
        bookSessions.clear()
    }

    @Subscribe
    fun onGameChat(event: GameChatMessagePreProcessEvent) {
        val message = event.message?.asAdventure() ?: return
        val plainIn = PLAIN.serialize(message)
        val playerUuid = event.player.uniqueId()
        val capture = plugin.server.getPlayer(playerUuid)?.let { interactive.capture(it, plainIn) }
        val result = message.mapText { text ->
            var stripped = text
            repeat(8) {
                val next = MINI.stripTags(stripped).stripColors().stripCmiGradients()
                if (next == stripped) return@repeat
                stripped = next
            }
            capture?.replacePlaceholders(stripped, ::sanitizeDiscordMentions) ?: stripped
        }
        if (capture != null && capture.hasVisuals && plugin.config.data.discord.interactiveEmbeds) {
            val now = System.currentTimeMillis()
            val prev = embedCooldowns[playerUuid]
            if (prev == null || now - prev >= EMBED_COOLDOWN_MS) {
                if (embedCooldowns.size >= MAX_SESSIONS) embedCooldowns.clear()
                embedCooldowns[playerUuid] = now
                synchronized(pending) {
                    if (pending.size > MAX_PENDING) pending.clear()
                    pending[event] = capture
                }
            }
        }
        debug("DiscordSRV game chat from {0}: in={1} tokens={2} out={3}", event.player.username(), plainIn, capture?.descriptions.orEmpty(), PLAIN.serialize(result))
        event.message = MinecraftComponent.fromAdventure(result)
    }

    @Subscribe
    fun onGameChatPostProcess(event: GameChatMessagePostProcessEvent) {
        val capture = pending.remove(event.preEvent) ?: return
        if (event.isCancelled || !plugin.config.data.discord.interactiveEmbeds) return

        val builder = copyMessage(event.message)
        val embeds = mutableListOf<DiscordMessageEmbed>()
        val attachments = LinkedHashMap<String, ByteArray>()
        val rows = mutableListOf<Array<ActionRowComponent<*>>>()

        try {
            capture.item?.let { addItemRender(capture.playerName, it, "item", embeds, attachments, rows) }
            capture.inventory?.let { inv ->
                val file = "inventory.png"
                attachments[file] = images.renderPlayerInventoryGui(inv)
                embeds.add(DiscordMessageEmbed.builder()
                    .setAuthor(NexoHook.sanitizeDiscordText(inv.title).ifBlank { "${inv.playerName}'s Inventory" }, null, null)
                    .setColor(INVENTORY_COLOR)
                    .setImageUrl("attachment://$file")
                    .apply { if (inv.xpLevel > 0) setFooter("Level ${inv.xpLevel}", null) }
                    .build())
                registerSlotSelects(inv.playerName, inv.allSlots(), "Inspect an inventory item...", rows)
            }
            capture.ender?.let { ender ->
                val file = "ender.png"
                attachments[file] = images.renderContainerGui(ender)
                embeds.add(DiscordMessageEmbed.builder()
                    .setAuthor(NexoHook.sanitizeDiscordText(assets.font().plainText(ender.title)).ifBlank { "${capture.playerName}'s Ender Chest" }, null, null)
                    .setColor(ENDER_COLOR)
                    .setImageUrl("attachment://$file")
                    .build())
                registerSlotSelects(capture.playerName, ender.slots, "Inspect an ender chest item...", rows)
            }
        } catch (e: Exception) {
            plugin.logger.warning("Failed to render interactive Discord embed for ${capture.playerName}: ${e.message}")
            debug("Interactive Discord embed render error: {0}", e)
            return
        }

        if (embeds.isEmpty()) return
        // Respect Discord's limits (10 embeds, 10 files, 5 action rows), accounting for anything already on the message.
        val src = event.message
        embeds.take((MAX_EMBEDS - src.embeds.size).coerceAtLeast(0)).forEach { builder.addEmbed(it) }
        attachments.entries.take((MAX_ATTACHMENTS - src.attachments.size).coerceAtLeast(0)).forEach { [name, bytes] ->
            builder.addAttachment(ByteArrayInputStream(bytes), name)
        }
        rows.take((MAX_ACTION_ROWS - src.components.size).coerceAtLeast(0)).forEach { builder.addActionRow(*it) }
        event.message = builder.build()
        debug("Attached {0} interactive embed(s), {1} PNG(s), {2} component row(s) for {3}", embeds.size, attachments.size, rows.size, capture.playerName)
    }

    @Subscribe
    fun onSelectMenu(event: DiscordSelectMenuInteractionEvent) {
        val id = event.identifier ?: return
        if (id.extensionName != EXTENSION) return
        val parsed = DiscordComponentIds.parseSlotMenu(id.identifier) ?: return
        if (!parsed.belongsTo(instanceId)) return
        val session = slotSessions[parsed.sessionKey]?.takeIf { System.currentTimeMillis() < it.expiresAt }
        val slot = DiscordComponentIds.parseSelectedSlot(event.asJDA().values.firstOrNull()?.toString())
        val item = if (session != null && slot != null) session.slots[slot] else null

        if (item == null || session == null) return event.asJDA().reply(EXPIRED_MESSAGE).setEphemeral(true).queue(
            {},
            { debug("Discord slot expired reply failed: {0}", it) },
        )

        event.asJDA().deferReply(true).queue(
            {
                val reply = try {
                    SendableDiscordMessage.builder().apply {
                        val embeds = mutableListOf<DiscordMessageEmbed>()
                        val attachments = LinkedHashMap<String, ByteArray>()
                        val rows = mutableListOf<Array<ActionRowComponent<*>>>()
                        addItemRender(session.owner, item, "slot", embeds, attachments, rows)
                        embeds.take(MAX_EMBEDS).forEach { addEmbed(it) }
                        attachments.entries.take(MAX_ATTACHMENTS).forEach { [name, bytes] -> addAttachment(ByteArrayInputStream(bytes), name) }
                        rows.take(MAX_ACTION_ROWS).forEach { addActionRow(*it) }
                    }.build()
                } catch (e: Exception) {
                    plugin.logger.warning("Failed to render Discord slot preview for ${session.owner}: ${e.message}")
                    debug("Discord slot inspect render error: {0}", e)
                    SendableDiscordMessage.builder().setContent(RENDER_ERROR_MESSAGE).build()
                }
                event.hook().editOriginal(reply).whenFailed { debug("Discord slot inspect reply failed: {0}", it) }
            },
            { debug("Discord slot inspect defer failed: {0}", it) },
        )
    }

    @Subscribe
    fun onButton(event: DiscordButtonInteractionEvent) {
        val id = event.identifier ?: return
        if (id.extensionName != EXTENSION) return
        val parsed = DiscordComponentIds.parseBookButton(id.identifier) ?: return
        if (!parsed.belongsTo(instanceId)) return
        val session = bookSessions[parsed.sessionKey]?.takeIf { System.currentTimeMillis() < it.expiresAt } ?: run {
            event.sendMessage(SendableDiscordMessage.builder().setContent(EXPIRED_MESSAGE).build(), true)
                .whenFailed { debug("Discord book expired reply failed: {0}", it) }
            return
        }
        val defer = if (parsed.action == "open") event.asJDA().deferReply(true) else event.asJDA().deferEdit()
        defer.queue(
            {
                val message = try {
                    buildBookPageMessage(parsed.sessionKey, session, parsed.page)
                } catch (e: Exception) {
                    plugin.logger.warning("Failed to render Discord book preview for ${session.owner}: ${e.message}")
                    debug("Discord book render error: {0}", e)
                    SendableDiscordMessage.builder().setContent(RENDER_ERROR_MESSAGE).build()
                }
                event.hook().editOriginal(message).whenFailed { debug("Discord book reply failed: {0}", it) }
            },
            { debug("Discord book defer failed: {0}", it) },
        )
    }

    @Subscribe
    fun onDiscordChat(event: DiscordChatMessagePostProcessEvent) {
        val linkedUuid = DiscordSRV.get().profileManager().getCachedProfile(event.preEvent.message.author.id)?.playerUUID()
        val linked = linkedUuid?.let(plugin.server::getPlayer)
        val author: Permissible = linked ?: NOBODY
        event.message.asAdventure()?.let { message ->
            event.message = MinecraftComponent.fromAdventure(message
                .mapText { CHAT_MINI.deserialize(it.stripFormat(author, Permissions.FORMAT_DISCORD)) }
                .let { if (author.mayLink(Permissions.FORMAT_DISCORD)) it.linkified() else it })
        }
        val bypassesIgnore = linked?.hasPermission(Permissions.BYP_MSG_IGNORE) == true
        val bypassesMute = linked?.hasPermission(Permissions.BYP_MUTE_PLAYERS) == true
        event.recipients?.removeIf { recipient ->
            (linkedUuid != null && !bypassesIgnore && IgnoreCache.isIgnoring(recipient.uniqueId(), linkedUuid)) ||
                (!bypassesMute && SettingCache.isEnabled(recipient.uniqueId(), Setting.MUTE_PLAYERS))
        }
    }

    private fun addItemRender(
        owner: String,
        item: ItemSnapshot,
        prefix: String,
        embeds: MutableList<DiscordMessageEmbed>,
        attachments: MutableMap<String, ByteArray>,
        rows: MutableList<Array<ActionRowComponent<*>>>,
    ) {
        val itemName = NexoHook.sanitizeDiscordText(assets.font().plainText(item.displayName))
            .ifBlank { item.nexoItemId ?: item.materialKey.substringAfter(':') }
        val color = DiscordColor(item.accentColor.red, item.accentColor.green, item.accentColor.blue)
        val iconFile = "${prefix}_icon.png"
        attachments[iconFile] = images.renderItemIcon(item, size = 48)

        val embedBuilder = DiscordMessageEmbed.builder()
            .setAuthor("$owner's Item", null, null)
            .setTitle(if (item.amount > 1) "$itemName x${item.amount}" else itemName)
            .setColor(color)
            .setThumbnailUrl("attachment://$iconFile")

        if (!item.hideTooltip && (item.tooltipLines.size > 1 || item.container != null)) {
            val tipFile = "${prefix}_tooltip.png"
            attachments[tipFile] = images.renderTooltip(item.tooltipLines, item.container, tooltipStyle = item.tooltipStyle)
            embedBuilder.setImageUrl("attachment://$tipFile")
        }
        embeds.add(embedBuilder.build())

        item.container?.let { registerSlotSelects(owner, it.slots, "Inspect an item inside $itemName...", rows) }
        item.book?.let { book ->
            val key = newSessionId()
            bookSessions[key] = BookSession(owner, book, color, System.currentTimeMillis() + SESSION_TTL_MS)
            val button = DiscordButton.builder(
                ComponentIdentifier.of(EXTENSION, DiscordComponentIds.bookButton(instanceId, key, "open", 0)),
                DiscordButton.Style.SECONDARY,
            ).setLabel("Read Book (${book.pages.size} ${if (book.pages.size == 1) "page" else "pages"})").build()
            rows.add(arrayOf(button))
        }
    }

    private fun registerSlotSelects(
        owner: String,
        slots: Map<Int, ItemSnapshot>,
        placeholder: String,
        rows: MutableList<Array<ActionRowComponent<*>>>,
    ) {
        if (slots.isEmpty()) return
        val font = assets.font()
        val key = newSessionId()
        slotSessions[key] = SlotSession(owner, slots, System.currentTimeMillis() + SESSION_TTL_MS)

        val options = slots.entries.map { [slot, item] ->
            val name = NexoHook.sanitizeDiscordText(font.plainText(item.displayName))
                .ifBlank { item.nexoItemId ?: item.materialKey.substringAfter(':') }
            val qty = if (item.amount > 1) " x${item.amount}" else ""
            DiscordOptionSelectMenu.Option(
                ComponentIdentifier.of(EXTENSION, DiscordComponentIds.slotOption(slot)),
                "${slot + 1} - $name$qty".take(100),
                null,
                false,
            )
        }

        options.chunked(25).forEachIndexed { pageIndex, chunk ->
            if (rows.size >= MAX_ACTION_ROWS) return
            rows.add(arrayOf(DiscordOptionSelectMenu(
                ComponentIdentifier.of(EXTENSION, DiscordComponentIds.slotMenu(instanceId, key, pageIndex)),
                false,
                false,
                placeholder.take(100),
                chunk,
            )))
        }
    }

    private fun buildBookPageMessage(sessionKey: String, session: BookSession, page: Int): SendableDiscordMessage {
        val total = session.book.pages.size.coerceAtLeast(1)
        val clamped = page.coerceIn(0, total - 1)
        val file = "book_${clamped}.png"
        val footer = buildString {
            session.book.author?.takeIf { it.isNotBlank() }?.let { append("by $it • ") }
            append("Page ${clamped + 1} / $total")
        }
        val builder = SendableDiscordMessage.builder()
            .addEmbed(DiscordMessageEmbed.builder()
                .setTitle(session.book.title?.takeIf { it.isNotBlank() } ?: "${session.owner}'s Book")
                .setColor(session.color)
                .setImageUrl("attachment://$file")
                .setFooter(footer, null)
                .build())
            .addAttachment(ByteArrayInputStream(images.renderBookPage(session.book, clamped)), file)
        if (total > 1) {
            val prev = DiscordButton.builder(
                ComponentIdentifier.of(EXTENSION, DiscordComponentIds.bookButton(instanceId, sessionKey, "prev", (clamped - 1).coerceAtLeast(0))),
                DiscordButton.Style.SECONDARY,
            ).setLabel("◀ Previous").setDisabled(clamped <= 0).build()
            val next = DiscordButton.builder(
                ComponentIdentifier.of(EXTENSION, DiscordComponentIds.bookButton(instanceId, sessionKey, "next", (clamped + 1).coerceAtMost(total - 1))),
                DiscordButton.Style.SECONDARY,
            ).setLabel("Next ▶").setDisabled(clamped >= total - 1).build()
            builder.addActionRow(prev, next)
        }
        return builder.build()
    }

    private fun copyMessage(src: SendableDiscordMessage): SendableDiscordMessage.Builder =
        SendableDiscordMessage.builder().apply {
            src.content?.let { setContent(it) }
            src.embeds.forEach { addEmbed(it) }
            src.components.forEach { addComponent(it) }
            setAllowedMentions(if (src.allowedMentions.isNotEmpty()) src.allowedMentions else emptyList())
            src.webhookUsername?.let { setWebhookUsername(it) }
            src.webhookAvatarUrl?.let { setWebhookAvatarUrl(it) }
            src.attachments.forEach { [stream, name] -> addAttachment(stream, name) }
            setSuppressedNotifications(src.isSuppressedNotifications)
            setSuppressedEmbeds(src.isSuppressedEmbeds)
            src.messageIdToReplyTo?.let { setMessageIdToReplyTo(it) }
        }

    private fun newSessionId(): String = Uuid.random().toHexString().take(8)

    private companion object {
        const val EXTENSION = "xalichat"
        const val MAX_PENDING = 64
        const val MAX_SESSIONS = 200
        const val MAX_EMBEDS = 10
        const val MAX_ATTACHMENTS = 10
        const val MAX_ACTION_ROWS = 5
        const val EMBED_COOLDOWN_MS = 2_000L
        const val SESSION_TTL_MS = 15 * 60 * 1000L
        const val EXPIRED_MESSAGE = "This interactive preview has expired."
        const val RENDER_ERROR_MESSAGE = "Could not render this interactive preview."
        val INVENTORY_COLOR = DiscordColor(0x55, 0xFF, 0xFF)
        val ENDER_COLOR = DiscordColor(0xFF, 0x55, 0xFF)

        /** A permissible with no permissions, for Discord users with no online linked player. */
        val NOBODY = PermissibleBase(null)

        val EVERYTHING = Regex("(?s).+").toPattern()

        /** Replaces the content of every text node with [transform]'s result. */
        fun Component.mapText(transform: (String) -> Any): Component = replaceText { config ->
            config.match(EVERYTHING).replacement { result, _ ->
                when (val mapped = transform(result.group())) {
                    is Component -> mapped
                    else -> Component.text(mapped.toString())
                }
            }
        }
    }
}

internal fun sanitizeDiscordMentions(text: String): String = text
    .replace("@everyone", "@\u200Beveryone", ignoreCase = true)
    .replace("@here", "@\u200Bhere", ignoreCase = true)
    .replace("<@", "<@\u200B")
