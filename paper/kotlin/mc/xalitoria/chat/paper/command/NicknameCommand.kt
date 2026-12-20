package mc.xalitoria.chat.paper.command

import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.xalitoria.util.paper.findKnownPlayer
import com.xalitoria.util.paper.hasAnyPermission
import com.xalitoria.util.paper.nameOrId
import com.xalitoria.util.paper.runOwned
import com.xalitoria.util.paper.runOwnedLater
import com.xalitoria.util.paper.suggestMatching
import com.xalitoria.util.message.PLAIN
import com.xalitoria.util.message.fail
import com.xalitoria.util.message.pass
import com.xalitoria.util.message.toComponent
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands.argument
import io.papermc.paper.command.brigadier.Commands.literal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug
import mc.xalitoria.chat.paper.data.NicknameBackend.WriteResult
import mc.xalitoria.chat.paper.data.NicknameFormatting
import mc.xalitoria.chat.paper.data.NicknameStore
import mc.xalitoria.chat.paper.data.constants.Permissions
import mc.xalitoria.chat.paper.data.constants.Permissions.stripColors
import mc.xalitoria.chat.paper.modal.command.XCommand
import mc.xalitoria.chat.paper.util.visiblePlayerNames
import net.kyori.adventure.text.Component
import org.bukkit.entity.Player

/**
 * `/nickname <nickname|reset|off>` sets or clears your own; `/nickname <player|uuid> <nickname|reset|off>` sets or
 * clears another player's, offline included. Formatting the sender lacks permission for is stripped; no spaces.
 */
object NicknameCommand : XCommand(XaliChat.INSTANCE) {
    override val description: String = "Nickname command"
    override val mainCommand = "xnickname"
    override val aliases: List<String> = ["nickname", "nick"]
    private const val MAX_STORED_LENGTH = 64

    // One lock for every nickname write: the uniqueness check and the save must not interleave.
    private val lock = Mutex()

    override fun builder(): LiteralArgumentBuilder<CommandSourceStack> = literal(mainCommand)
        .requires { it.sender.hasAnyPermission(Permissions.NICKNAME, Permissions.NICKNAME_OTHERS) }
        .executor { it fail msg.usage("nickname") }
        .then(argument("args", StringArgumentType.greedyString())
            .suggests { ctx, builder ->
                // First word can be a target or reset/off; after one space, suggest reset/off for the target's nickname.
                val space = builder.remaining.indexOf(' ')
                if (space < 0) builder.suggestMatching(plugin.server.visiblePlayerNames(ctx.source.sender) + NicknameFormatting.RESET_KEYWORDS)
                else if (' ' !in builder.remaining.substring(space + 1)) builder.createOffset(builder.start + space + 1).suggestMatching(NicknameFormatting.RESET_KEYWORDS)
                else builder.buildFuture()
            }
            .executor { sender ->
                if (!plugin.config.data.nickname.enable) return@executor sender fail msg.disabled
                val words = getArgument("args", String::class.java).trim().split(Regex("\\s+"), limit = 2)
                val input = words.last()
                val targetInput = words.first().takeIf { words.size > 1 }
                val target = if (targetInput == null) {
                    sender as? Player ?: return@executor sender fail cmdMsg.playerCommandOnly
                } else {
                    plugin.server.findKnownPlayer(targetInput) ?: return@executor sender fail msg.targetInvalid(targetInput)
                }

                val isSelf = sender is Player && sender.uniqueId == target.uniqueId
                if (!sender.hasPermission(if (isSelf) Permissions.NICKNAME else Permissions.NICKNAME_OTHERS)) {
                    debug("/nickname denied for {0} (self={1})", sender.name, isSelf)
                    return@executor sender fail cmdMsg.noPermission
                }

                if (NicknameFormatting.isResetKeyword(input)) {
                    plugin.scope.launch(Dispatchers.IO) {
                        try {
                            val backend = NicknameStore.active(plugin)
                            val result = lock.withLock { backend.clear(sender, target) }
                            debug("{0} reset the nickname of {1} via {2}: {3}", sender.name, target.nameOrId, backend.name, result)
                            if (result is WriteResult.Saved && !backend.managesDisplayName) plugin.server.getPlayer(target.uniqueId)?.applyNickname(result.applied)
                            sender.runOwned(plugin) {
                                when (result) {
                                    is WriteResult.Saved -> sender pass if (isSelf) msg.reset else msg.resetOther(target.nameOrId)
                                    Cancelled -> sender fail msg.canceled
                                    UnknownTarget -> sender fail msg.targetInvalid(target.nameOrId)
                                }
                            }
                        } catch (e: Exception) {
                            plugin.logger.fail("Failed to reset nickname for ${target.nameOrId}", e)
                            sender.runOwned(plugin) { sender fail cmdMsg.unexpectedError }
                        }
                    }
                    return@executor
                }

                val nickname = input.stripColors(sender, if (isSelf) Permissions.FORMAT_NICKNAME else Permissions.FORMAT_NICKNAME_OTHERS)
                val plain = NicknameFormatting.plain(nickname)
                val maxLength = plugin.config.data.nickname.maxLength.coerceIn(1, MAX_STORED_LENGTH)
                when {
                    plain.isBlank() || nickname.any(Char::isWhitespace) -> {
                        debug("Nickname '{0}' from {1} rejected: blank or contains whitespace", input, sender.name)
                        return@executor sender fail msg.invalid
                    }
                    plain.length > maxLength -> {
                        debug("Nickname '{0}' from {1} rejected: {2} > {3} characters", plain, sender.name, plain.length, maxLength)
                        return@executor sender fail msg.tooLong(maxLength)
                    }
                }

                val unique = plugin.config.data.nickname.unique
                if (unique && plugin.server.findKnownPlayer(plain)?.let { it.uniqueId != target.uniqueId } == true) {
                    debug("Nickname '{0}' from {1} rejected: it is another player's name", plain, sender.name)
                    return@executor sender fail msg.taken
                }

                plugin.scope.launch(Dispatchers.IO) {
                    try {
                        val backend = NicknameStore.active(plugin)
                        val result = lock.withLock {
                            if (unique && backend.isTaken(plain.lowercase(), target.uniqueId)) null
                            else backend.set(sender, target, nickname, plain.lowercase())
                        }
                        debug("{0} set the nickname of {1} to '{2}' via {3}: {4}", sender.name, target.nameOrId, nickname, backend.name, result ?: "taken")
                        if (result is WriteResult.Saved && !backend.managesDisplayName) plugin.server.getPlayer(target.uniqueId)?.applyNickname(result.applied)
                        sender.runOwned(plugin) {
                            when (result) {
                                null -> sender fail msg.taken
                                is WriteResult.Saved -> {
                                    val shown = result.applied ?: nickname
                                    sender pass if (isSelf) msg.set(shown) else msg.setOther(target.nameOrId, shown)
                                }
                                Cancelled -> sender fail msg.canceled
                                UnknownTarget -> sender fail msg.targetInvalid(target.nameOrId)
                            }
                        }
                    } catch (e: Exception) {
                        plugin.logger.fail("Failed to set nickname for ${target.nameOrId}", e)
                        sender.runOwned(plugin) { sender fail cmdMsg.unexpectedError }
                    }
                }
            }
        )

    private val cmdMsg get() = XaliChat.INSTANCE.messageConfig.data.commands
    private val msg get() = cmdMsg.nickname

    /**
     * [nickname] was already stripped for whoever set it, so it is shown as stored. Applied on the thread that owns
     * the player (their region on Folia), so it may be called from any thread.
     */
    fun Player.applyNickname(nickname: String?) {
        val plugin = XaliChat.INSTANCE
        val component = nickname?.toComponent()
        runOwned(plugin) {
            if (!isOnline) return@runOwned
            displayName(component)
            // Another plugin that owns the display name (chat, tab or essentials-style) can write it back; say so in the debug log.
            runOwnedLater(plugin, 2) {
                if (isOnline && displayName() != (component ?: Component.text(name)))
                    debug("The display name of {0} was changed by another plugin to '{1}'", name, PLAIN.serialize(displayName()))
            }
        }
    }
}
