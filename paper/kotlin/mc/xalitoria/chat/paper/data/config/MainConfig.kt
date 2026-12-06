package mc.xalitoria.chat.paper.data.config

import com.charleskorn.kaml.YamlComment
import com.xalitoria.util.config.DatabaseConfig
import com.xalitoria.util.config.DatabaseSettings
import com.xalitoria.util.redis.RedisConfig
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** Root `config.yml` model for XaliChat on Paper. */
@Serializable
data class MainConfig(
    val debug: Boolean = false,
    val language: String = "en-us",
    @YamlComment(
        "Placeholders: {player}, {message}",
        "{vault_prefix}, {vault_suffix}, {vault_group} and PlaceholderAPI placeholders are supported.",
    )
    @SerialName("chat-format")
    val chatFormat: String = "<{player}> {message}",
    @YamlComment("Expands [item], [inv], [ender] and [ping] in chat into hoverable or clickable components. Applies on reload.")
    @SerialName("interactive-chat")
    val interactiveChat: Boolean = true,
    @YamlComment(
        "ProtocolLib packet listeners: chat signing, colored tab list/scoreboard/signs/etc. Applies on reload.",
        "Disable if a ProtocolLib conflict or bug needs ruling out without removing the plugin.",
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
}
