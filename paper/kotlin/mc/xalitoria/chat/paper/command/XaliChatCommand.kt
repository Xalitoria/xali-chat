package mc.xalitoria.chat.paper.command

import com.mojang.brigadier.Command
import com.mojang.brigadier.builder.ArgumentBuilder
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import com.xalitoria.util.message.fail
import com.xalitoria.util.message.pass
import com.xalitoria.util.message.send
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands.literal
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug
import mc.xalitoria.chat.paper.data.constants.Permissions
import mc.xalitoria.chat.paper.modal.command.XCommand
import org.bukkit.command.CommandSender

/** The root command. Every other user-facing command is registered on its own and also runs here under its canonical name without the `x`. */
object XaliChatCommand : XCommand(XaliChat.INSTANCE) {
    override val description: String = "Main command for XaliChat"
    override val mainCommand = "xalichat"
    override val aliases = ["chat"]
    override val overrideKey = "chat"

    private val all: List<XCommand> = [
        MessageCommand,
        ReplyCommand,
        SpamCommand,
        IgnoreCommand,
        SilenceCommand,
        MessageToggleCommand,
        CommandSpyCommand,
        SocialSpyCommand,
        ChatLogCommand,
        BroadcastCommand,
        GlobalBroadcastCommand,
        AnnounceCommand,
        GlobalAnnounceCommand,
        ViewCommand,
        NicknameCommand,
    ]

    /** [all] minus the nickname command when `nickname.enabled` is off, so its labels stay with other plugins. */
    val commands: List<XCommand> = all.filter { it !== NicknameCommand || XaliChat.INSTANCE.config.data.nickname.enable }

    override fun builder(): LiteralArgumentBuilder<CommandSourceStack> = literal(mainCommand)
        .executor { it send cmdMsg.help(mainCommand) }
        .then(literal("reload")
            .requires { it.sender.hasPermission(Permissions.RELOAD) }
            .executor { sender ->
                if (!sender.hasPermission(Permissions.RELOAD)) {
                    debug("/xalichat reload denied for {0}: missing xalichat.reload", sender.name)
                    return@executor sender fail cmdMsg.noPermission
                }
                debug("{0} reloaded the configuration", sender.name)
                try {
                    plugin.reload()
                    sender pass cmdMsg.reload.pass
                } catch (e: Exception) {
                    plugin.logger.fail("Failed to reload configuration", e)
                    sender fail cmdMsg.unexpectedError
                }
            }
        )
        .also { root -> commands.filter { it.exposeAsSubcommand }.forEach { root.then(it.subcommand(it.subcommandName)) } }

    private val cmdMsg get() = XaliChat.INSTANCE.messageConfig.data.commands
}

internal fun <T : ArgumentBuilder<CommandSourceStack, T>> T.executor(block: CommandContext<CommandSourceStack>.(CommandSender) -> Unit): T =
    executes { context ->
        val sender = context.source.sender
        try {
            context.block(sender)
        } catch (e: Exception) {
            XaliChat.INSTANCE.logger.fail("Failed to run XaliChat command for ${sender.name}", e)
            sender fail XaliChat.INSTANCE.messageConfig.data.commands.unexpectedError
        }
        Command.SINGLE_SUCCESS
    }
