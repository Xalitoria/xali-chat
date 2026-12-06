package mc.xalitoria.chat.paper.data

import com.xalitoria.util.message.PLAIN
import com.xalitoria.util.message.toComponent
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.data.db.repository.NicknameRepository
import mc.xalitoria.chat.paper.external.CmiNicknameBackend
import mc.xalitoria.chat.paper.external.EssentialsNicknameBackend
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import org.bukkit.OfflinePlayer
import org.bukkit.command.CommandSender
import java.util.UUID

/** Which plugin owns stored nicknames. EssentialsX and CMI take precedence over XaliChat's own table when enabled. */
enum class NicknameProvider(val pluginName: String?, val displayName: String) {
    ESSENTIALS("Essentials", "EssentialsX"),
    CMI("CMI", "CMI"),
    LOCAL(null, "local"),
}

/** Picks the nickname provider for the given set of enabled plugin names. */
fun selectNicknameProvider(enabledPlugins: Set<String>): NicknameProvider = when {
    "Essentials" in enabledPlugins -> NicknameProvider.ESSENTIALS
    "CMI" in enabledPlugins -> NicknameProvider.CMI
    else -> NicknameProvider.LOCAL
}

/**
 * Formatting helpers shared by the nickname command and the external backends.
 *
 * EssentialsX stores nicknames with `§` codes (`§c`, `§x§r§r§g§g§b§b`) and passes them straight into
 * `Player.setDisplayName`, whereas CMI stores `&` / `&#rrggbb` codes and translates them when rendering.
 */
object NicknameFormatting {
    private val SECTION_LEGACY = LegacyComponentSerializer.builder()
        .character('§')
        .hexColors()
        .useUnusualXRepeatedCharacterHexFormat()
        .build()

    private val AMPERSAND_LEGACY = LegacyComponentSerializer.builder()
        .character('&')
        .hexColors()
        .build()

    /** Keywords accepted by `/nickname` to clear a nickname (case-insensitive). */
    val RESET_KEYWORDS: List<String> = ["reset", "off"]

    /** Whether [input] clears a nickname (`reset` or `off`, ignoring case). */
    fun isResetKeyword(input: String): Boolean = RESET_KEYWORDS.any { it.equals(input, ignoreCase = true) }

    /** Visible text of [text] with legacy `&`/`§`, hex, CMI gradient and MiniMessage formatting removed. */
    fun plain(text: String): String = PLAIN.serialize(text.toComponent())

    /** Legacy `§` form with `§x§r§r§g§g§b§b` hex, matching what EssentialsX stores in `userdata/<uuid>.yml`. */
    fun toSectionLegacy(text: String): String = SECTION_LEGACY.serialize(text.toComponent())

    /** Legacy `&` form with `&#rrggbb` hex, matching what CMI stores in its user records. */
    fun toAmpersandLegacy(text: String): String = AMPERSAND_LEGACY.serialize(text.toComponent())

    /**
     * Whether any entry in [users] other than [except] already has [plain] as its real name or stripped nickname
     * (case-insensitive).
     */
    fun isTakenByAny(plain: String, except: UUID, users: Iterable<UserIdentity>): Boolean {
        for (user in users) {
            if (user.uuid == except) continue
            val nick = user.nickname?.takeIf { it.isNotBlank() }
            if (nick != null && plain(nick).equals(plain, ignoreCase = true)) return true
            if (user.name != null && user.name.equals(plain, ignoreCase = true)) return true
        }
        return false
    }

    /** Player identity tuple (UUID, username, and optional nickname) scanned when checking nickname collisions. */
    data class UserIdentity(val uuid: UUID, val name: String?, val nickname: String?)
}

/**
 * Where nicknames are read from and written to. When EssentialsX or CMI is enabled on the server, XaliChat delegates
 * to that plugin's own nickname data instead of its own table.
 */
interface NicknameBackend {
    val provider: NicknameProvider
    val name: String get() = provider.displayName

    /**
     * Whether this backend writes the player's Bukkit display name itself (on join and on every change).
     * When `false`, XaliChat applies the nickname to `player.displayName()` itself.
     */
    val managesDisplayName: Boolean

    /** Optional debug warning about a misconfiguration in the external plugin, or `null` when none. */
    val conflictWarning: String? get() = null

    suspend fun get(owner: UUID): String?

    /** Whether another player (not [except]) already uses a nickname whose visible text matches [plain] (lowercased). */
    suspend fun isTaken(plain: String, except: UUID): Boolean

    suspend fun set(sender: CommandSender, target: OfflinePlayer, nickname: String, plain: String): WriteResult

    suspend fun clear(sender: CommandSender, target: OfflinePlayer): WriteResult

    /** Outcome of writing or clearing a player's nickname through a [NicknameBackend]. */
    sealed interface WriteResult {
        /** Saved; [applied] is the nickname text to apply if `!managesDisplayName`, or `null` when reset. */
        data class Saved(val applied: String?) : WriteResult

        /** An external plugin event canceled the nickname change. */
        data object Cancelled : WriteResult

        /** The backend could not resolve the target player record. */
        data object UnknownTarget : WriteResult
    }
}

/** XaliChat's own database table (`NicknameRepository`), used when neither EssentialsX nor CMI is enabled. */
object LocalNicknameBackend : NicknameBackend {
    override val provider = NicknameProvider.LOCAL
    override val managesDisplayName = false

    override suspend fun get(owner: UUID): String? = NicknameRepository.get(owner)

    override suspend fun isTaken(plain: String, except: UUID): Boolean = NicknameRepository.isTaken(plain, except)

    override suspend fun set(
        sender: CommandSender,
        target: OfflinePlayer,
        nickname: String,
        plain: String,
    ): NicknameBackend.WriteResult {
        NicknameRepository.set(target.uniqueId, nickname, plain)
        return NicknameBackend.WriteResult.Saved(nickname)
    }

    override suspend fun clear(sender: CommandSender, target: OfflinePlayer): NicknameBackend.WriteResult {
        NicknameRepository.clear(target.uniqueId)
        return NicknameBackend.WriteResult.Saved(null)
    }
}

/** Resolves the active [NicknameBackend] dynamically so plugin load order never matters. */
object NicknameStore {
    @Volatile
    private var essentials: NicknameBackend? = null
    @Volatile
    private var cmi: NicknameBackend? = null
    @Volatile
    private var essentialsUnavailable = false
    @Volatile
    private var cmiUnavailable = false

    fun active(plugin: XaliChat): NicknameBackend {
        val pm = plugin.server.pluginManager
        if (!essentialsUnavailable && pm.isPluginEnabled("Essentials")) {
            essentials?.let { return it }
            try {
                return EssentialsNicknameBackend(plugin).also { essentials = it }
            } catch (e: LinkageError) {
                essentialsUnavailable = true
                plugin.logger.warning("EssentialsX's nickname API could not be used; falling back: $e")
            }
        }
        if (!cmiUnavailable && pm.isPluginEnabled("CMI")) {
            cmi?.let { return it }
            try {
                return CmiNicknameBackend(plugin).also { cmi = it }
            } catch (e: LinkageError) {
                cmiUnavailable = true
                plugin.logger.warning("CMI's nickname API could not be used; falling back: $e")
            }
        }
        return LocalNicknameBackend
    }

    fun reset() {
        essentials = null
        cmi = null
        essentialsUnavailable = false
        cmiUnavailable = false
    }
}
