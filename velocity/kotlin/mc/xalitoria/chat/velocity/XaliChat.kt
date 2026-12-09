package mc.xalitoria.chat.velocity

import com.velocitypowered.api.event.PostOrder
import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.command.CommandExecuteEvent
import com.velocitypowered.api.proxy.Player
import com.velocitypowered.api.event.connection.DisconnectEvent
import com.velocitypowered.api.event.connection.PluginMessageEvent
import com.velocitypowered.api.event.player.ServerPostConnectEvent
import com.velocitypowered.api.event.player.ServerPreConnectEvent
import com.velocitypowered.api.proxy.ProxyServer
import com.velocitypowered.api.proxy.ServerConnection
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier
import com.velocitypowered.api.proxy.server.RegisteredServer
import com.velocitypowered.api.scheduler.ScheduledTask
import com.xalitoria.chat.announce.Announcement
import com.xalitoria.chat.announce.AnnouncementStore
import com.xalitoria.chat.announce.AnnouncementSync
import com.xalitoria.chat.announce.serverMatches
import com.xalitoria.chat.logs.LogChanges
import com.xalitoria.chat.logs.LogPings
import com.xalitoria.chat.protocol.Entry
import com.xalitoria.chat.protocol.Message
import com.xalitoria.chat.protocol.Message.*
import com.xalitoria.chat.protocol.Protocol
import com.xalitoria.chat.protocol.Reassembler
import com.xalitoria.chat.spy.SpyPriority
import org.slf4j.Logger
import java.nio.file.ClosedWatchServiceException
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardWatchEventKinds.ENTRY_CREATE
import java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY
import java.nio.file.WatchService
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.jvm.optionals.getOrElse

/**
 * The proxy end of XaliChat's messaging.
 *
 * It holds the master announcements: `plugins/xalichat/announcements.yml`, shared with the servers through Redis (see
 * [AnnouncementSync]) when `redis` is on in its config.yml; saving the file offers what changed to Redis, and what
 * Redis holds that is newer is written into the file. A broadcast or announcement is passed to every server, the sender
 * included. A private message goes to the server its receiver is on, and how it went comes back to the server it was
 * sent from. The names of everyone on the proxy, less the vanished players each viewer can't see (PremiumVanish), go
 * to the servers for tab completion whenever someone joins, leaves or vanishes, a moment after the last of a burst.
 *
 * Messages are signed with the forwarding secret from velocity.toml and anything else is dropped.
 *
 * `/xalichatv reload` reads the configuration and the master file again and reconnects to Redis; `/xalichatv greload`
 * does that and asks every server to reload too (see [ReloadCommand]).
 */
class XaliChat(
    private val proxy: ProxyServer,
    private val logger: Logger,
    private val dataDirectory: Path,
    /** The loader Velocity knows as the plugin, which listeners are registered with. */
    private val plugin: Any,
) : Runnable, AutoCloseable {
    private val channel = MinecraftChannelIdentifier.from(Protocol.CHANNEL)

    /** One per server: a chunked transfer's id only means something to the server that made it. */
    private val reassemblers = ConcurrentHashMap<String, Reassembler>()

    /** Whispers still waiting on the receiving server's answer, by id, with the server that sent each. */
    private val whispers = ConcurrentHashMap<UUID, RegisteredServer>()

    private lateinit var store: AnnouncementStore

    @Volatile
    private var sync: AnnouncementSync? = null

    private var config = ProxyConfig()

    /**
     * What the server each connected player is on says their command and social [com.xalitoria.chat.spy.SpyPriority] are (in that order): the proxy has no operators and not the server's permissions. Forgotten when they
     * leave or move on, and a player not in it has none, which is what keeps the command and private message history from a staff member the server never vouched for.
     */
    private val priorities = ConcurrentHashMap<UUID, Pair<Int, Int>>()

    /** Players whose current Paper server reported them as vanished (via Bukkit `"vanished"` metadata or a local vanish plugin). */
    private val serverVanished = ConcurrentHashMap.newKeySet<UUID>()

    /** The servers' log database, while the log page is on. */
    @Volatile
    private var logs: LogDatabase? = null

    /** What tells the log page that a server wrote to the logs; see [LogPings]. */
    private val logChanges = LogChanges()
    private var pings: LogPings? = null
    private var planHooked = false
    private var planPage: PlanPage? = null

    /** PremiumVanish, when it is on the proxy. */
    private var vanish: Vanish? = null

    /** The player list waiting out its debounce. */
    private val listTask = AtomicReference<ScheduledTask?>()

    @Volatile
    private var watchService: WatchService? = null

    /**
     * The forwarding secret, found the way Velocity finds it: `VELOCITY_FORWARDING_SECRET`, else the file named by
     * `forwarding-secret-file` in velocity.toml (`forwarding.secret` when unset). The API doesn't expose it. Empty,
     * so every message is dropped, when it can't be read.
     */
    private var secret: String? = null

    /** Reads the forwarding secret again, if it hasn't been read: a variable or the file velocity.toml names. */
    private fun findSecret() {
        val root = dataDirectory.toAbsolutePath().parent.parent // plugins/<id> sits under the folder holding velocity.toml
        if (secret == null) secret = runCatching { System.getenv("VELOCITY_FORWARDING_SECRET") }.getOrNull()
        if (secret == null) secret = try {
            val file = secretFileRegex
                .find(root.resolve("velocity.toml").readText())
                ?.groupValues?.getOrNull(1)
                ?: "forwarding.secret"
            root.resolve(file).readText().takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            logger.error("Could not read the forwarding secret", e)
            null
        }
        if (secret == null) logger.error("Could not read the forwarding secret, so no message will be relayed")
    }

    /** Opens the connection to Redis from the settings as they are now, after closing the one there is. */
    private fun connect() {
        sync?.close()
        if (config.redis.enable) {
            // Connecting offers everything the master holds, so its first copy reaches Redis whenever that is up.
            sync = AnnouncementSync(config.redis, store, { null }, ::applyShared, SyncLog()).also { it.start() }
        } else {
            sync = null
            logger.info("Redis is off, so announcements are not shared; each server keeps its own announcements.yml")
        }
    }

    /**
     * Opens the servers' log database and puts the log page on Plan, when Plan is on this proxy and `plan.page` is on;
     * after closing what a reload finds there. A database that can't be reached leaves the page off, with the reason in the log.
     */
    private fun connectLogs() {
        pings?.close()
        pings = null
        unregisterHistory()
        logs?.close()
        logs = null
        val page = config.plan.page && proxy.pluginManager.isLoaded("plan")
        val history = config.staff.history && proxy.pluginManager.isLoaded("xalistaff")
        if (!page && !history) return
        try {
            logs = LogDatabase.connect(config.database, dataDirectory)
        } catch (e: Throwable) {
            val why = generateSequence<Throwable>(e) { it.cause }.last().message ?: e.javaClass.simpleName
            logger.warn("The log is wanted by {}, but its database can't be reached ({}), so it is off: check `database` in config.yml", listOfNotNull("the log page".takeIf { page }, "XaliStaff's history".takeIf { history }).joinToString(" and "), why)
            return
        }
        if (history) registerHistory()
        if (!page) return
        pings = LogPings(config.redis, config.logPings, "proxy", logChanges, SyncLog()).also { it.start() }
        if (planHooked) return
        try {
            val version = proxy.pluginManager.fromInstance(plugin).flatMap { it.description.version }.orElse("")
            val page = PlanPage(logger, { logs != null && config.plan.page }, { config.plan.messages }, logChanges, { debug("{}", it) }, version)
            planHooked = page.hook()
            planPage = page
        } catch (e: NoClassDefFoundError) {
            logger.warn("Plan is loaded but its API couldn't be used, so the log page is off", e)
        }
    }

    /** Offers the log to XaliStaff's search of the past, which XaliStaff reaches only through this (it may be absent or too old to have the API). */
    private fun registerHistory() {
        try {
            ChatHistory.Hook.register(ChatHistory({ config.staff.messages }, viewerPriority = { id, kind -> priorities[id]?.let { if (kind == SpyPriority.Kind.COMMAND) it.first else it.second } ?: SpyPriority.NONE }))
            logger.info("XaliStaff found: staff can search the chat and command log from the mod")
        } catch (e: Throwable) {
            logger.warn("XaliStaff is loaded but its history API couldn't be used, so staff can't search the log from the mod", e)
        }
    }

    private fun unregisterHistory() {
        try {
            ChatHistory.Hook.unregister()
        } catch (_: Throwable) {
            // XaliStaff is gone, and with it the registry.
        }
    }

    override fun run() {
        findSecret()

        // What a first start has to put in the plugin's folder, so there is something to edit.
        dataDirectory.createDirectories()
        config = try {
            ProxyConfig.load(dataDirectory.resolve("config.yml"))
        } catch (e: Exception) {
            logger.error("Could not read config.yml; using the defaults", e)
            ProxyConfig()
        }
        val file = dataDirectory.resolve("announcements.yml")
        store = AnnouncementStore(file, dataDirectory.resolve("announcements.state.json"))
        // Only when nothing has ever been held: with a history, a missing file reads as every key deleted.
        if (!file.exists() && !store.hasHistory()) {
            XaliChat::class.java.getResourceAsStream("/announcements.yml")?.use { Files.copy(it, file) }
        }
        rescan()
        connect()
        connectLogs()
        watch(file)

        proxy.channelRegistrar.register(channel)
        proxy.eventManager.register(plugin, this)
        proxy.commandManager.register(proxy.commandManager.metaBuilder(ReloadCommand.LABEL).plugin(plugin).build(), ReloadCommand(this))
        if (proxy.pluginManager.isLoaded("premiumvanish")) try {
            vanish = Vanish(::refreshPlayers).also { proxy.eventManager.register(plugin, it) }
            logger.info("PremiumVanish found: vanished players are left out of tab completion for those who can't see them")
        } catch (e: Throwable) {
            logger.warn("PremiumVanish is loaded but its API couldn't be used, so vanished players are not filtered", e)
        }
        logger.info("XaliChat relay ready on {} with {} announcements", Protocol.CHANNEL, store.announcements.size)
    }

    override fun close() {
        runCatching { watchService?.close() }
        watchService = null
        listTask.getAndSet(null)?.cancel()
        sync?.close()
        pings?.close()
        unregisterHistory()
        try { planPage?.unhook() } catch (e: NoClassDefFoundError) { /* Plan is gone */ }
        logs?.close()
    }

    /**
     * `/xalichatv reload`: reads `config.yml` and the master `announcements.yml` again, and reconnects to Redis with the
     * settings as they are now, which offers what was saved and pulls what is newer. A `config.yml` that doesn't parse
     * is logged and the settings stay as they were. Returns whether the configuration was read.
     */
    fun reload(): Boolean {
        val read = try {
            config = ProxyConfig.load(dataDirectory.resolve("config.yml"))
            true
        } catch (e: Exception) {
            logger.error("Could not read config.yml; keeping the settings as they were", e)
            false
        }
        if (secret == null) findSecret()
        rescan()
        connect()
        connectLogs()
        refreshPlayers()
        sendKeys()
        logger.info("Reloaded the proxy's XaliChat")
        return read
    }

    /** What [reloadAll] did: the servers that were sent the request, and those that weren't (nobody on them to carry it, or no secret). */
    class Reached(val asked: List<String>, val missed: List<String>)

    /**
     * `/xalichatv greload`: [reload]s here and asks every server to reload as well, as `/xalichat reload` does on it.
     * A plugin message needs a player on the server to travel with, so a server with nobody on is in [Reached.missed].
     */
    fun reloadAll(): Reached {
        reload()
        val frames = seal(Reload())
        val asked = ArrayList<String>()
        val missed = ArrayList<String>()
        proxy.allServers.sortedBy { it.serverInfo.name }.forEach { server ->
            (if (frames != null && deliverFrames(server, frames)) asked else missed) += server.serverInfo.name
        }
        logger.info("Asked {} of {} servers to reload{}", asked.size, asked.size + missed.size, if (missed.isEmpty()) "" else "; nobody on " + missed.joinToString(", "))
        return Reached(asked, missed)
    }

    /** Whether the relay has a secret to sign what it sends with. */
    val canSign: Boolean get() = !secret.isNullOrEmpty()

    @Subscribe
    fun onServerPostConnect(event: ServerPostConnectEvent) {
        refreshPlayers()
        // When a server goes from 0 -> 1 player, push current announcement keys to it once.
        val server = event.player.currentServer.orElse(null)?.server
        if (server != null && server.playersConnected.size <= 1) {
            sendKeysTo(server)
        }
    }

    @Subscribe
    fun onDisconnect(event: DisconnectEvent) {
        priorities.remove(event.player.uniqueId)
        serverVanished.remove(event.player.uniqueId)
        refreshPlayers()
    }

    /** What a server said of a player is about that server: the next one has to say its own. */
    @Subscribe
    fun onServerPreConnect(event: ServerPreConnectEvent) {
        priorities.remove(event.player.uniqueId)
        if (serverVanished.remove(event.player.uniqueId)) refreshPlayers()
    }

    /**
     * A command the proxy handles itself (`/server`, `/glist`, a plugin's) never reaches the server the player is on, so
     * that server is told, and logs it with its own. Commands the proxy passes on are logged there as they run.
     */
    @Subscribe(order = PostOrder.LAST)
    fun onCommand(event: CommandExecuteEvent) {
        val player = event.commandSource as? Player ?: return
        val result = event.result
        if (!result.isAllowed || result.isForwardToServer) return
        val command = (result.command.orElse(null) ?: event.command).trim()
        val label = command.substringBefore(' ')
        if (label.isEmpty() || !proxy.commandManager.hasCommand(label)) return
        val server = player.currentServer.orElse(null)?.server ?: return
        val logged = if (':' in label) command else "${namespace(label)}:$command"
        deliver(server, ProxyCommand(player.uniqueId, player.username, logged))
    }

    /** The id of the plugin that registered [label], as in `essentials:gmc`; the commands Velocity has itself (`server`, `glist`) are `velocity`. */
    private fun namespace(label: String): String {
        val owner = proxy.commandManager.getCommandMeta(label)?.plugin ?: return "velocity"
        return proxy.pluginManager.fromInstance(owner).map { it.description.id }.orElse("velocity")
    }

    @Subscribe
    fun onPluginMessage(event: PluginMessageEvent) {
        if (event.identifier != channel) return

        // A client can send on any channel, and these frames would be taken as the proxy's own by the server behind
        // it, so nothing a player sends here goes anywhere. The secret would stop a forgery anyway; this saves the trip.
        val source = event.source as? ServerConnection
        if (source == null) {
            event.result = PluginMessageEvent.ForwardResult.handled()
            return
        }
        // Anything else on the channel isn't ours.
        if (Protocol.subchannel(event.data) !in listOf(Protocol.SIGNED, Protocol.CHUNK)) return
        event.result = PluginMessageEvent.ForwardResult.handled()

        val origin = source.server
        val frame = reassemblers.getOrPut(origin.serverInfo.name) { Reassembler() }.accept(event.data) ?: return
        when (val message = Protocol.open(secret, frame)) {
            is Broadcast -> {
                val frames = seal(message)
                val reached = if (frames == null) 0 else proxy.allServers.count { deliverFrames(it, frames) }
                // Who it came from and how far it went, not the text.
                logger.info("Broadcast from {}", origin.serverInfo.name)
                debug("Relayed Broadcast from {} to {} of {} servers", origin.serverInfo.name, reached, proxy.allServers.size)
            }
            is Announce -> announce(origin, message)
            is Whisper -> whisper(origin, message)
            is WhisperAck -> whispers.remove(message.id)?.let { deliver(it, message) }
            is PriorityReport -> {
                // Only the server the player is on may say what they may read or whether they are vanished; a message about anyone else, or about someone who has since left, is dropped.
                val on = proxy.getPlayer(message.uuid).flatMap { it.currentServer }.map { it.serverInfo.name }.orElse(null)
                if (on == origin.serverInfo.name) {
                    priorities[message.uuid] = message.command to message.social
                    val changed = if (message.vanished) serverVanished.add(message.uuid) else serverVanished.remove(message.uuid)
                    if (changed) refreshPlayers()
                } else logger.warn("Dropped a priority report from {}: the player is not on that server", origin.serverInfo.name)
            }
            is AnnounceAck -> logger.warn("Dropped an AnnounceAck from {}: only the proxy sends those", origin.serverInfo.name)
            is AnnouncementKeys -> logger.warn("Dropped an AnnouncementKeys from {}: only the proxy sends those", origin.serverInfo.name)
            is Players -> logger.warn("Dropped a Players from {}: only the proxy sends those", origin.serverInfo.name)
            is ProxyCommand -> logger.warn("Dropped a ProxyCommand from {}: only the proxy sends those", origin.serverInfo.name)
            is Reload -> logger.warn("Dropped a Reload from {}: only the proxy sends those", origin.serverInfo.name)
            null -> logger.warn("Dropped a message from {} with a missing or wrong signature", origin.serverInfo.name)
        }
    }

    /**
     * Finds the player a private message is for, by exact name and then by the start of one, and passes it to the
     * server they are on. The answer comes back from that server, and is passed on to [origin]; when nobody is
     * found, the answer is given here.
     */
    private fun whisper(origin: RegisteredServer, message: Whisper) {
        val viewer = message.fromUuid?.let { proxy.getPlayer(it).orElse(null) } ?: proxy.getPlayer(message.from).orElse(null)
        if (message.fromUuid != null) {
            val viewerServer = viewer?.currentServer?.map { it.server }?.orElse(null)
            if (viewerServer != origin) {
                logger.warn("Dropped a whisper from {}: sender {} is not on that server", origin.serverInfo.name, message.from)
                return
            }
        }
        val target = proxy.getPlayer(message.to).orElse(null)
            ?: proxy.allPlayers.filter { it.username.startsWith(message.to, ignoreCase = true) }.minByOrNull { it.username.length }
        val server = target?.currentServer?.orElse(null)?.server
        // PremiumVanish, when it is here, knows what the sender may see (levels included), so its answer is final;
        // otherwise the receiving server checks the sender's flag.
        val pv = vanish
        val pvInvisible = pv != null && target != null && try {
            target.uniqueId in pv.invisible()
        } catch (_: Throwable) {
            true
        }
        val judged = pvInvisible && viewer != null
        val hidden = when {
            pvInvisible && viewer == null -> !message.seesVanished
            judged -> try { !pv!!.canSee(viewer!!, target!!) } catch (_: Throwable) { true }
            else -> target != null && target.uniqueId in serverVanished && !message.seesVanished
        }
        if (target == null || server == null || hidden || !participates(origin) || !participates(server)) {
            deliver(origin, WhisperAck(message.id, WhisperAck.Status.NOT_FOUND, null))
            return
        }
        whispers[message.id] = origin
        // The id means nothing once the answer is late, and a server that never answers shouldn't pile these up.
        proxy.scheduler.buildTask(plugin, Runnable { whispers.remove(message.id) }).delay(30, TimeUnit.SECONDS).schedule()
        deliver(server, Whisper(message.id, message.from, message.fromUuid, message.bypassIgnore, message.seesVanished || judged, message.priority, target.username, message.text, message.links, message.bodyJson))
    }

    /** Takes what Redis holds that is newer than the master file and writes it into the file; see [AnnouncementStore.write]. */
    private fun applyShared(entries: List<Entry>) {
        synchronized(store) {
            // The file first, so that an edit not picked up yet isn't written over (it goes to Redis as usual). One that
            // doesn't parse is left alone and the update dropped, to be read again with the next sync.
            if (!rescan()) return logger.warn("Dropped an update from Redis: announcements.yml doesn't parse")
            // Anything saved here goes first, so that it isn't compared with what Redis sent on another clock.
            sync?.flush()
            val taken = entries.filter { store.apply(it) }
            if (taken.isEmpty()) return debug("Redis sent {} announcements, none newer than the master file", entries.size)
            // Always, whatever debug says: this changes the master file.
            if (store.write()) logger.info("Synced announcements.yml from Redis: {}", AnnouncementSync.summarize(taken))
            else debug("announcements.yml can't be written as it is, so the update from Redis waits")
            sendKeys()
        }
    }

    /** Re-reads the master file; false, with the reason logged, when it doesn't parse. */
    private fun rescan(): Boolean = try {
        synchronized(store) { store.scan() }
        true
    } catch (e: Exception) {
        logger.error("The master announcements.yml is not valid YAML, so nothing is synced and it is left as it was; the last working version is in announcements.yml.bak", e)
        false
    }

    /** Signs and frames [message] once so broadcasts can be delivered to many servers without re-signing per server. */
    private fun seal(message: Message): List<ByteArray>? = secret?.let { Protocol.seal(it, message) }

    private fun deliverFrames(target: RegisteredServer, frames: List<ByteArray>): Boolean =
        frames.all { target.sendPluginMessage(channel, it) }

    /** Sends [message] to [target]; false when it can't be signed or nobody is on [target] to carry it. */
    private fun deliver(target: RegisteredServer, message: Message): Boolean {
        val frames = seal(message) ?: return false
        return deliverFrames(target, frames)
    }

    /**
     * `/xgannounce`: the master decides, since a server holds only the keys that name it and can't know the rest. A
     * known, enabled key goes to the servers its `servers` list names (by their names in velocity.toml); a key the
     * master lacks goes to all of them only if the sender's own file holds it (Redis off, or not shared yet), and
     * the servers choose then. The sender is told how it went when it asked.
     */
    private fun announce(origin: RegisteredServer, message: Announce) {
        val held = store.announcements[message.key]
        val frames by lazy { seal(Announce(message.key, message.uuid, message.name)) }
        val [status, reached] = decideAnnounce(held, message.known, message.id != null, proxy.allServers, { it.serverInfo.name }) { target ->
            val sealed = frames ?: return@decideAnnounce false
            deliverFrames(target, sealed)
        }
        when (status) {
            AnnounceAck.Status.PLAYED -> {
                logger.info("Announcement {}{}", message.key, (message.name ?: message.uuid)?.let { " for $it" }.orEmpty())
                debug("Relayed Announce {} from {} to {} of {} servers", message.key, origin.serverInfo.name, reached, proxy.allServers.size)
            }
            AnnounceAck.Status.NOBODY_ONLINE -> debug("Announce {} from {} reached no servers (none matching had a player online)", message.key, origin.serverInfo.name)
            else -> debug("Announce {} from {} turned down: {}", message.key, origin.serverInfo.name, status)
        }
        message.id?.let { deliver(origin, AnnounceAck(it, status)) }
    }

    /** Whether private messages between servers include [server]: switched on, and named by `servers` if that has any. */
    private fun participates(server: RegisteredServer): Boolean =
        config.crossServerMessages.enable && serverMatches(config.crossServerMessages.servers, server.serverInfo.name)

    private fun debug(message: String, vararg args: Any?) {
        if (config.debug) logger.info(message, *args)
    }

    /** Sends every server the player list once nothing has changed for the configured debounce. */
    private fun refreshPlayers() {
        val next = proxy.scheduler.buildTask(plugin, Runnable { if (config.tabCompletion.enable) sendPlayers() })
            .delay(config.tabCompletion.debounce, TimeUnit.MILLISECONDS).schedule()
        listTask.getAndSet(next)?.cancel()
    }

    /**
     * Each server with someone on it gets the names of everyone on the proxy, and for each vanished player the
     * players on that server who can't see them, since what PremiumVanish lets someone see is up to them.
     */
    private fun sendPlayers() {
        val everyone = proxy.allPlayers.filter { player ->
            player.currentServer.map { participates(it.server) }.getOrElse { false }
        }
        val names = everyone.map { it.username }
        val pvInvisible = try {
            vanish?.invisible().orEmpty()
        } catch (e: Throwable) {
            logger.warn("Could not ask PremiumVanish who is vanished; skipping player list publish to avoid leaking vanished players", e)
            return
        }
        val invisible = pvInvisible + serverVanished
        val vanished = everyone.filter { it.uniqueId in invisible }
        val sharedFrames = if (vanished.isEmpty()) seal(Players(names, emptyMap())) else null
        val reached = proxy.allServers.count { server ->
            val viewers = server.playersConnected
            if (viewers.isEmpty() || !participates(server)) return@count false
            if (sharedFrames != null) return@count deliverFrames(server, sharedFrames)
            val hidden = vanished.associate { target ->
                val blocked = if (vanish != null && target.uniqueId in pvInvisible) {
                    viewers.filter { it != target && vanish?.canSee(it, target) == false }.map { it.username }
                } else emptyList()
                target.username to blocked
            }
            deliver(server, Players(names, hidden))
        }
        debug("Sent {} players ({} vanished) to {} servers", names.size, vanished.size, reached)
    }

    private fun currentAnnouncementKeys(): List<String> =
        if (sync == null) emptyList() else store.announcements.filterValues { it.enable }.keys.sorted()

    /**
     * Each server with someone on it gets the keys of the master announcements, for `/xgannounce` to complete: a
     * server holds only the keys that name it. None while the master isn't shared, since a key only it holds can't be played then.
     */
    private fun sendKeys() {
        val frames = seal(AnnouncementKeys(currentAnnouncementKeys())) ?: return
        proxy.allServers.forEach { if (it.playersConnected.isNotEmpty()) deliverFrames(it, frames) }
    }

    private fun sendKeysTo(server: RegisteredServer) {
        if (server.playersConnected.isEmpty()) return
        deliver(server, AnnouncementKeys(currentAnnouncementKeys()))
    }

    /** Applies edits made to the master file by hand, the same way a server's save is. */
    private fun watch(file: Path) {
        thread(isDaemon = true, name = "xalichat-announcements-watch") {
            try {
                FileSystems.getDefault().newWatchService().use { watcher ->
                    watchService = watcher
                    file.parent.register(watcher, ENTRY_CREATE, ENTRY_MODIFY)
                    while (true) {
                        val key = try {
                            watcher.take()
                        } catch (_: ClosedWatchServiceException) {
                            break
                        } catch (_: InterruptedException) {
                            break
                        }
                        val touched = key.pollEvents().any { it.context() == file.fileName }
                        if (!key.reset()) break
                        if (!touched) continue
                        try {
                            Thread.sleep(300) // editors save in several steps
                        } catch (_: InterruptedException) {
                            break
                        }
                        synchronized(store) { rescan(); sync?.flush() }
                        sendKeys()
                    }
                }
            } catch (e: Exception) {
                logger.warn("Stopped watching {} for edits", file, e)
            } finally {
                watchService = null
            }
        }
    }

    private inner class SyncLog : AnnouncementSync.Log {
        override fun info(message: String) = logger.info(message)
        override fun warn(message: String, error: Throwable?) = logger.warn(message, error)
        override fun debug(message: String) = debug("{}", message)
    }

    companion object {
        private val secretFileRegex = Regex("""(?m)^\s*forwarding-secret-file\s*=\s*"([^"]*)"""")

        /** Decides how the proxy answers an [Announce], calling [relay] for each matching server; pure so it can be tested without Velocity. */
        internal fun <S> decideAnnounce(
            held: Announcement?,
            known: Boolean,
            asksForAck: Boolean,
            servers: Iterable<S>,
            nameOf: (S) -> String,
            relay: (S) -> Boolean,
        ): Pair<AnnounceAck.Status, Int> = when {
            held != null && !held.enable -> AnnounceAck.Status.DISABLED to 0
            held != null || known || !asksForAck -> {
                val reached = servers.count { (held == null || serverMatches(held.servers, nameOf(it))) && relay(it) }
                (if (reached > 0) AnnounceAck.Status.PLAYED else AnnounceAck.Status.NOBODY_ONLINE) to reached
            }
            else -> AnnounceAck.Status.UNKNOWN to 0
        }
    }
}
