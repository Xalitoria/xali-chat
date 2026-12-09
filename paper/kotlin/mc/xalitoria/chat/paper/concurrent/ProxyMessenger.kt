package mc.xalitoria.chat.paper.concurrent

import com.xalitoria.chat.protocol.Message
import com.xalitoria.chat.protocol.Protocol
import com.xalitoria.chat.protocol.Reassembler
import com.xalitoria.chat.spy.SpyPriority
import com.xalitoria.util.bukkit.forwardingSecret
import com.xalitoria.util.bukkit.runOwned
import com.xalitoria.util.bukkit.runTask
import com.xalitoria.util.message.GCOMP
import com.xalitoria.util.message.send
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug
import mc.xalitoria.chat.paper.data.constants.Permissions
import mc.xalitoria.chat.paper.data.constants.Permissions.mayLink
import mc.xalitoria.chat.paper.data.db.IgnoreCache
import mc.xalitoria.chat.paper.data.db.SettingCache
import mc.xalitoria.chat.paper.data.db.tables.Setting
import mc.xalitoria.chat.paper.external.StaffHook
import mc.xalitoria.chat.paper.external.VanishAPI
import mc.xalitoria.chat.paper.util.PrivateMessageFormat
import mc.xalitoria.chat.paper.util.PrivateMessageGates
import mc.xalitoria.chat.paper.util.ProxyAnnouncements
import mc.xalitoria.chat.paper.util.ProxyPlayers
import mc.xalitoria.chat.paper.util.ReplyTracker
import mc.xalitoria.chat.paper.util.SpyNotifier
import mc.xalitoria.chat.paper.util.SpyPriorities
import mc.xalitoria.chat.paper.util.resolvePlaceholders
import net.xalitoria.staff.StaffChannel
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.bukkit.plugin.messaging.PluginMessageListener
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds

/** HMAC-signed Velocity plugin-messaging bridge for cross-server whispers, global announcements, player lists, and reloads. */
class ProxyMessenger(private val plugin: XaliChat) : PluginMessageListener {
    private val pending = ConcurrentHashMap<UUID, CompletableDeferred<Message.WhisperAck>>()
    private val announcing = ConcurrentHashMap<UUID, CompletableDeferred<Message.AnnounceAck>>()

    /** Whether a message left this server for the proxy, and why not when it did not. */
    enum class SendStatus { SENT, NO_SECRET, NO_CARRIER }

    /** How a `/xgannounce` went: [status] says whether it left this server (and why not), [ack] is the proxy's answer, null when it gave none in time. */
    class AnnounceOutcome(val status: SendStatus, val ack: Message.AnnounceAck?) {
        val sent: Boolean get() = status == SendStatus.SENT
    }

    /**
     * Velocity's forwarding secret from Paper's own `config/paper-global.yml` (`proxies.velocity`), which the proxy
     * reads from its `forwarding-secret-file` in velocity.toml: the one secret the two already share. Empty, so the
     * signed messages stay off, unless Velocity forwarding is enabled. Paper only reads it at startup, so this does too.
     */
    val secret: String = plugin.forwardingSecret { debug("Could not read the Velocity secret from paper-global.yml: {0}", it) }

    private val reassembler = Reassembler()

    override fun onPluginMessageReceived(
        channel: String,
        player: Player,
        message: ByteArray
    ) {
        if (channel != CHANNEL) return
        runCatching { handle(message) }.onFailure { debug("Ignored a malformed proxy message: {0}", it) }
    }

    /**
     * Anything a client can send to a plugin channel reaches here too, so the messages that change something
     * (global broadcasts and announcements, reload requests, the player list, whispers) are only acted on inside a
     * `SIGNED` frame whose HMAC checks out.
     */
    private fun handle(message: ByteArray) {
        if (secret.isBlank()) return
        val frame = reassembler.accept(message) ?: return
        when (val subchannel = Protocol.subchannel(frame)) {
            Protocol.SIGNED -> when (val opened = Protocol.open(secret, frame)) {
                is Message.Broadcast -> {
                    val component = GCOMP.deserialize(opened.json)
                    plugin.announcements.send(opened.bypassMute, console = false) { listOf(component) }
                    plugin.logger.info("Broadcast from the proxy")
                }
                is Message.Announce -> plugin.announcements.announce(opened.key, opened.uuid, opened.name, respectServers = true)
                is Message.AnnounceAck -> announcing.remove(opened.id)?.complete(opened)
                is Message.AnnouncementKeys -> ProxyAnnouncements.update(opened.keys)
                is Message.Players -> {
                    ProxyPlayers.update(opened)
                    debug("Proxy player list: {0} names, {1} hidden from someone here", opened.names.size, opened.hidden.size)
                }
                is Message.Reload -> {
                    plugin.logger.info("The proxy asked for a reload.")
                    // util's runTask: the global region on Folia, the main thread on Paper.
                    plugin.runTask {
                        runCatching { plugin.reload() }.onFailure { plugin.logger.log(java.util.logging.Level.WARNING, "The reload the proxy asked for failed", it) }
                    }
                }
                is Message.ProxyCommand -> plugin.commandLog.record(opened.uuid, opened.name, opened.command, qualify = false)
                is Message.Whisper -> receiveWhisper(opened)
                is Message.WhisperAck -> pending.remove(opened.id)?.complete(opened)
                is Message.PriorityReport -> debug("Ignored a priority report from the proxy: only servers send those")
                null -> debug("Ignored a proxy message with a missing or wrong signature")
            }
            else -> debug("Ignored proxy message {0}", subchannel)
        }
    }

    private fun carrier(): Player? =
        Bukkit.getOnlinePlayers().firstOrNull()

    /**
     * Sends a private message to a player on another server, through the proxy, and waits for how it went: delivered
     * (with the receiver's exact name), no such player online, or ignored by the receiver. Null when the proxy never
     * answered, or there was no secret or player to send it with.
     */
    suspend fun whisper(
        sender: CommandSender,
        to: String,
        text: String,
        timeoutMs: Long = 5000,
        bypassIgnore: Boolean = sender.hasPermission(Permissions.BYP_MSG_IGNORE),
        seesVanished: Boolean = VanishAPI.seesVanished(sender),
        priority: Int = SpyPriorities.of(sender, SpyPriority.Kind.SOCIAL),
        links: Boolean = sender.mayLink(Permissions.FORMAT_MESSAGE),
        bodyJson: String? = null,
    ): Message.WhisperAck? {
        if (!plugin.config.data.crossServerMessages) return null
        val player = sender as? Player
        val whisper = Message.Whisper(
            UUID.randomUUID(), sender.name, player?.uniqueId,
            bypassIgnore, seesVanished, priority, to, text, links, bodyJson,
        )
        val deferred = CompletableDeferred<Message.WhisperAck>()
        pending[whisper.id] = deferred
        if (!send(whisper)) {
            pending.remove(whisper.id)
            return null
        }
        val ack = withTimeoutOrNull(timeoutMs.milliseconds) { deferred.await() }
        if (ack == null) {
            debug("Whisper {0} to {1} timed out after {2}ms", whisper.id, to, timeoutMs)
            pending.remove(whisper.id)
        }
        return ack
    }

    /**
     * Asks the proxy to play [key] on every server its `servers` list names, and waits for its answer: played, no such
     * announcement in its master, or disabled. [known] is whether this server's own file holds the key, which is all the
     * proxy has to go on when it has no copy of it (Redis off).
     */
    suspend fun announce(key: String, uuid: UUID?, name: String?, known: Boolean, timeoutMs: Long = 5000): AnnounceOutcome {
        val message = Message.Announce(key, uuid, name, UUID.randomUUID(), known)
        val deferred = CompletableDeferred<Message.AnnounceAck>()
        announcing[message.id!!] = deferred
        val status = sendWithStatus(message)
        if (status != SendStatus.SENT) {
            announcing.remove(message.id)
            return AnnounceOutcome(status, null)
        }
        val ack = withTimeoutOrNull(timeoutMs.milliseconds) { deferred.await() }
        if (ack == null) {
            debug("Announce {0} timed out after {1}ms", message.id, timeoutMs)
            announcing.remove(message.id)
        }
        return AnnounceOutcome(SendStatus.SENT, ack)
    }

    /** A private message the proxy found one of this server's players for; says how it went, to be passed back. */
    private fun receiveWhisper(whisper: Message.Whisper) {
        val target = plugin.server.getPlayerExact(whisper.to)
        if (!plugin.config.data.crossServerMessages || target == null) {
            val ack = Message.WhisperAck(whisper.id, Message.WhisperAck.Status.NOT_FOUND, null)
            debug("Whisper {0} from {1} to {2}: {3}", whisper.id, whisper.from, whisper.to, ack.status)
            send(ack)
            return
        }
        // Hop to the target's owning Folia entity thread before touching VanishAPI, gates, or PlaceholderAPI.
        target.scheduler.run(plugin, {
            val localSender = whisper.fromUuid?.let(plugin.server::getPlayer)
            val hidden = if (!target.isOnline) true
            else if (localSender != null) !VanishAPI.canSee(localSender, target)
            else !whisper.seesVanished && VanishAPI.isVanished(target)
            val ack = when {
                hidden -> Message.WhisperAck(whisper.id, Message.WhisperAck.Status.NOT_FOUND, null)
                !whisper.bypassIgnore && whisper.fromUuid?.let { IgnoreCache.isIgnoring(target.uniqueId, it) } == true ->
                    Message.WhisperAck(whisper.id, Message.WhisperAck.Status.IGNORED, target.name)
                !whisper.bypassIgnore && SettingCache.isEnabled(target.uniqueId, Setting.MUTE_MESSAGES) ->
                    Message.WhisperAck(whisper.id, Message.WhisperAck.Status.DECLINED, target.name)
                !whisper.bypassIgnore && !PrivateMessageGates.allows(whisper.fromUuid, target) ->
                    Message.WhisperAck(whisper.id, Message.WhisperAck.Status.DECLINED, target.name)
                else -> {
                    val body = whisper.bodyJson?.let { json ->
                        runCatching { GCOMP.deserialize(json) }
                            .onFailure { debug("Could not parse rich whisper body from {0}: {1}", whisper.from, it) }
                            .getOrNull()
                    }
                    if (body != null) {
                        val rendered = PrivateMessageFormat.compose(body) { sentinel ->
                            plugin.messageConfig.data.commands.message.player.target(whisper.from, target.name, sentinel) {
                                it.resolvePlaceholders(null, target)
                            }
                        }
                        StaffHook.sendComponent(target, StaffChannel.SOCIAL_SPY, rendered)
                    } else {
                        StaffHook.send(target, StaffChannel.SOCIAL_SPY, plugin.messageConfig.data.commands.message.player.target(whisper.from, target.name, whisper.text) {
                            it.resolvePlaceholders(null, target)
                        }, whisper.links)
                    }
                    ReplyTracker.remember(target, whisper.from)
                    val priority = SpyPriorities.of(target, SpyPriority.Kind.SOCIAL)
                    SpyNotifier.notify(plugin, whisper.from, target.name, whisper.text, maxOf(whisper.priority, priority), body = body) { it.uniqueId == target.uniqueId }
                    Message.WhisperAck(whisper.id, Message.WhisperAck.Status.DELIVERED, target.name, priority)
                }
            }
            debug("Whisper {0} from {1} to {2}: {3}", whisper.id, whisper.from, whisper.to, ack.status)
            send(ack)
        }, {
            send(Message.WhisperAck(whisper.id, Message.WhisperAck.Status.NOT_FOUND, null))
        })
    }

    /**
     * Signs [message] with the Velocity [secret] and sends it to the proxy, as several frames when it is too big for
     * one plugin message. Returns [SendStatus.NO_SECRET] or [SendStatus.NO_CARRIER] without sending when unavailable.
     */
    fun sendWithStatus(message: Message): SendStatus {
        if (secret.isEmpty()) {
            debug("Proxy message {0} not sent: no Velocity secret in paper-global.yml", message::class.simpleName)
            return SendStatus.NO_SECRET
        }
        val carrier = carrier() ?: run {
            debug("Proxy message {0} not sent: no player to carry it", message::class.simpleName)
            return SendStatus.NO_CARRIER
        }
        val frames = Protocol.seal(secret, message)
        debug("Sending {0} to the proxy in {1} frames", message::class.simpleName, frames.size)
        carrier.runOwned(plugin) {
            if (carrier.isOnline) frames.forEach { carrier.sendPluginMessage(plugin, CHANNEL, it) }
        }
        return SendStatus.SENT
    }

    /**
     * Signs [message] with the Velocity [secret] and sends it to the proxy, as several frames when it is too big for
     * one plugin message. Returns false, sending nothing, when there is no secret or no player online to carry it.
     */
    fun send(message: Message): Boolean = sendWithStatus(message) == SendStatus.SENT

    companion object {
        const val CHANNEL = Protocol.CHANNEL
    }
}
