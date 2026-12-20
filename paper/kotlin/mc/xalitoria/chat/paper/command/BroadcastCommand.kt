package mc.xalitoria.chat.paper.command

import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.xalitoria.chat.protocol.Message
import com.xalitoria.util.message.GCOMP
import com.xalitoria.util.message.fail
import com.xalitoria.util.message.info
import com.xalitoria.util.message.send
import com.xalitoria.util.message.warn
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands.argument
import io.papermc.paper.command.brigadier.Commands.literal
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug
import mc.xalitoria.chat.paper.data.constants.Permissions
import mc.xalitoria.chat.paper.modal.command.XCommand
import mc.xalitoria.chat.paper.util.Colorizer

/**
 * `/xbroadcast <message>` sends a server-wide announcement to everyone online and the console. Players who muted
 * broadcasts skip it unless the sender has [Permissions.BYP_MUTE_BROADCASTS]. Formatting is limited by the
 * sender's `xalichat.format.broadcast.*` permissions. [GlobalBroadcastCommand] sends it to every server instead.
 */
object BroadcastCommand : XCommand(XaliChat.INSTANCE) {
    override val description: String = "Server-wide announcement command"
    override val mainCommand = "xbroadcast"
    override val aliases: List<String> = ["broadcast", "bcast", "bc"]
    override fun builder(): LiteralArgumentBuilder<CommandSourceStack> = node(mainCommand, global = false)

    /** The command tree under [label]; [global] relays it through the proxy to every server, this one included. */
    fun node(label: String, global: Boolean): LiteralArgumentBuilder<CommandSourceStack> = literal(label)
        .requires { it.sender.hasPermission(if (global) Permissions.CMD_ADMIN_BROADCAST_GLOBAL else Permissions.CMD_ADMIN_BROADCAST) }
        .executor { it fail msg.usage(label) }
        .then(argument("message", StringArgumentType.greedyString())
            .executor { sender ->
                val permission = if (global) Permissions.CMD_ADMIN_BROADCAST_GLOBAL else Permissions.CMD_ADMIN_BROADCAST
                if (!sender.hasPermission(permission)) {
                    debug("/{0} denied for {1}: missing {2}", label, sender.name, permission)
                    return@executor sender fail noPermission
                }

                val text = getArgument("message", String::class.java)
                val announcement = Colorizer.parse(msg.format, text, sender, Permissions.FORMAT_BROADCAST)
                val bypassesMute = sender.hasPermission(Permissions.BYP_MUTE_BROADCASTS)
                debug("/{0} by {1}: bypassesMute={2}, message={3}", label, sender.name, bypassesMute, text)

                // The console gets a line about it, not the message; the text is only in the debug log.
                if (global) {
                    when (plugin.messenger.sendWithStatus(Message.Broadcast(bypassesMute, GCOMP.serialize(announcement)))) {
                        SENT -> plugin.logger.info("Broadcast by ${sender.name}")
                        NO_CARRIER -> sender fail msg.nobodyToCarry
                        NO_SECRET -> if (plugin.server.onlinePlayers.isEmpty()) {
                            sender fail msg.nobodyOnline
                        } else {
                            sender warn msg.localOnly
                            plugin.announcements.send(bypassesMute, console = false) { [announcement] }
                            plugin.logger.info("Broadcast by ${sender.name}")
                        }
                    }
                } else if (plugin.server.onlinePlayers.isEmpty()) {
                    sender fail msg.nobodyOnline
                } else {
                    plugin.announcements.send(bypassesMute, console = false) { [announcement] }
                    plugin.logger.info("Broadcast by ${sender.name}")
                }
            }
        )

    private val cmdMsg get() = XaliChat.INSTANCE.messageConfig.data.commands
    private val msg get() = cmdMsg.broadcast
    private val noPermission get() = cmdMsg.noPermission
}
