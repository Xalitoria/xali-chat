package mc.xalitoria.chat.paper.command

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.xalitoria.util.paper.hasAnyPermission
import com.xalitoria.util.paper.runOwned
import com.xalitoria.util.message.fail
import com.xalitoria.util.message.pass
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands.literal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug
import mc.xalitoria.chat.paper.concurrent.KeyedMutex
import mc.xalitoria.chat.paper.data.constants.Permissions
import mc.xalitoria.chat.paper.data.db.SettingCache
import mc.xalitoria.chat.paper.data.db.repository.SettingRepository
import mc.xalitoria.chat.paper.data.db.tables.Setting
import mc.xalitoria.chat.paper.modal.command.XCommand
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import java.util.UUID

/** `/xsilence <players|broadcasts|messages>` toggles the sender's own setting to hide global chat or broadcasts, or to turn private messages away. */
object SilenceCommand : XCommand(XaliChat.INSTANCE) {
    override val description: String = "Chat and broadcast silence settings"
    override val mainCommand = "xsilence"
    override val aliases: List<String> = ["silence"]
    private val locks = KeyedMutex<UUID>()

    override fun builder(): LiteralArgumentBuilder<CommandSourceStack> = literal(mainCommand)
        .requires { it.sender.hasAnyPermission(Permissions.SET_MUTE_PLAYERS, Permissions.SET_MUTE_BROADCASTS, Permissions.SET_MUTE_MESSAGES) }
        .executor { it fail msg.usage("xsilence") }
        .then(toggle("players", Setting.MUTE_PLAYERS, Permissions.SET_MUTE_PLAYERS))
        .then(toggle("broadcasts", Setting.MUTE_BROADCASTS, Permissions.SET_MUTE_BROADCASTS))
        .then(toggle("messages", Setting.MUTE_MESSAGES, Permissions.SET_MUTE_MESSAGES))

    private fun toggle(label: String, setting: Setting, permission: String) = literal(label)
        .requires { it.sender.hasPermission(permission) }
        .executor { toggle(it, label, setting, permission) }

    /** Flips [setting] for [sender], who needs [permission]; [label] only names it in the log. Also run by [MessageToggleCommand]. */
    fun toggle(sender: CommandSender, label: String, setting: Setting, permission: String) {
        if (sender !is Player) return sender fail playerCommandOnly
        if (!sender.hasPermission(permission)) {
            debug("/xsilence {0} denied for {1}: missing {2}", label, sender.name, permission)
            return sender fail noPermission
        }
        plugin.scope.launch(Dispatchers.IO) {
            try {
                locks.withLock(sender.uniqueId) {
                    val muted = !SettingCache.isEnabled(sender.uniqueId, setting)
                    val stored = if (muted) "true" else null
                    SettingRepository.set(sender.uniqueId, setting, stored)
                    SettingCache.set(sender.uniqueId, setting, stored)
                    debug("{0} set {1} to {2}", sender.name, setting, muted)
                    val state = when (setting) {
                        MUTE_PLAYERS -> msg.players
                        MUTE_BROADCASTS -> msg.broadcasts
                        MUTE_MESSAGES -> msg.messages
                    }
                    state.get(muted)?.takeIf { it.isNotBlank() }?.let { text ->
                        sender.runOwned(plugin) { sender pass text }
                    }
                }
            } catch (e: Exception) {
                plugin.logger.fail("Failed to toggle $label mute for ${sender.name}", e)
                sender.runOwned(plugin) { sender fail unexpectedError }
            }
        }
    }

    private val cmdMsg get() = XaliChat.INSTANCE.messageConfig.data.commands
    private val msg get() = cmdMsg.mute
    private val noPermission get() = cmdMsg.noPermission
    private val playerCommandOnly get() = cmdMsg.playerCommandOnly
    private val unexpectedError get() = cmdMsg.unexpectedError
}
