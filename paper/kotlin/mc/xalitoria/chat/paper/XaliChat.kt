package mc.xalitoria.chat.paper

import com.xalitoria.chat.announce.AnnouncementSync
import com.xalitoria.chat.logs.LogChanges
import com.xalitoria.chat.logs.LogPings
import com.xalitoria.util.config.YamlFile
import com.xalitoria.util.message.fail
import com.xalitoria.util.message.info
import com.xalitoria.util.message.pass
import com.xalitoria.util.paper.coroutineScope
import com.xalitoria.util.redis.RedisConfig
import com.xalitoria.util.strings.formatArgs
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mc.xalitoria.chat.paper.command.SpamCommand
import mc.xalitoria.chat.paper.command.XaliChatCommand
import mc.xalitoria.chat.paper.concurrent.ProxyMessenger
import mc.xalitoria.chat.paper.data.NicknameStore
import mc.xalitoria.chat.paper.data.config.ConfigMigration
import mc.xalitoria.chat.paper.data.config.MainConfig
import mc.xalitoria.chat.paper.data.config.MessageConfig
import mc.xalitoria.chat.paper.data.db.DatabaseManager
import mc.xalitoria.chat.paper.data.log.LogService
import mc.xalitoria.chat.paper.external.NexoHook
import mc.xalitoria.chat.paper.external.StaffHook
import mc.xalitoria.chat.paper.external.VanishAPI
import mc.xalitoria.chat.paper.external.plan.PlanHook
import mc.xalitoria.chat.paper.external.protocol.PacketEventsHook
import mc.xalitoria.chat.paper.external.protocol.ProtocolBackend
import mc.xalitoria.chat.paper.external.protocol.ProtocolHook
import mc.xalitoria.chat.paper.external.protocol.selectProtocolBackend
import mc.xalitoria.chat.paper.listener.ChatEvent
import mc.xalitoria.chat.paper.listener.CommandLogEvent
import mc.xalitoria.chat.paper.listener.CommandSpyEvent
import mc.xalitoria.chat.paper.listener.PlayerCacheListener
import mc.xalitoria.chat.paper.listener.SignListener
import mc.xalitoria.chat.paper.modal.announce.Announcements
import mc.xalitoria.chat.paper.modal.ic.DiscordSRVAddon
import mc.xalitoria.chat.paper.modal.ic.Interactives
import mc.xalitoria.chat.paper.modal.ic.MinecraftAssets
import mc.xalitoria.chat.paper.util.CharacterRule
import mc.xalitoria.chat.paper.util.ProxyPlayers
import net.xalitoria.chat.NetworkPlayers
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.server.PluginEnableEvent
import org.bukkit.plugin.ServicePriority
import org.bukkit.plugin.java.JavaPlugin
import java.nio.file.Path
import java.util.logging.Level
import kotlin.io.path.isRegularFile
import kotlin.time.Duration.Companion.minutes

/** Paper/Folia entry point for XaliChat: manages chat formatting, private messages, nicknames, announcements, logging, ProtocolLib hooks, and proxy messaging. */
class XaliChat : JavaPlugin() {
    lateinit var config: YamlFile<MainConfig>
        private set

    lateinit var messageConfig: YamlFile<MessageConfig>
        private set

    /** What `characters` lets through, built from its settings at every reload. */
    @Volatile
    var characterRule = CharacterRule("")
        private set

    lateinit var messenger: ProxyMessenger
        private set

    lateinit var announcements: Announcements
        private set

    lateinit var scope: CoroutineScope
        private set

    lateinit var logs: LogService
        private set

    /** What the log page checks to know whether the logs changed; see [LogPings]. */
    lateinit var logChanges: LogChanges
        private set

    @Volatile
    private var logPings: LogPings? = null
    private var logPingsKey: Triple<RedisConfig, Boolean, String>? = null
    private var activeLanguage: String? = null

    lateinit var commandLog: CommandLogEvent

    lateinit var interactive: Interactives
        private set

    lateinit var assets: MinecraftAssets
        private set

    private var discordSrv: DiscordSRVAddon? = null

    @Volatile
    private var protocolBackend: ProtocolBackend = ProtocolBackend.NONE

    override fun onEnable() {
        INSTANCE = this
        //chatProvider = INSTANCE.server.servicesManager.getRegistration(XaliChat::class.java)!!.getProvider()
        scope = coroutineScope()

        val pm = server.pluginManager
        config = YamlFile(dataPath.resolve("config.yml"), MainConfig.serializer(), ::MainConfig)
        reload()

        try {
            DatabaseManager.connect(this, config.data.database, config.data.nickname)
        } catch (e: Exception) {
            logger.fail("Failed to connect to the database; disabling.", e)
            pm.disablePlugin(this)
            return
        }

        debug("Connected to the {0} database as server '{1}'", config.data.database.type, config.data.database.serverName)
        // The version this server runs is in the database, with the time it was last seen: a page shows which versions are in use.
        scope.launch {
            while (isActive) {
                delay(HEARTBEAT)
                try { DatabaseManager.heartbeat() } catch (e: Exception) { debug("Could not report this server's version: {0}", e) }
            }
        }
        logChanges = LogChanges()
        restartLogPings()
        logs = LogService(this) { logPings?.written() }

        applyPacketListeners()

        lifecycleManager.registerEventHandler(LifecycleEvents.COMMANDS) { event ->
            val registrar = event.registrar()
            (listOf(XaliChatCommand) + XaliChatCommand.commands).forEach { it.register(registrar) }
        }

        messenger = ProxyMessenger(this)
        server.messenger.registerOutgoingPluginChannel(this, ProxyMessenger.CHANNEL)
        server.messenger.registerIncomingPluginChannel(this, ProxyMessenger.CHANNEL, messenger)
        announcements = Announcements(this).also { it.start() }

        VanishAPI.find()
        hookPlan()
        // What other plugins can ask of this one (see :chat:api).
        server.servicesManager.register(NetworkPlayers::class.java, NetworkPlayers { name, viewer -> ProxyPlayers.isOnline(name, viewer) }, this, ServicePriority.Normal)
        interactive = Interactives(this)
        assets = MinecraftAssets(
            cacheDir = dataPath.resolve("assets"),
            logInfo = { logger.info(it) },
            logWarn = { logger.warning(it) },
        )
        pm.registerEvents(interactive, this)
        hookNexo()
        hookDiscordSrv()
        pm.registerEvents(ChatEvent(INSTANCE), INSTANCE)
        pm.registerEvents(PlayerCacheListener(INSTANCE), INSTANCE)
        pm.registerEvents(CommandSpyEvent(INSTANCE), INSTANCE)
        commandLog = CommandLogEvent(INSTANCE).also { pm.registerEvents(it, INSTANCE) }
        pm.registerEvents(SignListener(INSTANCE), INSTANCE)
        debug("Enabled: interactive chat={0}, protocolor={1}, DiscordSRV addon={2}", config.data.interactiveChat.anyEnabled, protocolBackend.displayName, discordSrv != null)
    }

    override fun onDisable() {
        debug("Disabling: flushing logs and closing the database")
        if (::interactive.isInitialized) interactive.closeAll()
        SpamCommand.stopAll()
        clearPacketListeners()
        // Flush queued log entries while the database is still open, before canceling the scope they run in.
        if (::logs.isInitialized) runBlocking { logs.close() }
        logPings?.close()
        logPings = null
        logPingsKey = null
        discordSrv?.unregister()
        if (::assets.isInitialized) assets.close()
        if (::scope.isInitialized) scope.cancel("XaliChat is disabling")
        server.messenger.unregisterOutgoingPluginChannel(this)
        server.messenger.unregisterIncomingPluginChannel(this)
        server.servicesManager.unregisterAll(this)
        if (::announcements.isInitialized) announcements.close()
        StaffHook.clear()
        NexoHook.clear()
        NicknameStore.reset()
        if (server.pluginManager.getPlugin("Plan") != null) try { PlanHook.unhook() } catch (e: NoClassDefFoundError) { }
        DatabaseManager.close()
    }

    private inner class PingLog : AnnouncementSync.Log {
        override fun info(message: String) = logger.info(message)
        override fun warn(message: String, error: Throwable?) = logger.log(Level.WARNING, message, error)
        override fun debug(message: String) = debug("{0}", message)
    }

    /** Plan can't be ordered against this plugin (it would loop through Essentials), so it is hooked whenever it enables. */
    private fun hookPlan() {
        fun hook() = try { PlanHook.hook(this) } catch (e: NoClassDefFoundError) { debug("Plan's API is not available: {0}", e) }
        val plan = server.pluginManager.getPlugin("Plan")
        if (plan != null && plan.isEnabled) {
            hook()
            return
        }
        server.pluginManager.registerEvent(
            PluginEnableEvent::class.java, object : Listener {}, EventPriority.MONITOR,
            { _, event -> if ((event as PluginEnableEvent).plugin.name == "Plan") hook() }, this,
        )
    }

    /** Hooks DiscordSRV-Ascension whenever it enables, whichever of the two loads first. */
    private fun hookDiscordSrv() {
        fun tryHook(): Boolean {
            if (discordSrv != null) return true
            return try {
                val addon = DiscordSRVAddon(this, interactive, assets)
                if (!addon.register()) return false
                discordSrv = addon
                loadInteractiveAssets()
                debug("Hooked DiscordSRV-Ascension")
                true
            } catch (e: NoClassDefFoundError) {
                debug("DiscordSRV-Ascension API is not available: {0}", e)
                false
            }
        }
        val existing = server.pluginManager.getPlugin("DiscordSRV-Ascension")
            ?: server.pluginManager.getPlugin("DiscordSRV")
        if (existing != null && existing.isEnabled && tryHook()) return
        server.pluginManager.registerEvent(
            PluginEnableEvent::class.java, object : Listener {}, EventPriority.MONITOR,
            { _, event ->
                val name = (event as PluginEnableEvent).plugin.name
                if (name == "DiscordSRV-Ascension" || name == "DiscordSRV") tryHook()
            },
            this,
        )
    }

    /** Hooks Nexo whenever it enables so glyphs expand and interactive assets stay synced across Nexo pack rebuilds. */
    private fun hookNexo() {
        fun tryHook(): Boolean {
            val hooked = NexoHook.hook(this) {
                if (discordSrv != null) loadInteractiveAssets()
            }
            if (hooked && discordSrv != null) loadInteractiveAssets()
            return hooked
        }
        val existing = server.pluginManager.getPlugin("Nexo")
        if (existing != null && existing.isEnabled && tryHook()) return
        server.pluginManager.registerEvent(
            PluginEnableEvent::class.java, object : Listener {}, EventPriority.MONITOR,
            { _, event -> if ((event as PluginEnableEvent).plugin.name == "Nexo") tryHook() },
            this,
        )
    }

    /** Loads vanilla client assets and any configured/auto-detected resource pack overlay off the server thread. */
    private fun loadInteractiveAssets() {
        if (!::assets.isInitialized) return
        val discord = config.data.discord
        if (!config.data.interactiveChat.anyVisualEnabled || !discord.interactiveEmbeds) return
        val configuredPack = discord.resourcePack
        val overlay = resolveResourcePack(configuredPack)
        val useLiveNexo = configuredPack.isBlank() && NexoHook.enabled
        val mcVersion = server.minecraftVersion
        val download = discord.downloadAssets
        scope.launch(Dispatchers.IO) {
            val liveNexo = if (useLiveNexo) NexoHook.captureResourcePack()?.let { "Nexo (live)" to it } else null
            assets.loadFromCacheOrDownload(mcVersion, download, overlay, liveNexo)
        }
    }

    private fun resolveResourcePack(configured: String): Path? {
        if (configured.isNotBlank()) {
            val candidate = Path.of(configured).let { if (it.isAbsolute) it else dataPath.resolve(it) }.normalize()
            if (candidate.isRegularFile()) return candidate
            logger.warning("Configured discord.resource-pack not found: $candidate")
            return null
        }
        val pluginsDir = dataPath.parent ?: return null
        val autoPaths = [
            pluginsDir.resolve("Nexo/pack/pack.zip"),
            pluginsDir.resolve("Oraxen/pack/pack.zip"),
            pluginsDir.resolve("ItemsAdder/output/generated.zip"),
        ]
        return autoPaths.firstOrNull { it.isRegularFile() }
    }

    private fun restartLogPings() {
        val nextKey = Triple(config.data.redis, config.data.logPings, config.data.database.serverName)
        if (logPings != null && logPingsKey == nextKey) return
        logPings?.close()
        val [redis, pings, serverName] = nextKey
        logPings = LogPings(redis, pings, serverName, logChanges, PingLog()).also { it.start() }
        logPingsKey = nextKey
    }

    fun reload() {
        val configPath = dataPath.resolve("config.yml")
        runCatching { ConfigMigration.migrateFile(configPath) }
            .onSuccess { result ->
                result.warning?.let { logger.warning(it) }
                if (result.migrated) {
                    val backupNote = result.backupPath?.let { " (backup saved to ${it.fileName})" }.orEmpty()
                    logger.info("Migrated config.yml from version ${result.fromVersion} to ${result.toVersion}$backupNote.")
                }
            }
            .onFailure { logger.warning("Could not migrate config.yml: ${it.message}") }
        val nextConfig = YamlFile(configPath, MainConfig.serializer(), ::MainConfig).also { it.load() }
        val language = nextConfig.data.language
        val langDir = dataPath.resolve("language").normalize()
        val langFile = langDir.resolve("$language.yml").normalize().let { candidate ->
            if (candidate.parent != langDir) {
                logger.warning("Ignoring invalid language '$language'; falling back to 'en-us'.")
                langDir.resolve("en-us.yml")
            } else candidate
        }
        val nextMessages = YamlFile(langFile, MessageConfig.serializer(), ::MessageConfig).also { it.load() }
        config = nextConfig
        messageConfig = nextMessages
        activeLanguage = language
        debugger =
            if (config.data.debug) { message: String, args: Array<out Any?> -> logger.info(message.formatArgs(*args)) }
            else { message: String, args: Array<out Any?> -> }
        debug("Reloaded: language={0}, interactive-chat={1}, database={2}", config.data.language, config.data.interactiveChat.anyEnabled, config.data.database.type)
        val duplicateTokens = config.data.interactiveChat.duplicatePlaceholders
        if (duplicateTokens.isNotEmpty()) {
            logger.warning("Duplicate interactive-chat placeholders configured across multiple types (${duplicateTokens.joinToString()}); the first enabled type wins.")
        }
        if (config.data.nickname.enable) {
            val backend = NicknameStore.active(this)
            debug("Nickname storage: {0} (managesDisplayName={1})", backend.name, backend.managesDisplayName)
            backend.conflictWarning?.let { debug("{0}", it) }
        }
        // The database is only connected after the first load, so a reload before that is a no-op here.
        if (::logs.isInitialized) applyPacketListeners()
        if (::logChanges.isInitialized) restartLogPings()
        with(messageConfig.data.staff) { StaffHook.declare(commandSpy, socialSpy) }
        characterRule = CharacterRule(config.data.characters.allow)
        if (!config.data.characters.known) logger.warning("characters.mode '${config.data.characters.mode}' is not one of allow, alert, strip or block; characters are not limited.")
        // Not created yet on the first reload; starting it loads the file itself.
        if (::announcements.isInitialized) announcements.reload()
        if (discordSrv != null) loadInteractiveAssets()
        logger.pass(messageConfig.data.commands.reload.pass)
    }

    /** Registers or unregisters packet listeners to match `protocolor`, preferring PacketEvents over ProtocolLib. */
    private fun applyPacketListeners() {
        clearPacketListeners()
        val pm = server.pluginManager
        val hasPacketEvents = pm.isPluginEnabled("packetevents")
        val hasProtocolLib = pm.isPluginEnabled("ProtocolLib")
        when (selectProtocolBackend(config.data.protocolor, hasPacketEvents, hasProtocolLib)) {
            NONE -> {
                if (config.data.protocolor) logger.warning("Neither PacketEvents nor ProtocolLib is installed; packet listeners (protocolor) are off.")
                else debug("Packet listeners (protocolor) disabled by config")
            }
            PACKET_EVENTS -> {
                val registered = try {
                    PacketEventsHook.apply(this)
                } catch (e: LinkageError) {
                    logger.warning("PacketEvents API could not be used: $e")
                    false
                }
                if (registered) {
                    protocolBackend = ProtocolBackend.PACKET_EVENTS
                    return
                }
                if (hasProtocolLib) {
                    logger.warning("PacketEvents was not ready; falling back to ProtocolLib for packet listeners (protocolor).")
                    tryProtocolLib()
                } else {
                    logger.warning("PacketEvents API is not ready; packet listeners (protocolor) are off.")
                }
            }
            PROTOCOL_LIB -> tryProtocolLib()
        }
    }

    private fun tryProtocolLib() {
        try {
            if (ProtocolHook.apply(this)) protocolBackend = ProtocolBackend.PROTOCOL_LIB
            else logger.warning("ProtocolLib manager is not ready; packet listeners (protocolor) are off.")
        } catch (e: LinkageError) {
            logger.warning("ProtocolLib's API could not be used; packet listeners (protocolor) are off: $e")
        }
    }

    private fun clearPacketListeners() {
        val pm = server.pluginManager
        if (pm.isPluginEnabled("packetevents")) try { PacketEventsHook.clear() } catch (_: LinkageError) {}
        if (pm.isPluginEnabled("ProtocolLib")) try { ProtocolHook.clear(this) } catch (_: LinkageError) {}
        protocolBackend = ProtocolBackend.NONE
    }

    companion object {
        /** How often the server reports that it is running; a page counts a server as in use for three times as long. */
        private val HEARTBEAT = 5.minutes
        internal lateinit var INSTANCE: XaliChat
        private var debugger = { message: String, args: Array<out Any?> -> }
        fun debug(message: String, vararg args: Any?) = debugger(message, args)
    }
}
