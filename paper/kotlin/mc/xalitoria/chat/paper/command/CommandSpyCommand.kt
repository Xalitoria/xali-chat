package mc.xalitoria.chat.paper.command

import com.mojang.brigadier.Command
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.xalitoria.util.message.*
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug
import mc.xalitoria.chat.paper.data.constants.Permissions
import mc.xalitoria.chat.paper.external.StaffHook
import mc.xalitoria.chat.paper.modal.command.XCommand
import mc.xalitoria.chat.paper.util.SpyPriorities
import mc.xalitoria.chat.paper.util.SpyState
import net.xalitoria.staff.StaffChannel
import org.bukkit.entity.Player

/** Brigadier command (`/xcommandspy`) toggling staff command-spy notifications. */
object CommandSpyCommand : XCommand(XaliChat.INSTANCE) {
    override val description: String = "Command spy toggle"
    override val mainCommand = "xcommandspy"
    override val aliases: List<String> = ["commandspy"]
    override fun builder(): LiteralArgumentBuilder<CommandSourceStack> = Commands
        .literal(mainCommand)
        .requires { it.sender.hasPermission(Permissions.CMD_ADMIN_SPY_COMMAND) }
            .executes { ctx ->
                val sender = ctx.source.sender
                if (!sender.hasPermission(Permissions.CMD_ADMIN_SPY_COMMAND)) {
                    debug("/xcommandspy denied for {0}: missing {1}", sender.name, Permissions.CMD_ADMIN_SPY_COMMAND)
                    sender fail noPermission
                    return@executes Command.SINGLE_SUCCESS
                }
                if (sender !is Player) {
                    sender fail playerCommandOnly
                    return@executes Command.SINGLE_SUCCESS
                }
                val enabled = SpyState.toggleCommandSpy(sender.uniqueId)
                StaffHook.setEnabled(sender, StaffChannel.COMMAND_SPY, enabled)
                SpyPriorities.report(XaliChat.INSTANCE, sender)
                debug("{0} toggled commandspy: {1}", sender.name, enabled)
                msg.toggle.get(enabled)?.takeIf { it.isNotBlank() }?.let { sender pass it }
                Command.SINGLE_SUCCESS
            }

    private val cmdMsg get() = XaliChat.INSTANCE.messageConfig.data.commands
    private val msg get() = cmdMsg.commandSpy
    private val noPermission get() = cmdMsg.noPermission
    private val playerCommandOnly get() = cmdMsg.playerCommandOnly
}
