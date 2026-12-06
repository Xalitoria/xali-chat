package mc.xalitoria.chat.paper.listener

import com.xalitoria.chat.spy.SpyPriority
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug
import mc.xalitoria.chat.paper.command.NicknameCommand.applyNickname
import mc.xalitoria.chat.paper.data.LocalNicknameBackend
import mc.xalitoria.chat.paper.data.NicknameStore
import mc.xalitoria.chat.paper.data.db.DatabaseManager.dbTransaction
import mc.xalitoria.chat.paper.data.db.IgnoreCache
import mc.xalitoria.chat.paper.data.db.SettingCache
import mc.xalitoria.chat.paper.data.db.repository.IgnoreRepository
import mc.xalitoria.chat.paper.data.db.repository.SettingRepository
import mc.xalitoria.chat.paper.data.db.tables.Setting
import mc.xalitoria.chat.paper.external.VanishAPI
import mc.xalitoria.chat.paper.external.VaultChat
import mc.xalitoria.chat.paper.util.ReplyTracker
import mc.xalitoria.chat.paper.util.SpyPriorities
import mc.xalitoria.chat.paper.util.SpyState
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerChangedWorldEvent
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Loads the ignored players, settings, and nickname on join and drops the caches on quit. A monotonic generation
 * discards loads that finish after a quit or newer join, while quitting removes the player's entry.
 */
class PlayerCacheListener(private val plugin: XaliChat) : Listener {
    private val sequence = AtomicLong()
    private val generations = ConcurrentHashMap<UUID, Long>()

    private class JoinData(val ignored: Set<UUID>, val settings: Map<Setting, String>, val nickname: String?)

    @EventHandler(priority = EventPriority.MONITOR)
    fun onJoin(event: PlayerJoinEvent) {
        val player = event.player
        val uuid = player.uniqueId
        val generation = sequence.incrementAndGet()
        generations[uuid] = generation
        VaultChat.updateWorld(player)

        // The proxy can't see operators, this server's permissions, or Bukkit vanish metadata: tell it when any apply, and watch vanish changes.
        var lastVanished = VanishAPI.isVanished(player)
        if (lastVanished || SpyPriority.Kind.entries.any { SpyPriorities.of(player, it) > 0 }) {
            SpyPriorities.report(plugin, player, lastVanished)
        }
        // SuperVanish/PremiumVanish notify via PlayerHideEvent/PlayerShowEvent; only fall back to polling for metadata-only vanish plugins.
        if (!VanishAPI.isEventDriven) {
            player.scheduler.runAtFixedRate(plugin, { task ->
                if (!player.isOnline) {
                    task.cancel()
                    return@runAtFixedRate
                }
                val now = VanishAPI.isVanished(player)
                if (now != lastVanished) {
                    lastVanished = now
                    SpyPriorities.report(plugin, player, now)
                }
            }, null, 40L, 40L)
        }

        plugin.scope.launch(Dispatchers.IO) {
            val backend = if (plugin.config.data.nickname.enable) NicknameStore.active(plugin) else null
            // One transaction: the repositories join it instead of each taking a connection.
            val data = dbTransaction {
                JoinData(
                    IgnoreRepository.ignoredByViewer(uuid),
                    SettingRepository.load(uuid),
                    if (backend === LocalNicknameBackend) backend.get(uuid) else null,
                )
            }
            val nickname = if (backend != null && backend !== LocalNicknameBackend) backend.get(uuid) else data.nickname

            if (generations[uuid] != generation) {
                debug("Discarded stale join data for {0}", player.name)
                return@launch
            }
            debug(
                "Loaded {0}: {1} ignored, {2} settings, nickname={3} (source={4})",
                player.name, data.ignored.size, data.settings.size, nickname ?: "none", backend?.name ?: "disabled",
            )
            IgnoreCache.load(uuid, data.ignored)
            SettingCache.load(uuid, data.settings)
            if (nickname != null && backend != null && !backend.managesDisplayName) {
                player.applyNickname(nickname)
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onWorldChange(event: PlayerChangedWorldEvent) {
        VaultChat.updateWorld(event.player)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onQuit(event: PlayerQuitEvent) {
        val uuid = event.player.uniqueId
        generations.remove(uuid)
        VaultChat.forget(uuid)
        debug("Evicting cached data for {0}", event.player.name)
        IgnoreCache.evict(uuid)
        SettingCache.evict(uuid)
        SpyState.commandSpies.remove(uuid)
        SpyState.socialSpies.remove(uuid)
        ReplyTracker.forget(event.player)
    }
}
