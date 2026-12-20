package mc.xalitoria.chat.paper.external

import net.milkbowl.vault.chat.Chat
import net.milkbowl.vault2.chat.ChatUnlocked
import net.milkbowl.vault2.helper.context.Context
import net.milkbowl.vault2.helper.subject.Subject
import net.milkbowl.vault2.permission.PermissionUnlocked
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Vault-family chat metadata: VaultUnlocked's API first, then classic Vault's. Each API is only
 * touched after checking its class exists, and providers register late, so it's looked up per call.
 */
object VaultChat {
    /** Resolved Vault/VaultUnlocked chat metadata ([prefix], [suffix], and primary [group]) for a player. */
    data class Info(val prefix: String, val suffix: String, val group: String)

    private val unlockedPresent = classExists("net.milkbowl.vault2.chat.ChatUnlocked")
    private val classicPresent = classExists("net.milkbowl.vault.chat.Chat")
    private val worlds = ConcurrentHashMap<UUID, String>()

    fun updateWorld(player: Player) {
        worlds[player.uniqueId] = player.world.name
    }

    fun forget(uuid: UUID) {
        worlds.remove(uuid)
    }

    /** `null` when no Vault-family chat provider is installed and enabled. */
    fun info(player: Player): Info? =
        (if (unlockedPresent) Unlocked.info(player) else null)
            ?: (if (classicPresent) Classic.info(player) else null)

    private fun classExists(name: String): Boolean =
        runCatching { Class.forName(name, false, VaultChat::class.java.classLoader) }.isSuccess

    private object Unlocked {
        fun info(player: Player): Info? {
            val chat = Bukkit.getServicesManager().load(ChatUnlocked::class.java)
                ?.takeIf { it.isEnabled } ?: return null
            val worldName = worlds[player.uniqueId] ?: runCatching { player.world.name }.getOrNull()
            val context = if (worldName != null) Context.fromWorld(worldName) else Context.GLOBAL
            val subject = Subject.player(player.uniqueId, player.name)
            // The primary group belongs to the permission service of VaultUnlocked, not to the chat one.
            val group = Bukkit.getServicesManager().load(PermissionUnlocked::class.java)
                ?.takeIf { it.isEnabled && it.hasGroupSupport() }
                ?.primaryGroup(context, subject)
            return Info(
                chat.getPrefixOrNull(context, subject).orEmpty(),
                chat.getSuffixOrNull(context, subject).orEmpty(),
                group.orEmpty(),
            )
        }
    }

    // VaultUnlocked deprecates the classic API in favor of vault2, but classic Vault only has this one.
    @Suppress("DEPRECATION")
    private object Classic {
        fun info(player: Player): Info? {
            val chat = Bukkit.getServicesManager().load(Chat::class.java)
                ?.takeIf { it.isEnabled } ?: return null
            return Info(
                chat.getPlayerPrefix(player).orEmpty(),
                chat.getPlayerSuffix(player).orEmpty(),
                chat.getPrimaryGroup(player).orEmpty(),
            )
        }
    }
}
