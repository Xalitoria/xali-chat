package mc.xalitoria.chat.paper.external

import com.xalitoria.util.bukkit.isVanished
import com.xalitoria.util.bukkit.seesVanished
import de.myzelyam.api.vanish.PlayerHideEvent
import de.myzelyam.api.vanish.PlayerShowEvent
import mc.xalitoria.chat.paper.XaliChat.Companion.INSTANCE
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import de.myzelyam.api.vanish.VanishAPI as SuperVanishApi

/** Vanish visibility bridge combining SuperVanish/PremiumVanish (when installed) with `"vanished"` metadata and Bukkit checks. */
object VanishAPI {
    private var installed = false
    @Volatile
    private var eventDriven = false
    private var _isSuperVanished: Player.() -> Boolean = { false }
    private var _isVanished: Player.() -> Boolean = { isVanished() }
    private var _canSee: (viewer: Player, target: Player) -> Boolean = { _, _ -> true }

    /** True when SuperVanish/PremiumVanish hide/show events are hooked, eliminating per-player vanish polling. */
    val isEventDriven: Boolean get() = eventDriven

    fun find(): Boolean {
        val pm = INSTANCE.server.pluginManager
        val support = ["SuperVanish", "PremiumVanish"].find {
            pm.getPlugin(it) != null
        } ?: return false
        _isSuperVanished = { SuperVanishApi.isInvisible(this) }
        _isVanished = { SuperVanishApi.isInvisible(this) || isVanished() }
        _canSee = { viewer, target -> SuperVanishApi.canSee(viewer, target) }
        installed = true
        runCatching {
            pm.registerEvents(VanishEventListener(), INSTANCE)
            eventDriven = true
        }
        INSTANCE.logger.info("$support support found")
        return true
    }

    private class VanishEventListener : Listener {
        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        fun onHide(event: PlayerHideEvent) {
            mc.xalitoria.chat.paper.util.SpyPriorities.report(INSTANCE, event.player, vanished = true)
        }

        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        fun onShow(event: PlayerShowEvent) {
            mc.xalitoria.chat.paper.util.SpyPriorities.report(INSTANCE, event.player, vanished = false)
        }
    }

    fun isVanished(player: Player): Boolean = _isVanished(player)

    /**
     * Whether [viewer] may know [target] is online. Use this, not [isVanished], for anything
     * shown to a specific sender.
     */
    fun canSee(viewer: CommandSender, target: Player): Boolean {
        if (viewer !is Player || viewer.uniqueId == target.uniqueId) return true
        if (!viewer.canSee(target)) return false
        if (installed) {
            if (!_canSee(viewer, target)) return false
            if (_isSuperVanished(target)) return true
        }
        return !target.isVanished() || viewer.seesVanished()
    }

    /**
     * Whether [viewer] may see vanished players at all (`pv.see`, `sv.see`, or a layered see level), for a message
     * that reaches a player on another server, where [canSee] can't be asked about someone who isn't here.
     */
    fun seesVanished(viewer: CommandSender): Boolean =
        viewer.seesVanished()
}
