package mc.xalitoria.chat.paper.command

import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.xalitoria.util.message.fail
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands.argument
import io.papermc.paper.command.brigadier.Commands.literal
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug
import mc.xalitoria.chat.paper.modal.command.XCommand
import org.bukkit.entity.Player

/** `/xview <id>` opens an inventory snapshot from an interactive chat token; it's the click target, not typed by hand. */
object ViewCommand : XCommand(XaliChat.INSTANCE) {
    override val description: String = "Interactive chat snapshot viewer"
    override val mainCommand = "xview"
    override val aliases: List<String> = []
    override val exposeAsSubcommand = false
    override fun builder(): LiteralArgumentBuilder<CommandSourceStack> = literal(mainCommand)
        .then(argument("id", StringArgumentType.word())
            .executor { sender ->
                if (sender !is Player) return@executor sender fail cmdMsg.playerCommandOnly
                val id = getArgument("id", String::class.java)
                val opened = plugin.interactive.view(sender, id)
                debug("{0} opened snapshot {1}: {2}", sender.name, id, if (opened) "ok" else "expired or unknown")
                if (!opened) sender fail cmdMsg.interactive.expired
            }
        )

    private val cmdMsg get() = XaliChat.INSTANCE.messageConfig.data.commands
}
