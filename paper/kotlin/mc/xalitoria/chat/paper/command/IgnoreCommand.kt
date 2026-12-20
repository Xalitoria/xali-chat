package mc.xalitoria.chat.paper.command

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.xalitoria.util.paper.nameOrId
import com.xalitoria.util.paper.runOwned
import com.xalitoria.util.message.fail
import com.xalitoria.util.message.pass
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands.argument
import io.papermc.paper.command.brigadier.Commands.literal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug
import mc.xalitoria.chat.paper.command.argument.KnownPlayerArgument
import mc.xalitoria.chat.paper.concurrent.KeyedMutex
import mc.xalitoria.chat.paper.data.constants.Permissions
import mc.xalitoria.chat.paper.data.db.IgnoreCache
import mc.xalitoria.chat.paper.data.db.repository.IgnoreRepository
import mc.xalitoria.chat.paper.modal.command.XCommand
import org.bukkit.OfflinePlayer
import org.bukkit.entity.Player
import java.util.UUID

/**
 * Self-toggle: the executing player ignores/un-ignores the target. Not an admin action — that's
 * `SilenceCommand`'s domain.
 */
object IgnoreCommand : XCommand(XaliChat.INSTANCE) {
    override val description: String = "Ignore players command"
    override val mainCommand = "xignore"
    override val aliases: List<String> = ["ignore"]

    // Serializes toggles per owner, so two overlapping `/xignore` invocations for the same owner
    // (against different targets) can't race each other's check-then-act DB write + cache update.
    private val locks = KeyedMutex<UUID>()

    override fun builder(): LiteralArgumentBuilder<CommandSourceStack> = literal(mainCommand)
        .requires { it.sender.hasPermission(Permissions.IGNORE) }
        .executor { it fail msg.usage("xignore") }
        .then(argument("target", KnownPlayerArgument(plugin.server) { msg.targetInvalid(it) })
            .executor { sender ->
                if (!sender.hasPermission(Permissions.IGNORE)) {
                    debug("/xignore denied for {0}: missing {1}", sender.name, Permissions.IGNORE)
                    return@executor sender fail noPermission
                }
                if (sender !is Player) return@executor sender fail playerCommandOnly
                val target = getArgument("target", OfflinePlayer::class.java)
                if (target.uniqueId == sender.uniqueId) return@executor sender fail msg.self
                // Staff with the bypass permission can't be ignored; an existing entry can still be removed.
                if (target.player?.hasPermission(Permissions.BYP_MSG_IGNORE) == true && !IgnoreCache.isIgnoring(sender.uniqueId, target.uniqueId)) {
                    debug("{0} tried to ignore {1}, who has {2}", sender.name, target.nameOrId, Permissions.BYP_MSG_IGNORE)
                    return@executor sender fail msg.exempt(target.nameOrId)
                }

                plugin.scope.launch(Dispatchers.IO) {
                    try {
                        val nowIgnoring = locks.withLock(sender.uniqueId) {
                            val toggled = IgnoreRepository.toggle(sender.uniqueId, target.uniqueId)
                            IgnoreCache.set(sender.uniqueId, target.uniqueId, toggled)
                            toggled
                        }
                        debug("{0} {1} {2}", sender.name, if (nowIgnoring) "now ignores" else "no longer ignores", target.nameOrId)
                        sender.runOwned(plugin) {
                            sender pass if (nowIgnoring) msg.added(target.nameOrId) else msg.removed(target.nameOrId)
                        }
                    } catch (e: Exception) {
                        plugin.logger.fail("Failed to toggle ignore for ${sender.name} -> ${target.nameOrId}", e)
                        sender.runOwned(plugin) { sender fail unexpectedError }
                    }
                }
            }
        )

    private val cmdMsg get() = XaliChat.INSTANCE.messageConfig.data.commands
    private val msg get() = cmdMsg.ignore
    private val noPermission get() = cmdMsg.noPermission
    private val playerCommandOnly get() = cmdMsg.playerCommandOnly
    private val unexpectedError get() = cmdMsg.unexpectedError
}
