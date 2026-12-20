package mc.xalitoria.chat.velocity

import com.charleskorn.kaml.Yaml
import com.charleskorn.kaml.YamlComment
import com.charleskorn.kaml.YamlConfiguration
import com.xalitoria.util.redis.RedisConfig
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

/** `plugins/xalichat/config.yml` on the proxy. */
@Serializable
data class ProxyConfig(
    @YamlComment("Log what the relay does in more detail.")
    val debug: Boolean = false,
    @SerialName("tab-completion")
    @YamlComment("The player names every server tab-completes for /msg, taken from everyone on the proxy.")
    val tabCompletion: TabCompletion = TabCompletion(),
    @SerialName("cross-server-messages")
    @YamlComment("/msg and /reply between players on different servers.")
    val crossServerMessages: CrossServerMessages = CrossServerMessages(),
    @YamlComment("Where announcements are shared with the servers. The same host and prefix as theirs. Reconnects on /xalichatv reload.")
    val redis: RedisConfig = RedisConfig(prefix = "xalichat"),
    @YamlComment("Tells the servers when this proxy's log page has something new to read, and hears the same from them. Needs redis.enable.")
    @SerialName("log-pings")
    val logPings: Boolean = true,
    @YamlComment("The chat log page in Plan, when Plan's web server runs on this proxy.")
    val plan: Plan = Plan(),
    @YamlComment("What XaliChat tells XaliStaff's search about the past, when XaliStaff is on this proxy.")
    val staff: Staff = Staff(),
    @YamlComment(
        "The database the servers write their logs to, which the log page reads. The same settings as the servers' config.yml",
        "(not their server-name). It is only read from, so a user that may only SELECT will do. A restart is needed for a new prefix; the rest is read again by /xalichatv reload.",
    )
    val database: Database = Database(),
) {
    /** Plan web-dashboard log page toggles on Velocity. */
    @Serializable
    data class Plan(
        @YamlComment("Serves the searchable log page at /xalichat on Plan's web server and puts it in XaliChat's card on Plan's plugin pages. Plan's login must be on, and a Plan user needs the xalichat.log permission.")
        val page: Boolean = true,
        @YamlComment("Whether Plan users with xalichat.messages may read private messages. Only servers with logging.messages.enable log them.")
        val messages: Boolean = true,
    )

    /** XaliStaff chat-history search provider toggles on Velocity. */
    @Serializable
    data class Staff(
        @YamlComment("Lets staff with the staff tools search the chat and command log from the mod's chat search (the same database as the log page). They need xalichat.log on the proxy to be shown it.")
        val history: Boolean = true,
        @YamlComment("Whether private messages are in it too, for staff with xalichat.messages. Only servers with logging.messages.enable log them.")
        val messages: Boolean = true,
    )

    /** Read-only database connection settings for querying shared chat/command/message logs from Velocity. */
    @Serializable
    data class Database(
        @YamlComment("Database types: sqlite, mariadb or mysql. Use mariadb for MariaDB: it has its own driver. Servers sharing a network use one of the two server types; sqlite is a file next to the proxy.")
        val type: String = "mariadb",
        @SerialName("table-prefix")
        @YamlComment("As on the servers: letters, digits and underscores.")
        val tablePrefix: String = "xalichat_",
        val sqlite: Sqlite = Sqlite(),
        @YamlComment("MariaDB/MySQL connection settings")
        val mysql: Mysql = Mysql(),
    ) {
        /** SQLite database file settings. */
        @Serializable
        data class Sqlite(val filename: String = "xalichat.db")

        /** MariaDB/MySQL connection settings. */
        @Serializable
        data class Mysql(
            val host: String = "localhost",
            val port: Int = 3306,
            val database: String = "xalichat",
            val username: String = "root",
            val password: String = "",
            @SerialName("use-ssl")
            val useSsl: Boolean = false,
            @SerialName("pool-size")
            @YamlComment("Connections kept open for the log page; a few are plenty.")
            val poolSize: Int = 3,
        )
    }

    /** Cross-server `/msg` and `/reply` relay rules. */
    @Serializable
    data class CrossServerMessages(
        @YamlComment("false stops them for every server. A server's own config.yml can switch them off for just that server.")
        val enable: Boolean = true,
        @YamlComment(
            "Servers that take part: names as in velocity.toml, with * and ? wildcards (skyblock-*).",
            "Empty means every server. A message needs both the sender's server and the receiver's to be listed.",
        )
        val servers: List<String> = [],
    )

    /** Proxy-wide player-list broadcast and debounce settings for `/msg` tab completion. */
    @Serializable
    data class TabCompletion(
        @YamlComment("false stops sending the player list.")
        val enable: Boolean = true,
        @YamlComment("Milliseconds to wait after a join, leave or vanish before sending, so a burst of them sends one list.")
        val debounce: Long = 500,
    )

    companion object {
        private val yaml = Yaml(configuration = YamlConfiguration(strictMode = false, encodeDefaults = true))

        /**
         * Reads [file]; one that is not there is written with the defaults, and one that is there is never written, so what the admin put in it stays.
         * A file that doesn't parse is left as it is, and the defaults are used.
         */
        fun load(file: Path): ProxyConfig {
            val config = try {
                if (file.exists()) yaml.decodeFromString(serializer(), file.readText()) else ProxyConfig()
            } catch (e: Exception) {
                throw IllegalStateException("config.yml doesn't parse, so the defaults are used", e)
            }
            if (!file.exists()) file.writeText(yaml.encodeToString(serializer(), config))
            return config
        }
    }
}
