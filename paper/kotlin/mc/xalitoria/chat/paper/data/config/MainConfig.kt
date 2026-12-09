package mc.xalitoria.chat.paper.data.config

import com.charleskorn.kaml.YamlComment
import com.charleskorn.kaml.YamlInput
import com.charleskorn.kaml.YamlMap
import com.charleskorn.kaml.YamlNull
import com.charleskorn.kaml.YamlScalar
import com.xalitoria.util.config.DatabaseConfig
import com.xalitoria.util.config.DatabaseSettings
import com.xalitoria.util.redis.RedisConfig
import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Transient
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.buildSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import mc.xalitoria.chat.paper.modal.ic.Interactives
import java.util.regex.Pattern

/** Root `config.yml` model for XaliChat on Paper. */
@Serializable
data class MainConfig(
    @YamlComment("Internal config schema version used for automatic migrations. Do not edit manually.")
    @SerialName("config-version")
    val configVersion: Int = CURRENT_CONFIG_VERSION,
    val debug: Boolean = false,
    val language: String = "en-us",
    @YamlComment(
        "Placeholders: {player}, {message}",
        "{vault_prefix}, {vault_suffix}, {vault_group} and PlaceholderAPI placeholders are supported.",
    )
    @SerialName("chat-format")
    val chatFormat: String = "<{player}> {message}",
    @YamlComment(
        "Expands configured placeholders in chat into hoverable, clickable, or formatted components.",
        "Blank entries in placeholders are ignored; an empty list disables that type. Applies on reload.",
    )
    @SerialName("interactive-chat")
    val interactiveChat: InteractiveChat = InteractiveChat(),
    @YamlComment(
        "Packet listeners (PacketEvents preferred, ProtocolLib fallback): colored tab list, scoreboard, boss bars, items, titles and chat signing diagnostics. Applies on reload.",
        "Disable if a packet plugin conflict or bug needs ruling out without removing the plugin.",
    )
    val protocolor: Boolean = true,
    @YamlComment(
        "Lets /msg and /reply reach players on other servers behind the proxy, and this server receive theirs.",
        "false keeps private messages to this server. The proxy's config.yml can switch it off for servers too.",
    )
    @SerialName("cross-server-messages")
    val crossServerMessages: Boolean = true,
    val database: Database = Database(),
    @YamlComment("Where announcements are shared with the other servers and the proxy. Needs a restart.")
    val redis: RedisConfig = RedisConfig(prefix = "xalichat"),
    @YamlComment(
        "Tells the other servers and the proxy when chat, commands or messages were written to the database (at most once",
        "a second), so Plan's log page only reads the database when there is something new. Needs redis.enable.",
    )
    @SerialName("log-pings")
    val logPings: Boolean = true,
    val nickname: Nickname = Nickname(),
    @YamlComment(
        "Controls whether XaliChat claims and registers plain (non-x) command aliases such as /msg, /reply and /nick.",
        "Setting a command to false leaves its plain aliases to vanilla or other plugins; XaliChat's x-prefixed command",
        "(for example /xnickname, /xnick) and /xalichat <subcommand> still work. Needs a restart.",
    )
    @SerialName("command-overrides")
    val commandOverrides: CommandOverrides = CommandOverrides(),
    @YamlComment("Limits what players may type in chat to basic characters. Applies on reload.")
    val characters: Characters = Characters(),
    @YamlComment("Shows the chat and command log on Plan's player and server pages when Plan is installed. Needs a restart.")
    val plan: Plan = Plan(),
    @YamlComment("DiscordSRV-Ascension integration: renders [item], [inv], [ender] and books as Minecraft PNG embeds. Applies on reload.")
    val discord: Discord = Discord(),
    @YamlComment(
        "Where chat and commands are recorded: the database when 'database' is true, otherwise (or",
        "if a write fails) the server log as CHATLOG|... / CMDLOG|... lines. Private messages are only",
        "ever recorded in the database, and only with messages.enable.",
    )
    val logging: Logging = Logging(),
) {
    /** Database and console logging toggles for public chat, commands, and private messages. */
    @Serializable
    data class Logging(
        val chat: Chat = Chat(),
        val commands: Commands = Commands(),
        val messages: Messages = Messages(),
    ) {
        /** Public chat logging destination toggle. */
        @Serializable
        data class Chat(
            val database: Boolean = true,
        )

        /** Private message logging toggle. */
        @Serializable
        data class Messages(
            @YamlComment("Records /msg and /reply between players (and the console) in the database, on the sender's server. Off by default: it stores private conversations.")
            val enable: Boolean = false,
        )

        /** Command logging toggle and excluded sensitive command labels. */
        @Serializable
        data class Commands(
            val database: Boolean = true,
            @YamlComment("Labels never recorded (case-insensitive, no namespace:): auth commands and DMs by default.")
            @SerialName("ignored-commands")
            val ignoredCommands: List<String> = [
                "login", "l", "register", "reg", "unregister", "changepassword", "changepass", "2fa", "totp",
                "xmessage", "xmsg", "msg", "tell", "w", "whisper", "m", "r", "reply",
            ],
        ) {
            @Transient
            private val ignored = ignoredCommands.mapTo(HashSet()) { it.lowercase() }

            fun isIgnored(label: String): Boolean = label.lowercase() in ignored
        }
    }

    /** DiscordSRV-Ascension interactive item/inventory PNG embed and asset settings. */
    @Serializable
    data class Discord(
        @YamlComment("Attach rendered Minecraft PNG embeds and interactive slot/book controls to Discord messages for [item], [inv] and [ender].")
        @SerialName("interactive-embeds")
        val interactiveEmbeds: Boolean = true,
        @YamlComment("Download and cache the matching vanilla Minecraft client jar into plugins/XaliChat/assets/ for textures, fonts and models.")
        @SerialName("download-assets")
        val downloadAssets: Boolean = true,
        @YamlComment(
            "Optional server resource pack zip overlaid on top of vanilla assets (custom items, models and textures).",
            "Leave empty to auto-detect Nexo, Oraxen or ItemsAdder packs when present.",
        )
        @SerialName("resource-pack")
        val resourcePack: String = "",
    )

    /** Plan (Player Analytics) player-table and searchable log-page settings. */
    @Serializable
    data class Plan(
        val enable: Boolean = true,
        @YamlComment("Chat messages on the player pages. Needs logging.chat.database.")
        val chat: Boolean = true,
        @YamlComment("Commands on the player pages. Needs logging.commands.database.")
        val commands: Boolean = true,
        @YamlComment("How many of a player's latest messages and commands each table lists. Plan shows 50 characters of each.")
        val rows: Int = 25,
        @YamlComment("Serves the searchable log page at /xalichat on Plan's web server. Plan's login must be on, and a Plan user needs the xalichat.log permission.")
        val page: Boolean = true,
    )

    /** Non-ASCII character filtering mode and extra allow-list settings. */
    @Serializable
    data class Characters(
        @YamlComment(
            "What happens to chat with characters outside ASCII letters, numbers, symbols and spaces (emoji, accents,",
            "other alphabets, tabs). Characters that plugins such as Nexo add, and private-use glyphs, are never touched.",
            "allow: nothing (the limit is off). alert: sent as it is, but staff with xalichat.admin.alert.characters and",
            "the console are told. strip: the characters are removed and the rest is sent (nothing left: refused).",
            "block: refused, and the sender is told which characters are not allowed. Operators and players with",
            "xalichat.bypass.characters are never limited. Applies on reload.",
        )
        val mode: String = "allow",
        @YamlComment("Also applies to private messages (/msg and /reply). Alerts never repeat the text of one.")
        val messages: Boolean = true,
        @YamlComment("Characters allowed on top of the basic ones, written together: \"éñü\" for accents.")
        val allow: String = "",
    ) {
        /** Enforcement action taken when disallowed characters are detected. */
        enum class Action { ALLOW, ALERT, STRIP, BLOCK }

        /** [mode] as an [Action]; allow when it isn't one of the four (reload says so). */
        val action: Action get() = Action.entries.firstOrNull { it.name.equals(mode.trim(), ignoreCase = true) } ?: Action.ALLOW
        val known: Boolean get() = Action.entries.any { it.name.equals(mode.trim(), ignoreCase = true) }
    }

    /** Nickname storage, length limit, and uniqueness settings. */
    @Serializable
    data class Nickname(
        @YamlComment("Turns /nickname and the stored nicknames off. Command registration applies on restart.")
        val enable: Boolean = true,
        @YamlComment("sync to the database if using anything but sqlite", "false keeps nicknames in a local nicknames.db next to this config. Needs a restart.")
        val remote: Boolean = false,
        @YamlComment("Max visible characters (formatting tags don't count); clamped to the 64 the database stores.")
        @SerialName("max-length")
        val maxLength: Int = 16,
        @YamlComment("Reject nicknames already used by another player's nickname or real name.")
        val unique: Boolean = true,
    )

    /** Per-command toggles controlling whether XaliChat claims and registers plain (non-`x`) command aliases. */
    @Serializable
    data class CommandOverrides(
        @YamlComment("/chat")
        val chat: Boolean = true,
        @YamlComment("/message, /msg, /pm, /tell, /t, /whisper, /w")
        val message: Boolean = true,
        @YamlComment("/reply, /r")
        val reply: Boolean = true,
        @YamlComment("/spam")
        val spam: Boolean = true,
        @YamlComment("/ignore")
        val ignore: Boolean = true,
        @YamlComment("/silence")
        val silence: Boolean = true,
        @YamlComment("/msgtoggle, /pmtoggle, /togglemsg, /togglepm")
        val msgtoggle: Boolean = true,
        @YamlComment("/commandspy")
        val commandspy: Boolean = true,
        @YamlComment("/socialspy")
        val socialspy: Boolean = true,
        @YamlComment("/chatlog")
        val chatlog: Boolean = true,
        @YamlComment("/broadcast, /bcast, /bc")
        val broadcast: Boolean = true,
        @YamlComment("/gbroadcast, /gbcast, /gbc")
        val gbroadcast: Boolean = true,
        @YamlComment("/announce, /ann")
        val announce: Boolean = true,
        @YamlComment("/gannounce, /gann")
        val gannounce: Boolean = true,
        @YamlComment("/nickname, /nick")
        val nickname: Boolean = true,
    ) {
        fun isEnabled(overrideKey: String): Boolean = when (overrideKey) {
            "chat" -> chat
            "message" -> message
            "reply" -> reply
            "spam" -> spam
            "ignore" -> ignore
            "silence" -> silence
            "msgtoggle" -> msgtoggle
            "commandspy" -> commandspy
            "socialspy" -> socialspy
            "chatlog" -> chatlog
            "broadcast" -> broadcast
            "gbroadcast" -> gbroadcast
            "announce" -> announce
            "gannounce" -> gannounce
            "nickname" -> nickname
            else -> true
        }
    }

    /** The shared database settings, plus the name this server goes by in the servers table. */
    @Serializable
    data class Database(
        @YamlComment("Database types: sqlite, mariadb or mysql. Use mariadb for MariaDB: it has its own driver.")
        override val type: String = "sqlite",
        @YamlComment("Prepended to every table name: letters, digits and underscores. Needs a restart; a new prefix means new, empty tables.")
        @SerialName("table-prefix")
        override val tablePrefix: String = "xalichat_",
        @YamlComment("This server's row in the servers table that log rows link to. Use a different name on each server sharing a database.")
        @SerialName("server-name")
        val serverName: String = "server",
        override val sqlite: DatabaseConfig.Sqlite = DatabaseConfig.Sqlite("xalichat.db"),
        @YamlComment("MariaDB/MySQL connection settings")
        override val mysql: DatabaseConfig.Mysql = DatabaseConfig.Mysql(database = "xalichat"),
    ) : DatabaseSettings

    /** Interactive chat token toggles, configurable placeholder lists, snapshot replacements, and custom replacements. */
    @Serializable(with = InteractiveChatSerializer::class)
    data class InteractiveChat(
        val enable: Boolean = true,
        @SerialName("private-messages")
        val privateMessages: Boolean = true,
        val item: TokenEntry = defaultItem(),
        val inventory: SnapshotTokenEntry = defaultInventory(),
        @SerialName("ender-chest")
        val enderChest: SnapshotTokenEntry = defaultEnderChest(),
        val ping: TokenEntry = defaultPing(),
        val custom: Map<String, CustomEntry> = emptyMap(),
    ) {
        /** Common settings shared by every interactive chat entry. */
        interface PlaceholderEntry {
            val enable: Boolean
            val placeholders: List<String>
            val activePlaceholders: List<String>
            val isActive: Boolean
        }

        /** Target matched by a configured interactive chat placeholder: either a built-in token or a custom entry key. */
        sealed interface MatchTarget {
            data class Builtin(val token: Interactives.Token) : MatchTarget
            data class Custom(val key: String) : MatchTarget
        }

        /** Settings for a built-in token whose rendered text is computed from live state (`item`, `ping`). */
        @Serializable
        data class TokenEntry(
            override val enable: Boolean = true,
            override val placeholders: List<String> = [],
        ) : PlaceholderEntry {
            /** Active non-blank, deduplicated placeholders when enabled, or empty when disabled. */
            @Transient
            override val activePlaceholders: List<String> =
                if (!enable) [] else placeholders.filter { it.isNotBlank() }.distinct()

            /** Whether this token type is enabled and has at least one non-blank placeholder. */
            override val isActive: Boolean get() = activePlaceholders.isNotEmpty()
        }

        /** Settings for a clickable snapshot token (`inventory`, `ender-chest`) with a configurable display [replacement]. */
        @Serializable
        data class SnapshotTokenEntry(
            override val enable: Boolean = true,
            override val placeholders: List<String> = [],
            val replacement: String = "",
        ) : PlaceholderEntry {
            /** Active non-blank, deduplicated placeholders when enabled, or empty when disabled. */
            @Transient
            override val activePlaceholders: List<String> =
                if (!enable) [] else placeholders.filter { it.isNotBlank() }.distinct()

            /** Whether this token type is enabled and has at least one non-blank placeholder. */
            override val isActive: Boolean get() = activePlaceholders.isNotEmpty()
        }

        /** Settings for a custom interactive chat placeholder replacement. */
        @Serializable
        data class CustomEntry(
            override val enable: Boolean = true,
            override val placeholders: List<String> = [],
            val replacement: String = "",
            val permission: String = "",
        ) : PlaceholderEntry {
            /** Active non-blank, deduplicated placeholders when enabled and [replacement] is non-blank. */
            @Transient
            override val activePlaceholders: List<String> =
                if (!enable || replacement.isBlank()) [] else placeholders.filter { it.isNotBlank() }.distinct()

            /** Whether this custom entry is enabled, has a non-blank replacement, and has at least one placeholder. */
            override val isActive: Boolean get() = activePlaceholders.isNotEmpty()
        }

        /** Returns the entry for built-in [token]. */
        operator fun get(token: Interactives.Token): PlaceholderEntry = when (token) {
            Interactives.Token.ITEM -> item
            Interactives.Token.INVENTORY -> inventory
            Interactives.Token.ENDER -> enderChest
            Interactives.Token.PING -> ping
        }

        /** Whether both the master switch and [token]'s entry are enabled with at least one non-blank placeholder. */
        fun isEnabled(token: Interactives.Token): Boolean = enable && get(token).isActive

        /** Whether interactive chat is enabled and at least one built-in or custom entry has active placeholders. */
        val anyEnabled: Boolean
            get() = enable && (
                item.isActive || inventory.isActive || enderChest.isActive || ping.isActive ||
                    custom.values.any { it.isActive }
                )

        /** Whether any of the Discord-renderable visual tokens (item, inventory, ender chest) is active. */
        val anyVisualEnabled: Boolean
            get() = enable && (item.isActive || inventory.isActive || enderChest.isActive)

        /**
         * Compiled placeholder-to-target lookup ordered longest-placeholder-first so overlapping placeholders
         * always match the longest literal in a single pass. Built-in tokens in [Interactives.Token.entries] order
         * take precedence over [custom] entries if the exact same literal is configured twice.
         */
        @Transient
        val placeholderMap: LinkedHashMap<String, MatchTarget> = buildPlaceholderMap()

        /** Duplicate placeholders configured across multiple enabled built-in or custom entries. */
        @Transient
        val duplicatePlaceholders: List<String> = findDuplicatePlaceholders()

        /** Single-pass regex matching any active placeholder across all enabled entries, or null when none are active. */
        @Transient
        val combinedPattern: Pattern? = if (placeholderMap.isEmpty()) null else buildCombinedPattern(placeholderMap.keys)

        private fun buildPlaceholderMap(): LinkedHashMap<String, MatchTarget> {
            val map = LinkedHashMap<String, MatchTarget>()
            if (!enable) return map
            val unique = LinkedHashMap<String, MatchTarget>()
            for (token in Interactives.Token.entries) {
                val target = MatchTarget.Builtin(token)
                for (placeholder in get(token).activePlaceholders) {
                    unique.putIfAbsent(placeholder, target)
                }
            }
            for ([key, entry] in custom) {
                val target = MatchTarget.Custom(key)
                for (placeholder in entry.activePlaceholders) {
                    unique.putIfAbsent(placeholder, target)
                }
            }
            unique.entries
                .sortedByDescending { it.key.length }
                .forEach { [placeholder, target] -> map[placeholder] = target }
            return map
        }

        private fun findDuplicatePlaceholders(): List<String> {
            if (!enable) return []
            val seen = HashSet<String>()
            val dupes = LinkedHashSet<String>()
            for (token in Interactives.Token.entries) {
                for (placeholder in get(token).activePlaceholders) {
                    if (!seen.add(placeholder)) dupes.add(placeholder)
                }
            }
            for (entry in custom.values) {
                for (placeholder in entry.activePlaceholders) {
                    if (!seen.add(placeholder)) dupes.add(placeholder)
                }
            }
            return dupes.toList()
        }

        companion object {
            val DEFAULT_ITEM_PLACEHOLDERS: List<String> = ["[item]", "[i]", "[hand]"]
            val DEFAULT_INVENTORY_PLACEHOLDERS: List<String> = ["[inv]", "[inventory]"]
            val DEFAULT_ENDER_CHEST_PLACEHOLDERS: List<String> = ["[ender]", "[ec]", "[enderchest]"]
            val DEFAULT_PING_PLACEHOLDERS: List<String> = ["[ping]"]

            const val DEFAULT_INVENTORY_REPLACEMENT: String = "&b&n[Inventory]"
            const val DEFAULT_ENDER_CHEST_REPLACEMENT: String = "&b&n[Ender Chest]"

            fun defaultItem(): TokenEntry = TokenEntry(enable = true, placeholders = DEFAULT_ITEM_PLACEHOLDERS)
            fun defaultInventory(): SnapshotTokenEntry = SnapshotTokenEntry(
                enable = true,
                placeholders = DEFAULT_INVENTORY_PLACEHOLDERS,
                replacement = DEFAULT_INVENTORY_REPLACEMENT,
            )
            fun defaultEnderChest(): SnapshotTokenEntry = SnapshotTokenEntry(
                enable = true,
                placeholders = DEFAULT_ENDER_CHEST_PLACEHOLDERS,
                replacement = DEFAULT_ENDER_CHEST_REPLACEMENT,
            )
            fun defaultPing(): TokenEntry = TokenEntry(enable = true, placeholders = DEFAULT_PING_PLACEHOLDERS)

            /** Builds a single-pass alternation [Pattern] matching any of [placeholders] literally, longest-first. */
            fun buildCombinedPattern(placeholders: Collection<String>): Pattern {
                val sorted = placeholders.sortedByDescending { it.length }
                val expr = sorted.joinToString("|") { Pattern.quote(it) }
                return Pattern.compile(expr)
            }
        }
    }

    companion object {
        /** Current `config.yml` schema version. Bump when adding a new step to [ConfigMigration]. */
        const val CURRENT_CONFIG_VERSION = 2
    }
}

@Serializable
private data class InteractiveChatEncode(
    @YamlComment("Master switch for all interactive chat tokens. Individual types can also be toggled below.")
    val enable: Boolean = true,
    @YamlComment(
        "Allow interactive chat tokens in private messages (/msg, /reply).",
        "Cross-server private messages expand item, ping, and custom tokens; inventory and ender-chest snapshots are same-server only.",
    )
    @SerialName("private-messages")
    val privateMessages: Boolean = true,
    @YamlComment("Shows the item in the player's main hand (permission: xalichat.interactive.item).")
    val item: MainConfig.InteractiveChat.TokenEntry = MainConfig.InteractiveChat.defaultItem(),
    @YamlComment(
        "Opens a read-only snapshot of the player's inventory (permission: xalichat.interactive.inventory).",
        "replacement supports colors, MiniMessage, {player}, {placeholder}, and PlaceholderAPI placeholders.",
    )
    val inventory: MainConfig.InteractiveChat.SnapshotTokenEntry = MainConfig.InteractiveChat.defaultInventory(),
    @YamlComment(
        "Opens a read-only snapshot of the player's ender chest (permission: xalichat.interactive.ender).",
        "replacement supports colors, MiniMessage, {player}, {placeholder}, and PlaceholderAPI placeholders.",
    )
    @SerialName("ender-chest")
    val enderChest: MainConfig.InteractiveChat.SnapshotTokenEntry = MainConfig.InteractiveChat.defaultEnderChest(),
    @YamlComment("Shows the player's latency in milliseconds (permission: xalichat.interactive.ping).")
    val ping: MainConfig.InteractiveChat.TokenEntry = MainConfig.InteractiveChat.defaultPing(),
    @YamlComment(
        "Custom named replacements (key -> { enable, placeholders, replacement, permission }).",
        "Leave permission empty to allow everyone. replacement supports colors, MiniMessage (<hover>, <click>),",
        "{player}, {placeholder}, and PlaceholderAPI placeholders.",
        "Example:",
        "  pos:",
        "    enable: true",
        "    placeholders: [\"[pos]\", \"[coords]\"]",
        "    replacement: \"&a[%player_x%, %player_y%, %player_z%]\"",
        "    permission: \"xalichat.interactive.custom.pos\"",
    )
    val custom: Map<String, MainConfig.InteractiveChat.CustomEntry> = emptyMap(),
)

@Serializable
private data class InteractiveChatDecode(
    val enable: Boolean = true,
    @SerialName("private-messages")
    val privateMessages: Boolean = true,
    val item: TokenEntryDecode? = null,
    val inventory: SnapshotEntryDecode? = null,
    @SerialName("ender-chest")
    val enderChest: SnapshotEntryDecode? = null,
    val ping: TokenEntryDecode? = null,
    val custom: Map<String, CustomEntryDecode>? = null,
) {
    @Serializable
    data class TokenEntryDecode(
        val enable: Boolean = true,
        val placeholders: List<String?>? = null,
        // Legacy fallback in case a file used the earlier key name.
        val replacements: List<String?>? = null,
    ) {
        fun resolve(defaultPlaceholders: List<String>): MainConfig.InteractiveChat.TokenEntry =
            MainConfig.InteractiveChat.TokenEntry(
                enable = enable,
                placeholders = (placeholders ?: replacements)?.map { it.orEmpty() } ?: defaultPlaceholders,
            )
    }

    @Serializable
    data class SnapshotEntryDecode(
        val enable: Boolean = true,
        val placeholders: List<String?>? = null,
        val replacements: List<String?>? = null,
        val replacement: String? = null,
    ) {
        fun resolve(defaultPlaceholders: List<String>, defaultReplacement: String): MainConfig.InteractiveChat.SnapshotTokenEntry =
            MainConfig.InteractiveChat.SnapshotTokenEntry(
                enable = enable,
                placeholders = (placeholders ?: replacements)?.map { it.orEmpty() } ?: defaultPlaceholders,
                replacement = replacement ?: defaultReplacement,
            )
    }

    @Serializable
    data class CustomEntryDecode(
        val enable: Boolean = true,
        val placeholders: List<String?> = [],
        val replacement: String = "",
        val permission: String = "",
    ) {
        fun resolve(): MainConfig.InteractiveChat.CustomEntry =
            MainConfig.InteractiveChat.CustomEntry(
                enable = enable,
                placeholders = placeholders.map { it.orEmpty() },
                replacement = replacement,
                permission = permission,
            )
    }
}

/**
 * Serializer for [MainConfig.InteractiveChat] that emits the structured YAML mapping with comments on encode,
 * while accepting both the structured mapping and the legacy `interactive-chat: true|false` boolean scalar on decode.
 */
@OptIn(InternalSerializationApi::class)
object InteractiveChatSerializer : KSerializer<MainConfig.InteractiveChat> {
    private val encodeSerializer = InteractiveChatEncode.serializer()
    private val decodeSerializer = InteractiveChatDecode.serializer()
    override val descriptor: SerialDescriptor = buildSerialDescriptor("InteractiveChat", SerialKind.CONTEXTUAL)

    override fun serialize(encoder: Encoder, value: MainConfig.InteractiveChat) {
        encodeSerializer.serialize(
            encoder,
            InteractiveChatEncode(
                enable = value.enable,
                privateMessages = value.privateMessages,
                item = value.item,
                inventory = value.inventory,
                enderChest = value.enderChest,
                ping = value.ping,
                custom = value.custom,
            ),
        )
    }

    override fun deserialize(decoder: Decoder): MainConfig.InteractiveChat = when (decoder) {
        is YamlInput -> when (val node = decoder.node) {
            is YamlScalar -> MainConfig.InteractiveChat(enable = node.toBoolean())
            is YamlNull -> MainConfig.InteractiveChat()
            is YamlMap -> fromDecode(decoder.yaml.decodeFromYamlNode(decodeSerializer, node))
            else -> throw SerializationException("interactive-chat must be a boolean or a mapping of token settings")
        }
        else -> fromDecode(decodeSerializer.deserialize(decoder))
    }

    private fun fromDecode(decoded: InteractiveChatDecode): MainConfig.InteractiveChat = MainConfig.InteractiveChat(
        enable = decoded.enable,
        privateMessages = decoded.privateMessages,
        item = decoded.item?.resolve(MainConfig.InteractiveChat.DEFAULT_ITEM_PLACEHOLDERS) ?: MainConfig.InteractiveChat.defaultItem(),
        inventory = decoded.inventory?.resolve(
            MainConfig.InteractiveChat.DEFAULT_INVENTORY_PLACEHOLDERS,
            MainConfig.InteractiveChat.DEFAULT_INVENTORY_REPLACEMENT,
        ) ?: MainConfig.InteractiveChat.defaultInventory(),
        enderChest = decoded.enderChest?.resolve(
            MainConfig.InteractiveChat.DEFAULT_ENDER_CHEST_PLACEHOLDERS,
            MainConfig.InteractiveChat.DEFAULT_ENDER_CHEST_REPLACEMENT,
        ) ?: MainConfig.InteractiveChat.defaultEnderChest(),
        ping = decoded.ping?.resolve(MainConfig.InteractiveChat.DEFAULT_PING_PLACEHOLDERS) ?: MainConfig.InteractiveChat.defaultPing(),
        custom = decoded.custom?.mapValues { it.value.resolve() }.orEmpty(),
    )
}
