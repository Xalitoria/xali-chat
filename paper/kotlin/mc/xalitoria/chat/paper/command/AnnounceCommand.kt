package mc.xalitoria.chat.paper.command

import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import com.xalitoria.chat.protocol.Message
import com.xalitoria.util.bukkit.nameOrId
import com.xalitoria.util.bukkit.runOwned
import com.xalitoria.util.bukkit.suggestMatching
import com.xalitoria.util.message.*
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug
import mc.xalitoria.chat.paper.command.argument.KnownPlayerArgument
import mc.xalitoria.chat.paper.data.constants.Permissions
import mc.xalitoria.chat.paper.modal.command.XCommand
import mc.xalitoria.chat.paper.util.ProxyAnnouncements
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.bukkit.OfflinePlayer

/**
 * `/xannounce <announcement> [player]` plays an announcement from `announcements.yml` on this server. With a player it
 * is about them (their name and UUID fill `{name}` and `{uuid}`); without, it is about nobody and each viewer of a
 * message gets their own. [GlobalAnnounceCommand] plays it on every server its `servers` list names instead, from any
 * server: the proxy's master decides what exists, since this server holds only the announcements that name it.
 */
object AnnounceCommand : XCommand(XaliChat.INSTANCE) {
    override val description: String = "Plays an announcement from announcements.yml"
    override val mainCommand = "xannounce"
    override val aliases: List<String> = ["announce", "ann"]
    override fun builder(): LiteralArgumentBuilder<CommandSourceStack> = node(mainCommand, global = false)

    /** The command tree under [label]; [global] relays it through the proxy to every server, this one included. */
    fun node(label: String, global: Boolean): LiteralArgumentBuilder<CommandSourceStack> = Commands
        .literal(label)
        .requires { it.sender.hasPermission(if (global) Permissions.CMD_ADMIN_ANNOUNCE_GLOBAL else Permissions.CMD_ADMIN_ANNOUNCE) }
        .executes { ctx -> ctx.source.sender fail msg.usage(label); Command.SINGLE_SUCCESS }
        .then(Commands
            .argument("announcement", StringArgumentType.word())
            // A server holds only the announcements that name it; the proxy's master has the rest, which a global one can play.
            .suggests { _, builder -> builder.suggestMatching(if (global) plugin.announcements.announcements.keys + ProxyAnnouncements.keys else plugin.announcements.announcements.keys) }
            .executes { ctx -> play(ctx, label, global, null) }
            .then(Commands
                .argument("player", KnownPlayerArgument(plugin.server) { msg.targetInvalid(it) })
                .executes { ctx -> play(ctx, label, global, ctx.getArgument("player", OfflinePlayer::class.java)) }
            )
        )

    private fun play(ctx: CommandContext<CommandSourceStack>, label: String, global: Boolean, target: OfflinePlayer?): Int {
        val sender = ctx.source.sender
        val permission = if (global) Permissions.CMD_ADMIN_ANNOUNCE_GLOBAL else Permissions.CMD_ADMIN_ANNOUNCE
        if (!sender.hasPermission(permission)) {
            debug("/{0} denied for {1}: missing {2}", label, sender.name, permission)
            sender fail noPermission
            return Command.SINGLE_SUCCESS
        }

        val key = StringArgumentType.getString(ctx, "announcement")
        val announcement = plugin.announcements.announcements[key]
        if (announcement == null && !global) {
            sender fail msg.unknown(key)
            return Command.SINGLE_SUCCESS
        }
        if (announcement != null && !announcement.enable) {
            sender fail msg.disabled(key)
            return Command.SINGLE_SUCCESS
        }

        debug("/{0} by {1}: {2} for {3}", label, sender.name, key, target?.nameOrId ?: "everyone")
        if (!global) {
            plugin.announcements.announce(key, target?.uniqueId, target?.name, respectServers = false)
            sender pass if (target == null) msg.playedForAll(key) else msg.played(key, target.nameOrId)
            return Command.SINGLE_SUCCESS
        }

        // The proxy's master knows every announcement, which this server may not hold (it keeps the ones that name it), so it answers.
        plugin.scope.launch(Dispatchers.Default) {
            val outcome = plugin.messenger.announce(key, target?.uniqueId, target?.name, known = announcement != null)
            sender.runOwned(plugin) {
                debug("Proxy announce {0}: sent={1} {2}", key, outcome.sent, outcome.ack?.status)
                when (outcome.ack?.status) {
                    Message.AnnounceAck.Status.PLAYED -> sender pass if (target == null) msg.playedForAll(key) else msg.played(key, target.nameOrId)
                    Message.AnnounceAck.Status.DISABLED -> sender fail msg.disabled(key)
                    Message.AnnounceAck.Status.UNKNOWN -> sender fail msg.unknown(key)
                    // Nothing could be sent: this server is all there is, if it holds the announcement.
                    null -> if (!outcome.sent && announcement != null) {
                        sender warn msg.localOnly
                        plugin.announcements.announce(key, target?.uniqueId, target?.name, respectServers = false)
                        sender pass if (target == null) msg.playedForAll(key) else msg.played(key, target.nameOrId)
                    } else if (!outcome.sent) sender fail msg.unknown(key)
                    else sender warn msg.proxySilent
                }
            }
        }
        return Command.SINGLE_SUCCESS
    }

    private val cmdMsg get() = XaliChat.INSTANCE.messageConfig.data.commands
    private val msg get() = cmdMsg.announce
    private val noPermission get() = cmdMsg.noPermission
}
