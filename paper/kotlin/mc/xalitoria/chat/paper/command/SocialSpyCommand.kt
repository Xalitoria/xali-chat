package mc.xalitoria.chat.paper.command

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.xalitoria.util.message.fail
import com.xalitoria.util.message.pass
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands.literal
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug
import mc.xalitoria.chat.paper.data.constants.Permissions
import mc.xalitoria.chat.paper.external.StaffHook
import mc.xalitoria.chat.paper.modal.command.XCommand
import mc.xalitoria.chat.paper.util.SpyPriorities
import mc.xalitoria.chat.paper.util.SpyState
import net.xalitoria.staff.StaffChannel
import org.bukkit.entity.Player

/** Brigadier command (`/xsocialspy`) toggling staff social-spy visibility for private messages. */
object SocialSpyCommand : XCommand(XaliChat.INSTANCE) {
    override val description: String = "Social spy toggle"
    override val mainCommand = "xsocialspy"
    override val aliases: List<String> = ["socialspy"]
    override fun builder(): LiteralArgumentBuilder<CommandSourceStack> = literal(mainCommand)
        .requires { it.sender.hasPermission(Permissions.CMD_ADMIN_SPY_SOCIAL) }
        .executor { sender ->
            if (!sender.hasPermission(Permissions.CMD_ADMIN_SPY_SOCIAL)) {
                debug("/xsocialspy denied for {0}: missing {1}", sender.name, Permissions.CMD_ADMIN_SPY_SOCIAL)
                return@executor sender fail noPermission
            }
            if (sender !is Player) return@executor sender fail playerCommandOnly
            val enabled = SpyState.toggleSocialSpy(sender.uniqueId)
            StaffHook.setEnabled(sender, StaffChannel.SOCIAL_SPY, enabled)
            SpyPriorities.report(plugin, sender)
            debug("{0} toggled socialspy: {1}", sender.name, enabled)
            msg.toggle.get(enabled)?.takeIf { it.isNotBlank() }?.let { sender pass it }
        }

    private val cmdMsg get() = XaliChat.INSTANCE.messageConfig.data.commands
    private val msg get() = cmdMsg.socialSpy
    private val noPermission get() = cmdMsg.noPermission
    private val playerCommandOnly get() = cmdMsg.playerCommandOnly
}
