package mc.xalitoria.chat.paper.external

import com.xalitoria.util.bukkit.isVanished
import com.xalitoria.util.bukkit.seesVanished
import mc.xalitoria.chat.paper.XaliChat.Companion.INSTANCE
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import de.myzelyam.api.vanish.VanishAPI as SuperVanishApi

object VanishAPI {
    private var installed = false
    private var _isSuperVanished: Player.() -> Boolean = { false }
    private var _isVanished: Player.() -> Boolean = { isVanished() }
    private var _canSee: (viewer: Player, target: Player) -> Boolean = { _, _ -> true }

    fun find(): Boolean {
        val pm = INSTANCE.server.pluginManager
        val support = ["SuperVanish", "PremiumVanish"].find {
            pm.getPlugin(it) != null
        } ?: return false
        _isSuperVanished = { SuperVanishApi.isInvisible(this) }
        _isVanished = { SuperVanishApi.isInvisible(this) || isVanished() }
        _canSee = { viewer, target -> SuperVanishApi.canSee(viewer, target) }
        installed = true
        INSTANCE.logger.info("$support support found")
        return true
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
