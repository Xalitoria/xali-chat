package mc.xalitoria.chat.paper.command

import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.xalitoria.util.message.fail
import com.xalitoria.util.message.pass
import com.xalitoria.util.message.send
import com.xalitoria.util.paper.SERVER_UUID
import com.xalitoria.util.paper.runOwned
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands.argument
import io.papermc.paper.command.brigadier.Commands.literal
import io.papermc.paper.threadedregions.scheduler.ScheduledTask
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug
import mc.xalitoria.chat.paper.data.constants.Permissions
import mc.xalitoria.chat.paper.external.VanishAPI
import mc.xalitoria.chat.paper.modal.command.XCommand
import mc.xalitoria.chat.paper.util.runGlobalRepeating
import org.bukkit.entity.Player
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Brigadier command (`/xspam`) scheduling or stopping repeating broadcast messages for staff. */
object SpamCommand : XCommand(XaliChat.INSTANCE) {
    override val description: String = "Repeating chat command"
    override val mainCommand = "xspam"
    override val aliases: List<String> = ["spam"]
    private val spammer: MutableSet<UUID> = ConcurrentHashMap.newKeySet()
    private val activeTasks = ConcurrentHashMap<UUID, ScheduledTask>()

    override fun builder(): LiteralArgumentBuilder<CommandSourceStack> = literal(mainCommand)
        .requires { it.sender.hasPermission(Permissions.SPAM) }
        .executor { sender ->
            if (!sender.hasPermission(Permissions.SPAM)) {
                debug("/xspam denied for {0}: missing xalichat.spam", sender.name)
                return@executor sender fail noPermission
            }
            sender send msg.usage("xspam")
        }
        .then(literal("stop")
            .executor { sender ->
                if (!sender.hasPermission(Permissions.SPAM)) return@executor sender fail noPermission
                val uuid = if (sender is Player) sender.uniqueId else SERVER_UUID
                spammer.remove(uuid)
                val canceled = activeTasks.remove(uuid)?.also { it.cancel() } != null
                debug("{0} stopped spam (task was running: {1})", sender.name, canceled)
                sender pass msg.stop
            }
        )
        .then(literal("say")
            .then(argument("repeat", IntegerArgumentType.integer(1, SPAM_MAX_REPEAT))
                .then(argument("message", StringArgumentType.greedyString())
                    .executor { sender ->
                        if (!sender.hasPermission(Permissions.SPAM)) return@executor sender fail noPermission
                        val uuid = if (sender is Player) sender.uniqueId else SERVER_UUID
                        val message = sanitizeSpamMessage(getArgument("message", String::class.java))
                            ?: return@executor sender fail msg.usage("xspam")
                        val repeat = getArgument("repeat", Int::class.java).coerceIn(1, SPAM_MAX_REPEAT)
                        debug("{0} started spam: {1} x \"{2}\"", sender.name, repeat, message)
                        playMassSay(plugin, uuid, message, repeat)
                    }
                )
            )
        )

    /** Cancels all active spam tasks (e.g., on plugin disable). */
    fun stopAll() {
        spammer.clear()
        val tasks = activeTasks.values.toList()
        activeTasks.clear()
        tasks.forEach { it.cancel() }
    }

    /** Replaces any spam task already running for [uuid] so `say` calls never stack timers. */
    fun playMassSay(plugin: XaliChat, uuid: UUID, message: String, repeat: Int): ScheduledTask? {
        val clean = sanitizeSpamMessage(message)
        val count = repeat.coerceIn(1, SPAM_MAX_REPEAT)
        if (clean == null || repeat <= 0) {
            debug("Spam for {0} ignored: invalid/command message or repeat <= 0", uuid)
            return null
        }
        var remaining = count
        val players = plugin.server.onlinePlayers.toMutableList()
        spammer.add(uuid)
        activeTasks.remove(uuid)?.cancel()

        // One player says it per tick. The count and the list belong to the task, which runs on one thread; a player
        // speaks on the thread that owns them, which on Folia is not that one.
        val task = plugin.runGlobalRepeating(1) { task ->
            if (uuid !in spammer || remaining <= 0) {
                activeTasks.remove(uuid, task)
                spammer.remove(uuid)
                task.cancel()
                return@runGlobalRepeating
            }
            if (players.isEmpty()) players.addAll(plugin.server.onlinePlayers)
            players.removeFirstOrNull()?.let {
                it.runOwned(plugin) { if (it.isOnline && !VanishAPI.isVanished(it)) it.chat(clean) }
            }
            if (--remaining <= 0) {
                activeTasks.remove(uuid, task)
                spammer.remove(uuid)
                debug("Spam for {0} finished", uuid)
                task.cancel()
            }
        }

        activeTasks[uuid] = task
        return task
    }

    private val cmdMsg get() = XaliChat.INSTANCE.messageConfig.data.commands
    private val msg get() = cmdMsg.spam
    private val noPermission get() = cmdMsg.noPermission
}

internal const val SPAM_MAX_REPEAT = 200

/** Rejects blank text, control characters, and leading-slash commands that `Player.chat` would execute. */
internal fun sanitizeSpamMessage(message: String): String? {
    if (message.isBlank() || message.any { it.isISOControl() }) return null
    if (message.trimStart().startsWith("/")) return null
    return message
}
