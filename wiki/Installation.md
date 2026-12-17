# Installation

This page shows how to install XaliChat on a single Paper or Folia server, link servers behind Velocity, set up a database, and build from source.

## Requirements

- **Java 25** on Paper, Folia, and Velocity (both the Paper and Velocity jars require Java 25).
- **Paper or Folia `26.1+`**.
- **Velocity `4.x`** (optional; needed for cross-server `/msg`, global broadcasts, global announcements, proxy command logs, and proxy-hosted Plan/XaliStaff logs).

### Plugin Dependencies

| Plugin | Required | Role |
|---|---|---|
| [PlaceholderAPI](https://hangar.papermc.io/HelpChat/PlaceholderAPI) | **Yes** | Fills placeholders in `chat-format`, private messages, spy formats, interactive tags, and announcements. |
| [SignedVelocity](https://modrinth.com/plugin/signedvelocity) | **Yes** | Keeps signed chat working behind Velocity. |
| [PacketEvents](https://modrinth.com/plugin/packetevents) | No | Formats colors in tab lists, scoreboards, boss bars, titles, items, and entity names (`protocolor`). Used first if ProtocolLib is also installed. |
| [ProtocolLib](https://github.com/dmulloy2/ProtocolLib/releases) | No | Backup packet plugin for `protocolor` when PacketEvents is not installed. |
| [Vault](https://www.spigotmc.org/resources/vault.34315/) or [VaultUnlocked](https://modrinth.com/plugin/vaultunlocked) | No | Adds `{vault_prefix}`, `{vault_suffix}`, and `{vault_group}` in `chat-format`. |
| [DiscordSRV-Ascension](https://github.com/DiscordSRV/Ascension) (3.0) | No | Bridges chat to Discord and sends rendered PNG previews for `[item]`, `[inv]`, and `[ender]`. |
| [Plan (Player Analytics)](https://github.com/plan-player-analytics/Plan) | No | Shows chat, command, and private message stats on Plan pages and hosts `/xalichat`. |
| [Nexo](https://polymart.org/product/6901/nexo) | No | Expands `<glyph:...>` and `<shift:...>` tags, keeps custom chat glyphs safe, and supplies resource pack textures for Discord previews. |
| [SuperVanish](https://www.spigotmc.org/resources/supervanish-be-invisible.1331/) or [PremiumVanish](https://www.spigotmc.org/resources/premiumvanish-stay-hidden-bungee-velocity-support.14404/) | No | Hides vanished players from `/msg` and tab completion. On Velocity, PremiumVanish filters cross-server tab completion and messages per viewer. |
| [XaliFriends](https://wiki.xalitoria.com/xali-friends/) | No | Lets players block private messages from non-friends. |
| XaliStaff | No | Sends spy lines into dedicated client-mod tabs and adds chat logs to staff history search on Velocity. |
| [EssentialsX](https://essentialsx.net/downloads.html) | No | Handles `/nickname` automatically when installed. Plain command aliases are claimed by XaliChat unless turned off in `command-overrides`. |
| [CMI](https://www.spigotmc.org/resources/cmi-298-commands-insane-kits-portals-essentials-economy-mysql-sqlite-much-more.3742/) | No | Handles `/nickname` when EssentialsX is not installed. |

## Paper / Folia Installation

1. Download `xali-chat-<version>-paper.jar` from [Releases](https://github.com/Xalitoria/xali-chat/releases) or build it from source.
2. Put **PlaceholderAPI**, **SignedVelocity**, and `xali-chat-<version>-paper.jar` into each server's `plugins/` folder.
3. Start the server. The first startup creates:
   - `plugins/XaliChat/config.yml`
   - `plugins/XaliChat/language/en-us.yml`
   - `plugins/XaliChat/announcements.yml`
   - `plugins/XaliChat/xalichat.db` (default local SQLite database)

> [!NOTE]
> Paper automatically downloads XaliChat's runtime libraries (such as database drivers and Redis support) on the first startup. Make sure the server has internet access the first time it starts.

## Velocity Proxy Setup

Install the Velocity jar if you want cross-server `/msg` and `/reply`, network-wide tab completion, `/xgbroadcast`, `/xgannounce`, proxy command logs, `/xalichatv greload`, or proxy-hosted Plan and XaliStaff logs.

> [!IMPORTANT]
> Your network must use Velocity **modern forwarding** (the secure player-info mode where Velocity and Paper share one secret key). Legacy BungeeCord forwarding is not supported.

1. Put `xali-chat-<version>-velocity.jar` into Velocity's `plugins/` folder.
2. Make sure Velocity and every Paper server share the exact same modern forwarding secret:

   **File:** `velocity.toml`
   ```toml
   # Turn on modern forwarding so Velocity and Paper share one secret key
   player-info-forwarding-mode = "modern"
   forwarding-secret-file = "forwarding.secret"
   ```

   *(You can also pass the secret with the `VELOCITY_FORWARDING_SECRET` environment variable.)*

   **File:** `config/paper-global.yml`
   ```yaml
   proxies:
     velocity:
       enabled: true
       # Must match Velocity's forwarding secret exactly
       secret: "your-exact-forwarding-secret"
   ```

3. Start the proxy. On its first start, Velocity downloads and checks its helper libraries into `plugins/xalichat/libraries/` and creates:
   - `plugins/xalichat/config.yml`
   - `plugins/xalichat/announcements.yml` (master file with two disabled examples)
4. In each Paper server's `plugins/XaliChat/config.yml`, set `database.server-name` to match that server's exact name in `velocity.toml`.
5. **Quick 2-server test**: Join Server A with one account and Server B with another, then run `/msg <player> hello` and `/xgbroadcast Test`. If both arrive, your Velocity relay is working!

> [!NOTE]
> Velocity needs internet access once on its first start so it can download `plugins/xalichat/libraries/`. Later starts work offline.

> [!IMPORTANT]
> Proxy messages are signed with Velocity's forwarding secret and expire after 60 seconds. Keep system clocks synced with NTP (automatic network clock sync) on Velocity and every Paper server so messages are never dropped.

### Optional Redis Setup

Want `announcements.yml` to sync automatically across every server and Velocity — even when a server is empty — and cut down Plan database checks? Set matching `redis` settings on Velocity and every Paper server. See [Configuration](Configuration#redis) and [Announcements and Network](Announcements-and-Network#how-announcements-sync-with-redis).

## Database Setup

Choose SQLite (a single local file) for one server, or MariaDB/MySQL (a shared database server) for a multi-server network.

### SQLite

XaliChat uses SQLite out of the box with no extra setup. Everything — including nicknames when EssentialsX and CMI are not installed — stays inside `plugins/XaliChat/xalichat.db`:

**File:** `plugins/XaliChat/config.yml`
```yaml
database:
  type: "sqlite"              # Local database file (no database server needed)
  table-prefix: "xalichat_"   # Prefix added to every table name
  server-name: "survival"     # Name shown in logs and Plan
  sqlite:
    filename: "xalichat.db"   # File stored inside plugins/XaliChat/
```

### MariaDB / MySQL

On a multi-server network, use **MariaDB** or **MySQL** so ignores, personal silence settings, logs, and optional nicknames are shared across servers. Always replace placeholder passwords like `"change-me"` with a strong password of your own.

Paper servers need full table permissions (`CREATE`, `ALTER`, `SELECT`, `INSERT`, `UPDATE`, `DELETE`) so they can create and upgrade XaliChat's tables:

**File:** `plugins/XaliChat/config.yml`
```yaml
database:
  type: "mariadb"             # Use "mariadb" for MariaDB, or "mysql" for MySQL
  table-prefix: "xalichat_"   # Must match on all servers and Velocity
  server-name: "survival"     # Unique name matching velocity.toml
  mysql:
    host: "db.example.com"    # Database server address
    port: 3306                # Default MariaDB/MySQL port
    database: "xalichat"      # Database name
    username: "xalichat"      # Account with table-creation and read/write permissions
    password: "change-me"     # Replace with your own strong password
    use-ssl: false            # Set true to require encrypted TLS connections
    pool-size: 10             # Maximum open database connections
```

If Plan's web server or XaliStaff history runs on Velocity, point Velocity at the same XaliChat database (not Plan's database). Velocity only reads logs, so a read-only (`SELECT`) database account is enough:

**File:** `plugins/xalichat/config.yml`
```yaml
database:
  type: "mariadb"
  table-prefix: "xalichat_"
  mysql:
    host: "db.example.com"
    port: 3306
    database: "xalichat"
    username: "xalichat_ro"   # Read-only (SELECT) account is enough on Velocity
    password: "change-me"     # Replace with your own strong password
    use-ssl: false
    pool-size: 3
```

### Database Rules

> [!WARNING]
> Always set `database.type: "mariadb"` for MariaDB and `"mysql"` for MySQL. Using `"mysql"` against MariaDB 11+ breaks table setup and stops the plugin from starting.

- **`server-name`**: Give each server a unique name that matches `velocity.toml` and Plan.
- **`table-prefix`**: Use letters, numbers, and underscores only (`[A-Za-z0-9_]*`). This setting only applies on startup — changing it creates a fresh set of empty tables after a restart.
- **Tables created**: `<prefix>servers`, `<prefix>chat_log`, `<prefix>message_log`, `<prefix>command_log`, `<prefix>ignore`, `<prefix>setting`, and `<prefix>nickname`.
- **Nicknames**: With SQLite, nicknames stay inside your main `xalichat.db` file. With MariaDB/MySQL, nicknames stay local in a separate `plugins/XaliChat/nicknames.db` file by default (`nickname.remote: false`) unless EssentialsX or CMI handles them. Set `nickname.remote: true` and restart to share nicknames in MariaDB/MySQL.
- **Upgrade order**: Velocity only reads from the database and never creates or changes tables. Always start or upgrade at least one Paper server before starting Velocity after an update.

## Building from Source

XaliChat builds with Gradle 9.9.4, Kotlin 2.5.0, and Java 25. See [build.gradle.kts](https://github.com/Xalitoria/xali-chat/blob/main/build.gradle.kts) for build settings.

> [!NOTE]
> The Paper module compiles against **DiscordSRV-Ascension 3.0** (`com.discordsrv:discordsrv-api:3.0.0-SNAPSHOT`), which is not on a public Maven repository. Clone [DiscordSRV/Ascension](https://github.com/DiscordSRV/Ascension) and publish its API to your local Maven cache first:
>
> ```bash
> ./gradlew :api:publishToMavenLocal
> ```

Clone the repository and build both plugin jars:

```bash
git clone https://github.com/Xalitoria/xali-chat.git
cd xali-chat
./gradlew :paper:shadowJar :velocity:shadowJar
```

Built jars are saved to:
- `build/libs/xali-chat-<version>-paper.jar`
- `build/libs/xali-chat-<version>-velocity.jar`

Run unit tests without starting a server:

```bash
./gradlew test
```

Start a local Paper/Folia test server or Velocity proxy:

```bash
./gradlew :paper:runServer
./gradlew :velocity:runProxy
```

### Repository Modules

| Module | Output | Role |
|---|---|---|
| `paper/` | `xali-chat-<version>-paper.jar` | Paper/Folia plugin (includes `common/` and `api/`). |
| `velocity/` | `xali-chat-<version>-velocity.jar` | Velocity relay, master announcements, and proxy Plan/XaliStaff log reader (includes `common/`). |
| `api/` | `net.xalitoria.chat:api` | Java/Bukkit-only public API (MPL-2.0) for other Paper plugins to filter private messages and check cross-server online players. |
| `common/` | *(bundled)* | Shared network messages, announcement sync, spy priority rules, and log tables. |

## Removal

Delete `xali-chat-<version>-paper.jar` from Paper/Folia and `xali-chat-<version>-velocity.jar` from Velocity. Your folders (`plugins/XaliChat/`, `plugins/xalichat/`) and database tables stay untouched. Other plugins with optional XaliChat hooks (like [XaliFriends](https://wiki.xalitoria.com/xali-friends/)) keep working normally without it.
