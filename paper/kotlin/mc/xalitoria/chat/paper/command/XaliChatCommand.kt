package mc.xalitoria.chat.paper.command

import com.mojang.brigadier.Command
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.xalitoria.util.message.*
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug
import mc.xalitoria.chat.paper.data.constants.Permissions
import mc.xalitoria.chat.paper.modal.command.XCommand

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

    override fun builder(): LiteralArgumentBuilder<CommandSourceStack> = Commands
        .literal(mainCommand)
        .executes { ctx ->
            ctx.source.sender send cmdMsg.help(mainCommand)
            Command.SINGLE_SUCCESS
        }
        .then(Commands
            .literal("reload")
            .requires { it.sender.hasPermission(Permissions.RELOAD) }
            .executes { ctx ->
                val sender = ctx.source.sender
                if (!sender.hasPermission(Permissions.RELOAD)) {
                    debug("/xalichat reload denied for {0}: missing xalichat.reload", sender.name)
                    sender fail cmdMsg.noPermission
                } else {
                    debug("{0} reloaded the configuration", sender.name)
                    try {
                        plugin.reload()
                        sender pass cmdMsg.reload.pass
                    } catch (e: Exception) {
                        plugin.logger.fail("Failed to reload configuration", e)
                        sender fail cmdMsg.unexpectedError
                    }
                }
                Command.SINGLE_SUCCESS
            }
        )
        .also { root -> commands.filter { it.exposeAsSubcommand }.forEach { root.then(it.subcommand(it.subcommandName)) } }

    private val cmdMsg get() = XaliChat.INSTANCE.messageConfig.data.commands
}
