package mc.xalitoria.chat.paper.command

import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.xalitoria.chat.protocol.Message
import com.xalitoria.chat.spy.SpyPriority
import com.xalitoria.util.bukkit.findKnownPlayer
import com.xalitoria.util.bukkit.findOnlinePlayer
import com.xalitoria.util.bukkit.hasAnyPermission
import com.xalitoria.util.bukkit.nameOrId
import com.xalitoria.util.bukkit.runOwned
import com.xalitoria.util.message.*
import com.xalitoria.util.serial.toUuidOrNull
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug
import mc.xalitoria.chat.paper.data.constants.Permissions
import mc.xalitoria.chat.paper.data.constants.Permissions.mayLink
import mc.xalitoria.chat.paper.data.constants.Permissions.stripColors
import mc.xalitoria.chat.paper.data.db.IgnoreCache
import mc.xalitoria.chat.paper.data.db.SettingCache
import mc.xalitoria.chat.paper.data.db.tables.Setting
import mc.xalitoria.chat.paper.data.log.MessageLogEntry
import mc.xalitoria.chat.paper.external.StaffHook
import mc.xalitoria.chat.paper.external.VanishAPI
import mc.xalitoria.chat.paper.modal.command.XCommand
import mc.xalitoria.chat.paper.modal.ic.Interactives
import mc.xalitoria.chat.paper.util.*
import org.bukkit.command.CommandSender
import org.bukkit.command.ConsoleCommandSender
import net.xalitoria.staff.StaffChannel
import org.bukkit.entity.Player
import java.util.UUID

/** Brigadier command (`/xmessage` / `/msg` / `/tell`) sending local and cross-server private messages. */
object MessageCommand : XCommand(XaliChat.INSTANCE) {
    override val description: String = "Private message command"
    override val mainCommand = "xmessage"
    override val aliases: List<String> = ["message", "msg", "pm", "tell", "t", "whisper", "w"]
    override fun builder(): LiteralArgumentBuilder<CommandSourceStack> = Commands
        .literal(mainCommand)
        .requires { it.sender.hasPermission(Permissions.MESSAGE) }
        .executes { ctx ->
            val sender = ctx.source.sender
            if (sender.hasPermission(Permissions.MESSAGE)) sender send msg.usage(mainCommand) else sender fail noPermission
            Command.SINGLE_SUCCESS
        }
        .then(Commands
            .argument("target", StringArgumentType.word())
            .suggestOnlinePlayers(plugin.server)
            .executes { ctx ->
                val sender = ctx.source.sender
                if (sender.hasPermission(Permissions.MESSAGE)) sender send msg.usage(mainCommand) else sender fail noPermission
                Command.SINGLE_SUCCESS
            }
            .then(Commands
                .argument("message", StringArgumentType.greedyString())
                .executes { ctx ->
                    send(
                        ctx.source.sender,
                        StringArgumentType.getString(ctx, "target"),
                        StringArgumentType.getString(ctx, "message")
                    )
                    Command.SINGLE_SUCCESS
                }
            )
        )

    /**
     * Sends [message] from [sender] to the player [receiverName] (or the console), on this server or, through the
     * proxy, on another. Used by `/msg` and `/reply`.
     */
    fun send(sender: CommandSender, receiverName: String, message: String) {
        if (!sender.hasPermission(Permissions.MESSAGE)) {
            debug("/xmessage denied for {0}: missing xalichat.message", sender.name)
            sender fail noPermission
            return
        }
        // Players only: the console may write what it likes.
        var message = message
        if (sender is Player) {
            val messages = cmdMsg.characters
            when (val check = plugin.checkCharacters(sender, message, privateMessage = true)) {
                CharacterCheck.Allowed, is CharacterCheck.Alerted -> {}
                is CharacterCheck.Strip -> {
                    val stripped = CharacterRule.strip(message, check.remove).trim()
                    if (stripped.isEmpty()) {
                        sender fail messages.blocked(check.characters)
                        return
                    }
                    debug("/xmessage from {0} had characters removed: {1}", sender.name, check.characters)
                    sender warn messages.stripped(check.characters)
                    message = stripped
                }
                is CharacterCheck.Block -> {
                    debug("/xmessage from {0} blocked for characters: {1}", sender.name, check.characters)
                    sender fail messages.blocked(check.characters)
                    return
                }
            }
        }

        // What the receiver, the console and the spies are shown is the text without the formatting the sender may not use
        // (a click event in a private message would run a command for whoever reads it); the log keeps what was typed.
        val typed = message
        if (sender is Player) message = message.stripColors(sender, Permissions.FORMAT_MESSAGE)

        // `@` isn't allowed in a brigadier word, so the console is reached as plain `console` or `server`,
        // after online players so a player with that name still wins.
        // A vanished player the sender can't see is as good as offline: they aren't found, here or through the proxy.
        val exact = plugin.server.findOnlinePlayer(receiverName)
        if (exact != null && !VanishAPI.canSee(sender, exact)) {
            debug("/xmessage {0} -> {1}: target is vanished", sender.name, exact.name)
            sender fail msg.targetOffline(exact.name)
            return
        }
        val target: CommandSender? =
            exact
                ?: plugin.server.matchPlayer(receiverName).firstOrNull { VanishAPI.canSee(sender, it) }
                ?: plugin.server.consoleSender.takeIf { receiverName.lowercase() in ["console", "server"] }

        debug(
            "/xmessage {0} -> {1}: resolved to {2}",
            sender.name, receiverName, target?.let { "${it::class.simpleName} ${it.name}" } ?: "nobody local",
        )
        when (target) {
            sender -> sender fail msg.self
            is ConsoleCommandSender -> {
                if (!sender.hasAnyPermission(Permissions.MESSAGE, ["console", "server"])) {
                    sender fail noPermission
                    return
                }
                val links = sender.mayLink(Permissions.FORMAT_MESSAGE)
                val tokens = expandInteractive(sender, message, allowSnapshots = true)
                val body = if (tokens.isEmpty) null else PrivateMessageFormat.body(message, links, tokens)
                if (body != null) {
                    StaffHook.sendComponent(sender, StaffChannel.SOCIAL_SPY, PrivateMessageFormat.compose(body) { sentinel ->
                        msg.console.sender(sender.name, "CONSOLE", sentinel)
                    })
                    target.sendMessage(PrivateMessageFormat.compose(body) { sentinel ->
                        msg.console.target(sender.name, "CONSOLE", sentinel)
                    })
                } else {
                    StaffHook.send(sender, StaffChannel.SOCIAL_SPY, msg.console.sender(sender.name, "CONSOLE", message), links)
                    target send msg.console.target(sender.name, "CONSOLE", message)
                }
                ReplyTracker.remember(sender, "CONSOLE")
                // The console is not a player to protect: only the sender's priority counts.
                val priority = SpyPriorities.of(sender, SpyPriority.Kind.SOCIAL)
                record(sender, null, "CONSOLE", typed, priority)
                ReplyTracker.remember(target, sender.name)
                SpyNotifier.notify(plugin, sender.name, "CONSOLE", message, priority, body = body) { it.name == sender.name }
            }
            is Player -> {
                if (sender is Player && IgnoreCache.hidesFrom(target.uniqueId, sender)) {
                    debug("/xmessage {0} -> {1} blocked: target ignores sender", sender.name, target.name)
                    sender fail cmdMsg.ignore.blockedByTarget
                    return
                }
                if (!sender.hasPermission(Permissions.BYP_MSG_IGNORE) && !PrivateMessageGates.allows((sender as? Player)?.uniqueId, target)) {
                    debug("/xmessage {0} -> {1} declined by a message gate", sender.name, target.name)
                    sender fail msg.declined(target.name)
                    return
                }
                if (SettingCache.isEnabled(target.uniqueId, Setting.MUTE_MESSAGES) && sender is Player && !sender.hasPermission(Permissions.BYP_MSG_IGNORE)) {
                    debug("/xmessage {0} -> {1} declined: target turned private messages off", sender.name, target.name)
                    sender fail msg.declined(target.name)
                    return
                }
                // Placeholders always describe the *other* party, as seen by the reader.
                // Whether the addresses in the text are links is the sender's permission, for both of them.
                val links = sender.mayLink(Permissions.FORMAT_MESSAGE)
                val tokens = expandInteractive(sender, message, allowSnapshots = true)
                val body = if (tokens.isEmpty) null else PrivateMessageFormat.body(message, links, tokens)
                val senderName = sender.name
                val targetName = target.name
                val senderPlayer = sender as? Player
                if (body != null) {
                    StaffHook.sendComponent(sender, StaffChannel.SOCIAL_SPY, PrivateMessageFormat.compose(body) { sentinel ->
                        msg.player.sender(senderName, targetName, sentinel) { it.resolvePlaceholders(target, sender) }
                    })
                    target.scheduler.run(plugin, {
                        if (!target.isOnline) return@run
                        StaffHook.sendComponent(target, StaffChannel.SOCIAL_SPY, PrivateMessageFormat.compose(body) { sentinel ->
                            msg.player.target(senderName, targetName, sentinel) { it.resolvePlaceholders(senderPlayer, target) }
                        })
                    }, null)
                } else {
                    StaffHook.send(sender, StaffChannel.SOCIAL_SPY, msg.player.sender(senderName, targetName, message) {
                        it.resolvePlaceholders(target, sender)
                    }, links)
                    target.scheduler.run(plugin, {
                        if (!target.isOnline) return@run
                        StaffHook.send(target, StaffChannel.SOCIAL_SPY, msg.player.target(senderName, targetName, message) {
                            it.resolvePlaceholders(senderPlayer, target)
                        }, links)
                    }, null)
                }
                ReplyTracker.remember(sender, target.name)
                ReplyTracker.remember(target, sender.name)
                val priority = SpyPriorities.of(sender, target, SpyPriority.Kind.SOCIAL)
                record(sender, target.uniqueId, target.name, typed, priority)
                SpyNotifier.notify(plugin, sender.name, target.name, message, priority, subject = sender as? Player, body = body) {
                    it.uniqueId == (sender as? Player)?.uniqueId || it.uniqueId == target.uniqueId
                }
            }
            else -> {
                // Not online here: ask the proxy, which passes it to the server they are on. Without an
                // answer it is "offline" if seen before, else unknown.
                val known = plugin.server.findKnownPlayer(receiverName)
                if (known == null && receiverName.toUuidOrNull() != null) {
                    sender fail msg.targetInvalid(receiverName)
                    return
                }
                val proxyName = known?.name ?: receiverName
                if (!plugin.config.data.crossServerMessages) {
                    debug("/xmessage {0}: {1} not online here and cross-server messages are off", sender.name, proxyName)
                    sender fail
                        if (known != null) msg.targetOffline(known.nameOrId)
                        else msg.targetInvalid(receiverName)
                    return
                }
                debug(
                    "/xmessage {0}: {1} not online here, sending through the proxy (known={2})",
                    sender.name,
                    proxyName,
                    known != null
                )

                val bypassIgnore = sender.hasPermission(Permissions.BYP_MSG_IGNORE)
                val seesVanished = VanishAPI.seesVanished(sender)
                val senderPriority = SpyPriorities.of(sender, SpyPriority.Kind.SOCIAL)
                val links = sender.mayLink(Permissions.FORMAT_MESSAGE)
                val tokens = expandInteractive(sender, message, allowSnapshots = false)
                val body = if (tokens.isEmpty) null else PrivateMessageFormat.body(message, links, tokens)
                val bodyJson = body?.let(GCOMP::serialize)
                plugin.scope.launch(Dispatchers.Default) {
                    val ack = plugin.messenger.whisper(
                        sender, proxyName, message,
                        bypassIgnore = bypassIgnore,
                        seesVanished = seesVanished,
                        priority = senderPriority,
                        links = links,
                        bodyJson = bodyJson,
                    )

                    sender.runOwned(plugin) {
                        debug("Proxy whisper to {0}: {1}", proxyName, ack?.status)
                        when (ack?.status) {
                            Message.WhisperAck.Status.DELIVERED -> {
                                val name = ack.name ?: proxyName
                                if (body != null) {
                                    StaffHook.sendComponent(sender, StaffChannel.SOCIAL_SPY, PrivateMessageFormat.compose(body) { sentinel ->
                                        msg.player.sender(sender.name, name, sentinel)
                                    })
                                } else {
                                    StaffHook.send(sender, StaffChannel.SOCIAL_SPY, msg.player.sender(sender.name, name, message), links)
                                }
                                ReplyTracker.remember(sender, name)
                                // The receiver's priority comes back with the answer; the sender's server tells only its own spies, by the higher of the two.
                                val priority = maxOf(senderPriority, ack.priority)
                                record(sender, null, name, typed, priority)
                                SpyNotifier.notify(plugin, sender.name, name, message, priority, subject = sender as? Player, body = body) {
                                    it.uniqueId == (sender as? Player)?.uniqueId
                                }
                            }
                            Message.WhisperAck.Status.IGNORED -> sender fail cmdMsg.ignore.blockedByTarget
                            Message.WhisperAck.Status.DECLINED -> sender fail msg.declined(ack.name ?: proxyName)
                            else -> sender fail
                                if (known != null) msg.targetOffline(known.nameOrId)
                                else msg.targetInvalid(receiverName)
                        }
                    }
                }
            }
        }
    }

    /** Expands configured interactive chat tokens for a player's private message when enabled in config. */
    private fun expandInteractive(sender: CommandSender, message: String, allowSnapshots: Boolean): Interactives.Expansion =
        if (sender is Player && plugin.config.data.interactiveChat.privateMessages) {
            plugin.interactive.expand(sender, message, allowSnapshots = allowSnapshots)
        } else {
            Interactives.Expansion.EMPTY
        }

    /** Logs a delivered message here, on the sender's server; the receiver's server leaves it out. */
    private fun record(sender: CommandSender, receiverId: UUID?, receiver: String, message: String, priority: Int) {
        plugin.logs.message(MessageLogEntry(System.currentTimeMillis(), (sender as? Player)?.uniqueId, sender.name, receiverId, receiver, message, priority))
    }

    private val cmdMsg get() = XaliChat.INSTANCE.messageConfig.data.commands
    private val msg get() = cmdMsg.message
    private val noPermission get() = cmdMsg.noPermission
}
