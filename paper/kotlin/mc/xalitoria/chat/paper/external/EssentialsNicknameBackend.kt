package mc.xalitoria.chat.paper.external

import com.earth2me.essentials.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.data.NicknameBackend
import mc.xalitoria.chat.paper.data.NicknameBackend.WriteResult
import mc.xalitoria.chat.paper.data.NicknameFormatting
import mc.xalitoria.chat.paper.data.NicknameProvider
import mc.xalitoria.chat.paper.util.onTargetThread
import net.ess3.api.IEssentials
import net.ess3.api.events.NickChangeEvent
import org.bukkit.OfflinePlayer
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import java.util.UUID

/**
 * Reads and writes EssentialsX's own nickname data (`User.getNickname` / `User.setNickname` / `User.setDisplayNick`).
 * Only instantiated after confirming Essentials is enabled.
 */
class EssentialsNicknameBackend(private val plugin: XaliChat) : NicknameBackend {
    override val provider = NicknameProvider.ESSENTIALS

    private fun essentials(): IEssentials? =
        plugin.server.pluginManager.getPlugin("Essentials")
            ?.takeIf { it.isEnabled } as? IEssentials

    // Essentials' User.getNick() ignores stored nicknames when "nick" is in disabled-commands.
    override val managesDisplayName: Boolean
        get() = essentials()?.settings?.let { it.changeDisplayName() && !it.isCommandDisabled("nick") } == true

    override val conflictWarning: String?
        get() = if (essentials()?.settings?.let { it.changeDisplayName() && it.isCommandDisabled("nick") } == true) {
            "Essentials' change-displayname is on while 'nick' is in its disabled-commands; Essentials will overwrite display names with usernames. Remove 'nick' from Essentials' disabled-commands or set change-displayname: false."
        } else null

    override suspend fun get(owner: UUID): String? = withContext(Dispatchers.IO) {
        val ess = essentials() ?: return@withContext null
        val user = findUser(ess, owner) ?: return@withContext null
        user.nickname?.takeIf { it.isNotBlank() }
    }

    override suspend fun isTaken(plain: String, except: UUID): Boolean = withContext(Dispatchers.IO) {
        val ess = essentials() ?: return@withContext false
        val online = ess.onlineUsers.map { NicknameFormatting.UserIdentity(it.uuid, it.name, it.nickname) }
        if (NicknameFormatting.isTakenByAny(plain, except, online)) return@withContext true
        val byName = ess.getUser(plain)
        byName != null && byName.uuid != except
    }

    override suspend fun set(
        sender: CommandSender,
        target: OfflinePlayer,
        nickname: String,
        plain: String,
    ): WriteResult {
        val ess = essentials() ?: return WriteResult.UnknownTarget
        val onlineTarget = plugin.server.getPlayer(target.uniqueId)
        val user = withContext(Dispatchers.IO) { findUser(ess, target.uniqueId, onlineTarget) }
            ?: return WriteResult.UnknownTarget
        val senderUser = (sender as? Player)?.let { withContext(Dispatchers.IO) { findUser(ess, it.uniqueId, it) } }
        val stored = NicknameFormatting.toSectionLegacy(nickname)
        return plugin.onTargetThread(onlineTarget) {
            // NickChangeEvent's constructor takes (controller/sender, affected/target, value) due to EssentialsX's historical parameter inversion.
            val event = NickChangeEvent(senderUser, user, stored)
            plugin.server.pluginManager.callEvent(event)
            if (event.isCancelled) return@onTargetThread WriteResult.Cancelled
            user.setNickname(stored)
            user.setDisplayNick()
            WriteResult.Saved(nickname)
        }
    }

    override suspend fun clear(sender: CommandSender, target: OfflinePlayer): WriteResult {
        val ess = essentials() ?: return WriteResult.UnknownTarget
        val onlineTarget = plugin.server.getPlayer(target.uniqueId)
        val user = withContext(Dispatchers.IO) { findUser(ess, target.uniqueId, onlineTarget) }
            ?: return WriteResult.Saved(null)
        val senderUser = (sender as? Player)?.let { withContext(Dispatchers.IO) { findUser(ess, it.uniqueId, it) } }
        return plugin.onTargetThread(onlineTarget) {
            val event = NickChangeEvent(senderUser, user, null)
            plugin.server.pluginManager.callEvent(event)
            if (event.isCancelled) return@onTargetThread WriteResult.Cancelled
            user.setNickname(null)
            user.setDisplayNick()
            WriteResult.Saved(null)
        }
    }

    private fun findUser(ess: IEssentials, uuid: UUID, online: Player? = plugin.server.getPlayer(uuid)): User? =
        ess.getUser(uuid) ?: online?.let(ess::getUser)
}
