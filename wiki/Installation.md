# Installation

This page covers installing XaliChat on a standalone Paper or Folia server, connecting servers behind Velocity, configuring a shared database, and building from source.

## Requirements

- **Java 25** on Paper/Folia (`chat/common` targets Java 17, so Velocity proxies on Java 17+ are supported).
- **Paper or Folia `26.1+`** (`api-version: 26.1`, `folia-supported: true`).
- **Velocity `4.x`** (optional; needed for cross-server `/msg`, global broadcasts/announcements, proxy command logging, and proxy-hosted Plan/XaliStaff logs).

### Plugin Dependencies

| Plugin | Required | Role |
|---|---|---|
| [PlaceholderAPI](https://hangar.papermc.io/HelpChat/PlaceholderAPI) | **Yes** | Resolves placeholders in `chat-format`, private messages, spy formats, interactive replacements, and announcements. |
| [SignedVelocity](https://modrinth.com/plugin/signedvelocity) | **Yes** | Preserves signed chat behind Velocity. |
| [PacketEvents](https://modrinth.com/plugin/packetevents) | No | Packet-level color formatting (`protocolor`) for tab list, scoreboard, boss bars, titles, items, and entity names. Preferred over ProtocolLib when both are installed. |
| [ProtocolLib](https://github.com/dmulloy2/ProtocolLib/releases) | No | Fallback backend for `protocolor` when PacketEvents is absent. |
| [Vault](https://www.spigotmc.org/resources/vault.34315/) / [VaultUnlocked](https://modrinth.com/plugin/vaultunlocked) | No | Supplies `{vault_prefix}`, `{vault_suffix}`, and `{vault_group}` in `chat-format`. |
| [DiscordSRV-Ascension](https://github.com/DiscordSRV/Ascension) (3.0) | No | Bridges chat to Discord and attaches rendered PNG embeds for `[item]`, `[inv]`, and `[ender]`. |
| [Plan (Player Analytics)](https://github.com/plan-player-analytics/Plan) | No | Displays chat, command, and PM stats on Plan pages and serves `/xalichat`. |
| [Nexo](https://polymart.org/product/6901/nexo) | No | Expands `<glyph:...>` / `<shift:...>`, preserves custom chat glyphs, and feeds live resource pack assets to Discord embeds. |
| [SuperVanish](https://www.spigotmc.org/resources/supervanish-be-invisible.1331/) / [PremiumVanish](https://www.spigotmc.org/resources/premiumvanish-stay-hidden-bungee-velocity-support.14404/) | No | Hides vanished players from `/msg`, tab completion, and `NetworkPlayers`. On Velocity, PremiumVanish filters cross-server tab completion and whispers per viewer. |
| XaliStaff | No | Routes spy/PM lines into client-mod channels (`social-spy`, `command-spy`) and exposes database logs to staff history search on Velocity. |
| [EssentialsX](https://essentialsx.net/downloads.html) | No | `/nickname` delegates to EssentialsX when enabled. Plain aliases are claimed automatically unless disabled in `command-overrides`. |
| [CMI](https://www.spigotmc.org/resources/cmi-298-commands-insane-kits-portals-essentials-economy-mysql-sqlite-much-more.3742/) | No | When EssentialsX is absent, `/nickname` delegates to CMI. |

### Modules

| Module | Artifact | Role |
|---|---|---|
| `chat/paper` | `xali-chat-<version>-paper.jar` | Paper/Folia plugin (bundles `common` and `api`). |
| `chat/velocity` | `xali-chat-<version>-velocity.jar` | Velocity relay, master announcement store, and proxy-side Plan/XaliStaff log provider (bundles `common`). |
| `chat/api` | `net.xalitoria.chat:api` | Java/Bukkit-only public API (`PrivateMessageGate`, `NetworkPlayers`) for other Paper plugins. |
| `chat/common` | *(bundled)* | Shared protocol, announcement store/sync, spy priority rules, and log tables/Plan log page. |

## Paper / Folia Installation

1. Download `xali-chat-<version>-paper.jar` from [Releases](https://github.com/Xalitoria/xali-chat/releases) (or build from source).
2. Install **PlaceholderAPI** and **SignedVelocity** in `plugins/`.
3. Copy `xali-chat-<version>-paper.jar` into each server's `plugins/` directory.
4. Start the server. First start creates:
   - `plugins/XaliChat/config.yml`
   - `plugins/XaliChat/language/en-us.yml`
   - `plugins/XaliChat/announcements.yml`
   - `plugins/XaliChat/xalichat.db` (default SQLite database)

> [!NOTE]
> Paper's library loader downloads runtime dependencies (Exposed, database drivers, Jedis, and `com.xalitoria.util`) on first start via `loader.json`. Internet access is required for that first startup.

## Velocity Proxy Setup

Install the Velocity plugin for cross-server `/msg` and `/reply`, proxy-wide tab completion, `/xgbroadcast`, `/xgannounce`, proxy command logging, `/xalichatv greload`, and proxy-hosted Plan/XaliStaff logs.

1. Copy `xali-chat-<version>-velocity.jar` into Velocity's `plugins/` directory.
2. Verify Velocity modern forwarding uses the exact same secret on Velocity and every Paper server:

   **File:** `velocity.toml`
   ```toml
   player-info-forwarding-mode = "modern"
   forwarding-secret-file = "forwarding.secret"
   ```
   *(Alternatively, set the `VELOCITY_FORWARDING_SECRET` environment variable.)*

   **File:** `config/paper-global.yml`
   ```yaml
   proxies:
     velocity:
       enabled: true
       secret: "your-exact-forwarding-secret"
   ```

3. Start the proxy. First start downloads and SHA-256 verifies runtime libraries into `plugins/xalichat/libraries/` and creates:
   - `plugins/xalichat/config.yml`
   - `plugins/xalichat/announcements.yml` (master file with two disabled examples)
4. Set `database.server-name` in each Paper server's `plugins/XaliChat/config.yml` to match its exact name in `velocity.toml`.

> [!NOTE]
> Velocity requires internet access once on first start to populate `plugins/xalichat/libraries/`. Subsequent starts work offline.

> [!IMPORTANT]
> Plugin messages on `xalichat:main` are authenticated with HMAC-SHA256 using Velocity's forwarding secret and a 60-second replay window. Keep system clocks synced with NTP across Velocity and all Paper hosts.

### Optional Redis Setup

To synchronize `announcements.yml` across all servers and Velocity (including empty servers) and reduce Plan database polling, configure identical `redis` settings on every Paper server and on Velocity. See [Configuration](Configuration#redis) and [Announcements and Network](Announcements-and-Network#how-announcements-are-shared-redis).

## Database Setup

XaliChat defaults to local SQLite (`plugins/XaliChat/xalichat.db`). On multi-server networks, use **MariaDB** or **MySQL** to share ignores, silence settings, logs, and optional nicknames.

**File:** `plugins/XaliChat/config.yml`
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

When Plan's web server or XaliStaff history runs on Velocity, point Velocity at the same XaliChat database (not Plan's database) using a read-only (`SELECT`) user:

**File:** `plugins/xalichat/config.yml`
```yaml
database:
  type: "mariadb"
  table-prefix: "xalichat_"
  mysql:
    host: "db.example.com"
    port: 3306
    database: "xalichat"
    username: "xalichat_ro"
    password: "change-me"
    use-ssl: false
    pool-size: 3
```

> [!WARNING]
> Set `database.type: "mariadb"` for MariaDB and `"mysql"` for MySQL. MySQL Connector/J cannot read MariaDB 11 metadata and fails schema initialization.

Database rules:
- **`server-name`**: Unique per server; must match `velocity.toml` and Plan's server name.
- **`table-prefix`**: Letters, digits, and underscores only (`[A-Za-z0-9_]*`). Read on startup only; changing it creates a fresh set of empty tables after a restart.
- **Tables**: `<prefix>servers`, `<prefix>chat_log`, `<prefix>message_log`, `<prefix>command_log`, `<prefix>ignore`, `<prefix>setting`, and `<prefix>nickname`.
- **Nicknames**: With MariaDB/MySQL and `nickname.remote: false` (default), nicknames stay in local `plugins/XaliChat/nicknames.db` unless EssentialsX or CMI handles them. Set `nickname.remote: true` and restart to store nicknames in the shared database.
- **Upgrade order**: Velocity never creates or alters tables. Start or upgrade at least one Paper server before Velocity so schema migrations run first.

## Building from Source

XaliChat builds with Gradle 9.9.2, Kotlin 2.4.21, and Java 25. Build settings live in [build.gradle.kts](https://github.com/Xalitoria/xali-chat/blob/main/build.gradle.kts).

> [!NOTE]
> `paper` compiles against **DiscordSRV-Ascension 3.0** (`com.discordsrv:discordsrv-api:3.0.0-SNAPSHOT`), which is not on a public Maven repository. Clone [DiscordSRV/Ascension](https://github.com/DiscordSRV/Ascension) and publish it locally first:
>
> ```console
> user $ ./gradlew :api:publishToMavenLocal
> ```

Clone the repository and build both jars:

```console
user $ git clone https://github.com/Xalitoria/xali-chat.git
user $ cd xali-chat
user $ ./gradlew :paper:shadowJar :velocity:shadowJar
```

Built jars are written to:
- `paper/build/libs/xali-chat-<version>-paper.jar`
- `velocity/build/libs/xali-chat-<version>-velocity.jar`

Run unit tests without a server:

```console
user $ ./gradlew test
```

Start a local Paper/Folia dev server or Velocity dev proxy:

```console
user $ ./gradlew :paper:runServer
user $ ./gradlew :velocity:runProxy
```

## Removal

Remove `xali-chat-<version>-paper.jar` from Paper/Folia and `xali-chat-<version>-velocity.jar` from Velocity. Data directories (`plugins/XaliChat/`, `plugins/xalichat/`) and database tables remain intact. Optional hooks in other plugins (such as XaliFriends) continue working without XaliChat.
