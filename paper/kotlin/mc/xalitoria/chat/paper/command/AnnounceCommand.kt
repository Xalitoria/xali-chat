package mc.xalitoria.chat.paper.command

import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.xalitoria.util.paper.nameOrId
import com.xalitoria.util.paper.runOwned
import com.xalitoria.util.paper.suggestMatching
import com.xalitoria.util.message.fail
import com.xalitoria.util.message.pass
import com.xalitoria.util.message.warn
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands.argument
import io.papermc.paper.command.brigadier.Commands.literal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug
import mc.xalitoria.chat.paper.command.argument.KnownPlayerArgument
import mc.xalitoria.chat.paper.data.constants.Permissions
import mc.xalitoria.chat.paper.modal.command.XCommand
import mc.xalitoria.chat.paper.util.ProxyAnnouncements
import org.bukkit.OfflinePlayer
import org.bukkit.command.CommandSender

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
    fun node(label: String, global: Boolean): LiteralArgumentBuilder<CommandSourceStack> = literal(label)
        .requires { it.sender.hasPermission(if (global) Permissions.CMD_ADMIN_ANNOUNCE_GLOBAL else Permissions.CMD_ADMIN_ANNOUNCE) }
        .executor { it fail msg.usage(label) }
        .then(argument("announcement", StringArgumentType.word())
            // A server holds only the announcements that name it; the proxy's master has the rest, which a global one can play.
            .suggests { _, builder -> builder.suggestMatching(if (global) plugin.announcements.announcements.keys + ProxyAnnouncements.keys else plugin.announcements.announcements.keys) }
            .executor { play(it, label, global, getArgument("announcement", String::class.java), null) }
            .then(argument("player", KnownPlayerArgument(plugin.server) { msg.targetInvalid(it) })
                .executor { play(it, label, global, getArgument("announcement", String::class.java), getArgument("player", OfflinePlayer::class.java)) }
            )
        )

    private fun play(sender: CommandSender, label: String, global: Boolean, key: String, target: OfflinePlayer?) {
        val permission = if (global) Permissions.CMD_ADMIN_ANNOUNCE_GLOBAL else Permissions.CMD_ADMIN_ANNOUNCE
        if (!sender.hasPermission(permission)) {
            debug("/{0} denied for {1}: missing {2}", label, sender.name, permission)
            return sender fail noPermission
        }

        val announcement = plugin.announcements.announcements[key]
        if (announcement == null && !global) return sender fail msg.unknown(key)
        if (announcement != null && !announcement.enable) return sender fail msg.disabled(key)

        debug("/{0} by {1}: {2} for {3}", label, sender.name, key, target?.nameOrId ?: "everyone")
        if (!global) return playHere(sender, key, target)

        // The proxy's master knows every announcement, which this server may not hold (it keeps the ones that name it), so it answers.
        plugin.scope.launch(Dispatchers.Default) {
            val outcome = plugin.messenger.announce(key, target?.uniqueId, target?.name, known = announcement != null)
            sender.runOwned(plugin) {
                debug("Proxy announce {0}: status={1} {2}", key, outcome.status, outcome.ack?.status)
                when (outcome.ack?.status) {
                    PLAYED -> sender pass if (target == null) msg.playedForAll(key) else msg.played(key, target.nameOrId)
                    DISABLED -> sender fail msg.disabled(key)
                    UNKNOWN -> sender fail msg.unknown(key)
                    NOBODY_ONLINE -> sender fail msg.nobodyOnTargets(key)
                    null -> when (outcome.status) {
                        SENT -> sender warn msg.proxySilent
                        // Velocity forwarding is on, so a player here is needed to reach the proxy; without one nothing runs anywhere.
                        NO_CARRIER -> sender fail msg.nobodyToCarry(key)
                        // Velocity forwarding is off, so this server is all there is.
                        NO_SECRET -> playHere(sender, key, target, warnLocalOnly = true)
                    }
                }
            }
        }
    }

    /** Plays [key] on this server and tells [sender] how it went; warns [msg.localOnly] only when it actually starts. */
    private fun playHere(sender: CommandSender, key: String, target: OfflinePlayer?, warnLocalOnly: Boolean = false) {
        when (plugin.announcements.announce(key, target?.uniqueId, target?.name, respectServers = false)) {
            STARTED -> {
                if (warnLocalOnly) sender warn msg.localOnly
                sender pass if (target == null) msg.playedForAll(key) else msg.played(key, target.nameOrId)
            }
            NOBODY_ONLINE -> sender fail msg.nobodyOnline(key)
            DISABLED -> sender fail msg.disabled(key)
            UNKNOWN, SKIPPED_SERVER -> sender fail msg.unknown(key)
        }
    }

    private val cmdMsg get() = XaliChat.INSTANCE.messageConfig.data.commands
    private val msg get() = cmdMsg.announce
    private val noPermission get() = cmdMsg.noPermission
}
