package mc.xalitoria.chat.paper.external

import com.Zrips.CMI.CMI
import com.Zrips.CMI.events.CMIPlayerNickNameChangeEvent
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.data.NicknameBackend
import mc.xalitoria.chat.paper.data.NicknameBackend.WriteResult
import mc.xalitoria.chat.paper.data.NicknameFormatting
import mc.xalitoria.chat.paper.data.NicknameProvider
import mc.xalitoria.chat.paper.util.onTargetThread
import org.bukkit.OfflinePlayer
import org.bukkit.command.CommandSender
import java.util.UUID

/**
 * Reads and writes CMI's own nickname data (`CMIUser.getNickName` / `CMIUser.setNickName` / `updateDisplayName`).
 * Only instantiated after confirming CMI is enabled.
 */
class CmiNicknameBackend(private val plugin: XaliChat) : NicknameBackend {
    override val provider = NicknameProvider.CMI

    private fun cmi(): CMI? =
        if (plugin.server.pluginManager.isPluginEnabled("CMI")) CMI.getInstance() else null

    override val managesDisplayName: Boolean
        get() = cmi()?.nickNameManager?.isDisplayNameChange == true

    override suspend fun get(owner: UUID): String? {
        val cmi = cmi() ?: return null
        val user = cmi.playerManager.getUser(owner) ?: return null
        return user.nickName?.takeIf { it.isNotBlank() }
    }

    override suspend fun isTaken(plain: String, except: UUID): Boolean {
        val cmi = cmi() ?: return false
        val usedBy = cmi.nickNameManager.whoUsesName(plain)
        if (usedBy != null && usedBy != except) return true
        val byName = cmi.playerManager.getByName(plain)
        return byName != null && byName.uniqueId != except
    }

    override suspend fun set(
        sender: CommandSender,
        target: OfflinePlayer,
        nickname: String,
        plain: String,
    ): WriteResult {
        val cmi = cmi() ?: return WriteResult.UnknownTarget
        val onlineTarget = plugin.server.getPlayer(target.uniqueId)
        val user = (onlineTarget?.let(cmi.playerManager::getUser) ?: cmi.playerManager.getUser(target.uniqueId))
            ?: return WriteResult.UnknownTarget
        val stored = NicknameFormatting.toAmpersandLegacy(nickname)
        return plugin.onTargetThread(onlineTarget) {
            val event = CMIPlayerNickNameChangeEvent(user, stored)
            plugin.server.pluginManager.callEvent(event)
            if (event.isCancelled) return@onTargetThread WriteResult.Cancelled
            val finalNick = event.nickName
            user.setNickName(finalNick, true)
            user.updateDisplayName()
            user.saveIfOffline()
            WriteResult.Saved(finalNick)
        }
    }

    override suspend fun clear(sender: CommandSender, target: OfflinePlayer): WriteResult {
        val cmi = cmi() ?: return WriteResult.UnknownTarget
        val onlineTarget = plugin.server.getPlayer(target.uniqueId)
        val user = (onlineTarget?.let(cmi.playerManager::getUser) ?: cmi.playerManager.getUser(target.uniqueId))
            ?: return WriteResult.Saved(null)
        return plugin.onTargetThread(onlineTarget) {
            val event = CMIPlayerNickNameChangeEvent(user, null)
            plugin.server.pluginManager.callEvent(event)
            if (event.isCancelled) return@onTargetThread WriteResult.Cancelled
            val finalNick = event.nickName
            user.setNickName(finalNick, true)
            user.updateDisplayName()
            user.saveIfOffline()
            WriteResult.Saved(finalNick)
        }
    }
}
