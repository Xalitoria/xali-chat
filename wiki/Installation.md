# Installation

This page covers installing XaliChat on a standalone Paper or Folia server, connecting multiple servers through Velocity, setting up a shared database, and building from source.

## Requirements

- **Java 25** for Paper/Folia servers (`chat/common` targets Java 17 so Velocity proxies running Java 17+ are supported).
- **Paper or Folia `26.1+`** (`api-version: 26.1`, `folia-supported: true`).
- **Velocity `4.x`** (optional, required for cross-server messaging, global broadcasts/announcements, proxy command logging, and proxy-hosted Plan/XaliStaff logs).

### Plugin Dependencies

| Plugin | Required | Purpose |
|---|---|---|
| PlaceholderAPI | **Yes** | Resolves placeholders in chat formats, private messages, spy formats, interactive chat replacements, and announcements. |
| SignedVelocity | **Yes** | Preserves signed chat functionality behind Velocity proxies. |
| PacketEvents | No | Packet-level color re-formatting (`protocolor`) for tab list, scoreboard, boss bars, titles, items, and entity names. Preferred over ProtocolLib when both are installed. |
| ProtocolLib | No | Fallback packet backend for `protocolor` when PacketEvents is absent. |
| Vault / VaultUnlocked | No | Supplies `{vault_prefix}`, `{vault_suffix}`, and `{vault_group}` for `chat-format`. |
| DiscordSRV-Ascension (3.0) | No | Bridges game and Discord chat and attaches rendered Minecraft PNG embeds for `[item]`, `[inv]`, and `[ender]`. |
| Plan (Player Analytics) | No | Displays chat/command/PM metrics on player/server/network pages and serves the searchable `/xalichat` web log page. |
| Nexo | No | Expands `<glyph:...>` and `<shift:...>` tags, preserves decorated chat glyphs, and feeds live resource pack assets to Discord PNG embeds. |
| SuperVanish / PremiumVanish | No | Hides vanished players from `/msg`, tab completion, and `NetworkPlayers`. On Velocity, PremiumVanish filters cross-server tab completion and whispers per viewer. |
| XaliStaff | No | Routes private messages and spy lines into client-mod channels (`social-spy`, `command-spy`) and exposes database logs to staff chat history search on Velocity. |
| EssentialsX | No | When enabled, `/nickname` reads and updates EssentialsX's nickname data instead of XaliChat's table. Plain command aliases are claimed automatically unless disabled in `command-overrides`. |
| CMI | No | When enabled (and EssentialsX is absent), `/nickname` reads and updates CMI's nickname data instead of XaliChat's table. |

### Modules

| Module | Artifact | Role |
|---|---|---|
| `chat/paper` | `xali-chat-<version>-paper.jar` | Main Paper/Folia server plugin (bundles `common` and `api`). |
| `chat/velocity` | `xali-chat-<version>-velocity.jar` | Velocity proxy relay, master announcement store, and proxy-side Plan/XaliStaff log provider (bundles `common`). |
| `chat/api` | `net.xalitoria.chat:api` | Public Java/Bukkit-only API (`PrivateMessageGate`, `NetworkPlayers`) for other Paper plugins to compile against. |
| `chat/common` | *(bundled)* | Shared wire protocol, announcement store/sync, spy priority rules, and log tables/Plan log page. |

## Paper / Folia Installation

1. Download `xali-chat-<version>-paper.jar` from [Releases](https://github.com/Xalitoria/xali-chat/releases) (or build it from source below).
2. Ensure **PlaceholderAPI** and **SignedVelocity** are installed in `plugins/`.
3. Copy `xali-chat-<version>-paper.jar` into each server's `plugins/` folder.
4. Start the server. On first start, XaliChat creates:
   - `plugins/XaliChat/config.yml`
   - `plugins/XaliChat/language/en-us.yml`
   - `plugins/XaliChat/announcements.yml`
   - `plugins/XaliChat/xalichat.db` (when using the default SQLite backend)

> [!NOTE]
> Paper's plugin library loader downloads runtime libraries (Exposed, database drivers, Jedis, and `com.xalitoria.util`) on first start from `loader.json`. The server needs internet access the first time it starts.

## Velocity Proxy Setup

Install the Velocity plugin if you want cross-server `/msg` and `/reply`, proxy-wide tab completion, `/xgbroadcast`, `/xgannounce`, proxy command logging, `/xalichatv greload`, or proxy-hosted Plan/XaliStaff logs.

1. Copy `xali-chat-<version>-velocity.jar` into your Velocity proxy's `plugins/` folder.
2. Verify that **Velocity modern forwarding** is enabled with the same secret on both sides:
   - **Velocity (`velocity.toml`)**: `player-info-forwarding-mode = "modern"` and `forwarding-secret-file = "forwarding.secret"` (or set the `VELOCITY_FORWARDING_SECRET` environment variable).
   - **Paper (`config/paper-global.yml`)**: `proxies.velocity.enabled: true` and `proxies.velocity.secret` set to the exact same string.
3. Start the proxy. On first start, XaliChat downloads its runtime libraries (verified by built-in SHA-256 checksums) into `plugins/xalichat/libraries/` and creates:
   - `plugins/xalichat/config.yml`
   - `plugins/xalichat/announcements.yml` (master copy with two disabled examples)
4. Make sure every Paper server's `database.server-name` in `plugins/XaliChat/config.yml` matches its server name in `velocity.toml`.

> [!NOTE]
> The Velocity plugin needs internet access once on its first start to populate `plugins/xalichat/libraries/`. After that, it can start offline.

> [!IMPORTANT]
> Every plugin message on the `xalichat:main` channel is authenticated with HMAC-SHA256 using Velocity's forwarding secret and a 60-second timestamp replay window. Keep system clocks synchronized (via NTP) between the proxy and backend servers; a clock skew exceeding 60 seconds causes signed frames to be dropped.

### Optional Redis Setup

To synchronize `announcements.yml` across all servers and the proxy (including empty servers) and to avoid redundant database polling in Plan's log page, configure the same `redis` section in every Paper server's `plugins/XaliChat/config.yml` and Velocity's `plugins/xalichat/config.yml`. See [Configuration](Configuration#redis) and [Announcements and Network](Announcements-and-Network#how-announcements-are-shared-redis) for details.

## Database Setup

XaliChat defaults to a local SQLite file (`plugins/XaliChat/xalichat.db`). For a multi-server network, use **MariaDB** or **MySQL** so all servers share ignores, personal silence settings, logs, and (optionally) nicknames.

**File** `plugins/XaliChat/config.yml`

```yaml
database:
  type: "mariadb"
  table-prefix: "xalichat_"
  server-name: "survival"
  mysql:
    host: "db.example.com"
    port: 3306
    database: "xalichat"
    username: "xalichat"
    password: "change-me"
    use-ssl: false
    pool-size: 10
```

> [!WARNING]
> Always set `database.type: "mariadb"` for MariaDB servers and `"mysql"` for MySQL servers. MySQL Connector/J cannot read MariaDB 11 metadata and fails schema initialization.

Key database rules:
- **`server-name`**: Must be unique per server sharing a database and match the server's name in `velocity.toml` (and Plan's server name, if using Plan).
- **`table-prefix`**: Letters, digits, and underscores only (`[A-Za-z0-9_]*`). Read once on startup; changing it requires a restart and creates a fresh set of empty tables.
- **Tables created**: `<prefix>servers`, `<prefix>chat_log`, `<prefix>message_log`, `<prefix>command_log`, `<prefix>ignore`, `<prefix>setting`, and `<prefix>nickname`.
- **Local vs. remote nicknames**: When `database.type` is `mariadb` or `mysql` and `nickname.remote` is `false` (the default), XaliChat stores nicknames in a separate local SQLite file (`plugins/XaliChat/nicknames.db`) unless EssentialsX or CMI handles nicknames. Set `nickname.remote: true` (and restart) to store nicknames in the shared database.
- **Velocity read-only access**: When Plan's web server or XaliStaff history runs on Velocity, configure `database` in `plugins/xalichat/config.yml` pointing at the servers' XaliChat database (not Plan's database). The proxy never creates or alters tables, so a `SELECT`-only database user is sufficient. Always start or upgrade Paper servers before Velocity so schema migrations run first.

## Building from Source

XaliChat is built as part of the Xali multi-repository Gradle workspace (Gradle 9.9.2 wrapper, Kotlin 2.4.21, Java 25). Descriptor and library-loader settings live in [build.gradle.kts](https://github.com/Xalitoria/xali-chat/blob/main/build.gradle.kts).

> [!NOTE]
> `chat/paper` compiles against the **DiscordSRV-Ascension 3.0** API (`com.discordsrv:discordsrv-api:3.0.0-SNAPSHOT`), which is not hosted on a public Maven repository yet. Before building, publish it to your local Maven repository (`~/.m2`) either by running `scripts/xali bootstrap` in the Xali workspace or by cloning [DiscordSRV/Ascension](https://github.com/DiscordSRV/Ascension) and running `./gradlew :api:publishToMavenLocal`.

From the workspace root:

```console
user $ ./gradlew :chat:paper:shadowJar :chat:velocity:shadowJar
```

Built jars are written to:
- `build/libs/chat/xali-chat-<version>-paper.jar`
- `build/libs/chat/xali-chat-<version>-velocity.jar`

To run the unit test suite without a live server:

```console
user $ ./gradlew :chat:common:test :chat:paper:test :chat:velocity:test
```

To start the local Folia dev server or Velocity dev proxy with XaliChat installed:

```console
user $ ./gradlew :chat:paper:runServer
user $ ./gradlew :chat:velocity:runProxy
```

## Removal

Delete `xali-chat-<version>-paper.jar` from your Paper/Folia servers and `xali-chat-<version>-velocity.jar` from Velocity. Data folders (`plugins/XaliChat/` and `plugins/xalichat/`) and database tables remain intact in case you reinstall later. Plugins that depend on `chat/api` (such as XaliFriends) treat XaliChat as optional and continue running normally.
