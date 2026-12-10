# Configuration

Paper settings live in `plugins/XaliChat/config.yml`, player-facing messages in `plugins/XaliChat/language/<language>.yml`, and announcements in `plugins/XaliChat/announcements.yml`. Velocity uses `plugins/xalichat/config.yml` and a master `plugins/xalichat/announcements.yml`.

> [!NOTE]
> XaliChat does not split settings into separate `channels.yml`, `formats.yml`, `filters.yml`, `mentions.yml`, `interactive.yml`, or `discord.yml` files. All Paper settings live in `plugins/XaliChat/config.yml`.

## Example Configurations

### Single-Server Setup

**File:** `plugins/XaliChat/config.yml`
```yaml
language: "en-us"
chat-format: "{vault_prefix}{player}{vault_suffix}&7: &f{message}"
protocolor: true

interactive-chat:
  enable: true
  private-messages: true
  item:
    enable: true
    placeholders:
    - "[item]"
    - "[i]"
    - "[hand]"
  inventory:
    enable: true
    placeholders:
    - "[inv]"
    - "[inventory]"
    replacement: "&b&n[Inventory]"
  ender-chest:
    enable: true
    placeholders:
    - "[ender]"
    - "[ec]"
    - "[enderchest]"
    replacement: "&b&n[Ender Chest]"
  ping:
    enable: true
    placeholders:
    - "[ping]"
  custom:
    coords:
      enable: true
      placeholders:
      - "[coords]"
      - "[pos]"
      replacement: "&a[%player_x%, %player_y%, %player_z%]"
      permission: "xalichat.interactive.custom.coords"

nickname:
  enable: true
  remote: false
  max-length: 16
  unique: true

characters:
  mode: "allow"
  messages: true
  allow: ""

logging:
  chat:
    database: true
  commands:
    database: true
  messages:
    enable: false
```

### Multi-Server Network (MariaDB + Redis)

Use this snippet on each Paper server, setting `database.server-name` to match `velocity.toml`:

**File:** `plugins/XaliChat/config.yml`
```yaml
cross-server-messages: true
log-pings: true

database:
  type: "mariadb"
  table-prefix: "xalichat_"
  server-name: "survival"
  mysql:
    host: "10.0.0.10"
    port: 3306
    database: "xalichat"
    username: "xalichat"
    password: "change-me"
    use-ssl: false
    pool-size: 10

redis:
  enable: true
  host: "10.0.0.10"
  port: 6379
  username: ""
  password: "change-me"
  ssl: false
  prefix: "xalichat"

nickname:
  enable: true
  remote: true
```

Configure the matching database (read-only user) and Redis settings on Velocity:

**File:** `plugins/xalichat/config.yml`
```yaml
cross-server-messages:
  enable: true
  servers: []

log-pings: true

redis:
  enable: true
  host: "10.0.0.10"
  port: 6379
  username: ""
  password: "change-me"
  ssl: false
  prefix: "xalichat"

plan:
  page: true
  messages: true

staff:
  history: true
  messages: true

database:
  type: "mariadb"
  table-prefix: "xalichat_"
  mysql:
    host: "10.0.0.10"
    port: 3306
    database: "xalichat"
    username: "xalichat_ro"
    password: "change-me"
    use-ssl: false
    pool-size: 3
```

## Files

### Paper (`plugins/XaliChat/`)

| Path | Purpose |
|---|---|
| `config.yml` | Main Paper configuration. Generated on first start. |
| `language/<language>.yml` | Player-facing messages and formats. Selected by `language` in `config.yml` (default `en-us.yml`). |
| `announcements.yml` | Server-specific scheduled and manual announcements. See [Announcements and Network](Announcements-and-Network). |
| `announcements.state.json` | Save timestamps and sync state for `announcements.yml`. Keep beside `announcements.yml`. |
| `xalichat.db` | Local SQLite database when `database.type` is `sqlite` (filename set by `database.sqlite.filename`). |
| `nicknames.db` | Local SQLite nickname store when `database.type` is `mariadb`/`mysql`, `nickname.remote` is `false`, and EssentialsX/CMI are absent. |
| `exports/` | Plain-text log exports created by `/chatlog export` and read by `/chatlog import`. |
| `assets/` | Cached vanilla Minecraft client jar (`<version>-client.jar`) for DiscordSRV interactive PNG embeds. |

### Velocity (`plugins/xalichat/`)

| Path | Purpose |
|---|---|
| `config.yml` | Relay, Redis, Plan log page, XaliStaff history, and read-only database settings. |
| `announcements.yml` | Master announcement file synced to backend servers when Redis is enabled. |
| `announcements.state.json` | Save timestamps for the master `announcements.yml`. |
| `libraries/` | Runtime libraries downloaded and SHA-256 verified on first start. |

## File Handling, Reloading, and Migrations

- **No overwrites on load**: YAML files are written with defaults only when missing. Unknown keys are ignored; comments and layout stay intact. Parse errors leave the currently loaded settings active (and keep the last valid copy in `announcements.yml.bak` for announcements).
- **Upgrades**: Missing keys fall back to defaults automatically. To generate comments for new keys, rename the file and reload.
- **Automatic schema migration (`config-version`)**: Older `config.yml` versions (such as version `1` with scalar `interactive-chat: true|false`) are backed up to `config.yml.v<n>.bak`, migrated in place without disturbing unrelated comments, and validated before atomic write.
- **Reloading**: Run `/xalichat reload` on Paper to reload `config.yml`, `language/<language>.yml`, and `announcements.yml`. Run `/xalichatv reload` on Velocity to reload the proxy, or `/xalichatv greload` to reload the proxy and every server with at least one online player.

## Paper `config.yml`

### Core Settings

| Key | Default | Applies on | Meaning |
|---|---|---|---|
| `config-version` | `2` | Startup / Reload | Internal schema version for migrations. Do not edit manually. |
| `debug` | `false` | Reload | Enables verbose diagnostic logging in console. |
| `language` | `"en-us"` | Reload | Language file name under `plugins/XaliChat/language/<language>.yml`. Path traversal values fall back to `en-us`. |
| `chat-format` | `"<{player}> {message}"` | Reload | Public chat template. Supports `{player}`, `{message}`, `{vault_prefix}`, `{vault_suffix}`, `{vault_group}`, PlaceholderAPI (`%...%`, `%rel_...%`), and Nexo `<glyph:...>`/`<shift:...>` tags. Legacy `{0}` and `{1}` also work. |
| `protocolor` | `true` | Reload | Enables packet listeners (PacketEvents first, ProtocolLib fallback) for colored tab list, scoreboard, boss bars, titles, items, entity names, and chat-signing diagnostics. |
| `cross-server-messages` | `true` | Reload | Allows `/msg` and `/reply` to send to and receive from other servers behind Velocity. |
| `log-pings` | `true` | Reload | Publishes rate-limited Redis pings (at most once per second) after database log flushes so Plan's `/xalichat` page avoids redundant queries. Requires `redis.enable: true`. |

### `interactive-chat`

Expands tokens in public chat (and private messages when `private-messages: true`) in one longest-match-first pass. Blank entries in `placeholders` are ignored; an empty list disables that token type even when `enable: true`. Applies on reload.

| Key | Default | Meaning |
|---|---|---|
| `interactive-chat.enable` | `true` | Master toggle for interactive chat tokens. |
| `interactive-chat.private-messages` | `true` | Expands tokens in `/msg` and `/reply`. Cross-server PMs expand `item`, `ping`, and `custom`; `inventory` and `ender-chest` snapshots remain same-server only. |
| `interactive-chat.item.enable` | `true` | Enables main-hand item display (`xalichat.interactive.item`). |
| `interactive-chat.item.placeholders` | `["[item]", "[i]", "[hand]"]` | Literal tokens triggering held-item display. |
| `interactive-chat.inventory.enable` | `true` | Enables clickable inventory previews via `/xview` (`xalichat.interactive.inventory`). |
| `interactive-chat.inventory.placeholders` | `["[inv]", "[inventory]"]` | Literal tokens triggering inventory previews. |
| `interactive-chat.inventory.replacement` | `"&b&n[Inventory]"` | Clickable chat text (and plain-text Discord stand-in). Leave blank to keep the typed literal in underlined aqua. |
| `interactive-chat.ender-chest.enable` | `true` | Enables clickable ender chest previews via `/xview` (`xalichat.interactive.ender`). |
| `interactive-chat.ender-chest.placeholders` | `["[ender]", "[ec]", "[enderchest]"]` | Literal tokens triggering ender chest previews. |
| `interactive-chat.ender-chest.replacement` | `"&b&n[Ender Chest]"` | Clickable chat text (and plain-text Discord stand-in). |
| `interactive-chat.ping.enable` | `true` | Displays latency as `[<ms>ms]` (`xalichat.interactive.ping`). |
| `interactive-chat.ping.placeholders` | `["[ping]"]` | Literal tokens triggering latency display. |
| `interactive-chat.custom.<key>` | `{}` (empty) | Custom named tokens with `enable` (`true`), `placeholders` (list), `replacement` (formatted string supporting `{player}`, `{placeholder}`, and PAPI), and `permission` (`""` allows everyone). |

### `database`

| Key | Default | Applies on | Meaning |
|---|---|---|---|
| `database.type` | `"sqlite"` | Restart | Driver: `sqlite`, `mariadb`, or `mysql`. Use `mariadb` for MariaDB servers. |
| `database.table-prefix` | `"xalichat_"` | Restart | Table prefix (`[A-Za-z0-9_]*`). Changing it starts with empty tables. |
| `database.server-name` | `"server"` | Restart | Unique server identifier in `servers`. Match `velocity.toml` and Plan's server name. |
| `database.sqlite.filename` | `"xalichat.db"` | Restart | SQLite filename under `plugins/XaliChat/`. |
| `database.mysql.host` | `"localhost"` | Restart | MariaDB/MySQL host. |
| `database.mysql.port` | `3306` | Restart | MariaDB/MySQL port. |
| `database.mysql.database` | `"xalichat"` | Restart | Database/schema name. |
| `database.mysql.username` | `"root"` | Restart | Database username. |
| `database.mysql.password` | `""` | Restart | Database password. |
| `database.mysql.use-ssl` | `false` | Restart | Enables TLS (`sslMode=verify-full` for MariaDB, `useSSL=true` for MySQL). |
| `database.mysql.pool-size` | `10` | Restart | HikariCP maximum pool size. |

### `redis`

Carries announcement synchronization and `log-pings`. Every server and the proxy must share the same host and `prefix`.

| Key | Default | Applies on | Meaning |
|---|---|---|---|
| `redis.enable` | `false` | Reload | Enables Redis sync. When `false`, announcements stay local to each server. |
| `redis.host` | `"localhost"` | Reload | Redis/Valkey host. |
| `redis.port` | `6379` | Reload | Redis/Valkey port. |
| `redis.username` | `""` | Reload | Redis ACL username (leave empty if unused). |
| `redis.password` | `""` | Reload | Redis password. |
| `redis.ssl` | `false` | Reload | Enables TLS. |
| `redis.prefix` | `"xalichat"` | Reload | Key and pub/sub prefix (`<prefix>:announcements`, `<prefix>:announcements:changed`, `<prefix>:logs:changed`). Change to isolate multiple networks on one Redis instance. |

> [!NOTE]
> `log-pings` is a top-level key beside `redis`, not nested inside it. Move any legacy `redis.log-pings` entry to top-level `log-pings`.

### `nickname`

| Key | Default | Applies on | Meaning |
|---|---|---|---|
| `nickname.enable` | `true` | Restart (command) / Reload | Enables `/nickname`. When `false`, `/nickname` labels are not registered on startup. |
| `nickname.remote` | `false` | Restart | Stores nicknames in the shared MariaDB/MySQL database when `true` (and EssentialsX/CMI are absent). Otherwise uses local `plugins/XaliChat/nicknames.db`. |
| `nickname.max-length` | `16` | Reload | Maximum visible characters (excluding formatting), clamped to `1..64`. |
| `nickname.unique` | `true` | Reload | Rejects nicknames whose plain text matches another player's nickname or real username. |

### `command-overrides`

Controls whether XaliChat claims plain (non-`x`) aliases at startup. Setting an entry to `false` leaves those plain aliases to vanilla or another plugin while keeping `/x<command>`, `/x<alias>`, and `/xalichat <subcommand>` active. All entries default to `true` and require a **restart**.

| Key | Plain Aliases Controlled |
|---|---|
| `command-overrides.chat` | `/chat` |
| `command-overrides.message` | `/message`, `/msg`, `/pm`, `/tell`, `/t`, `/whisper`, `/w` |
| `command-overrides.reply` | `/reply`, `/r` |
| `command-overrides.spam` | `/spam` |
| `command-overrides.ignore` | `/ignore` |
| `command-overrides.silence` | `/silence` |
| `command-overrides.msgtoggle` | `/msgtoggle`, `/pmtoggle`, `/togglemsg`, `/togglepm` |
| `command-overrides.commandspy` | `/commandspy` |
| `command-overrides.socialspy` | `/socialspy` |
| `command-overrides.chatlog` | `/chatlog` |
| `command-overrides.broadcast` | `/broadcast`, `/bcast`, `/bc` |
| `command-overrides.gbroadcast` | `/gbroadcast`, `/gbcast`, `/gbc` |
| `command-overrides.announce` | `/announce`, `/ann` |
| `command-overrides.gannounce` | `/gannounce`, `/gann` |
| `command-overrides.nickname` | `/nickname`, `/nick` |

### `characters`

Restricts player-typed chat to basic printable ASCII (`U+0020`–`U+007E`). Applies on reload.

| Key | Default | Meaning |
|---|---|---|
| `characters.mode` | `"allow"` | `allow` (off), `alert` (deliver and notify console + `xalichat.admin.alert.characters`), `strip` (remove disallowed characters, warn sender, cancel if empty), or `block` (cancel and report disallowed characters). Invalid values log a warning and act as `allow`. |
| `characters.messages` | `true` | Applies the same rule to player-sent `/msg` and `/reply` (console is exempt). |
| `characters.allow` | `""` | Extra permitted characters written together (for example `"éñü"`). |

### `plan`

Controls Plan (Player Analytics) integration on Paper. Changes require a **restart**.

| Key | Default | Meaning |
|---|---|---|
| `plan.enable` | `true` | Master switch for Paper's Plan extension and log page. |
| `plan.chat` | `true` | Shows chat counts and recent messages on Plan pages (requires `logging.chat.database`). |
| `plan.commands` | `true` | Shows command counts and recent commands on Plan pages (requires `logging.commands.database`). |
| `plan.rows` | `25` | Recent entries listed in Plan's built-in tables (max `100`). |
| `plan.page` | `true` | Serves `/xalichat` when Plan's web server runs on this server. Safe to leave `true` behind Velocity. |

### `discord`

Controls DiscordSRV-Ascension (3.0) interactive embeds. Applies on reload.

| Key | Default | Meaning |
|---|---|---|
| `discord.interactive-embeds` | `true` | Attaches rendered Minecraft PNG embeds and slot/book controls to Discord messages for `[item]`, `[inv]`, and `[ender]`. |
| `discord.download-assets` | `true` | Downloads and caches the matching vanilla client jar in `plugins/XaliChat/assets/` for textures, fonts, translations, and models. |
| `discord.resource-pack` | `""` | Optional path (absolute or relative to `plugins/XaliChat/`) to a resource pack zip layered over vanilla assets. When empty, reads Nexo's live pack (when Nexo is enabled) or auto-detects `plugins/Nexo/pack/pack.zip`, `plugins/Oraxen/pack/pack.zip`, or `plugins/ItemsAdder/output/generated.zip`. |

### `logging`

| Key | Default | Meaning |
|---|---|---|
| `logging.chat.database` | `true` | Writes public chat to the database. When `false` (or on write error), falls back to `CHATLOG|...` in the server log. |
| `logging.commands.database` | `true` | Writes commands to the database. When `false` (or on write error), falls back to `CMDLOG|...` in the server log. |
| `logging.commands.ignored-commands` | `["login", "l", "register", "reg", "unregister", "changepassword", "changepass", "2fa", "totp", "xmessage", "xmsg", "msg", "tell", "w", "whisper", "m", "r", "reply"]` | Case-insensitive command labels (without namespace) excluded from command logging. |
| `logging.messages.enable` | `false` | Logs `/msg` and `/reply` (including console messages) to the database on the sender's server. Never written to plain-text server logs. |

## Paper `language/<language>.yml`

All player-facing text lives in `plugins/XaliChat/language/<language>.yml` (default `en-us.yml`) under two top-level keys:

- **`commands`**: Help text, permission errors, and sections for `message` (`player` and `console` sender/target templates, offline/declined notices), `reload`, `spam`, `ignore`, `mute` (`players`, `broadcasts`, `messages`), `command-spy`, `social-spy`, `chat-log`, `nickname`, `interactive` (`expired`, `inventory-title`, `ender-title`, `hover`), `broadcast` (`format`, empty-server notices), `announce`, and `characters`.
- **`staff`**: Display names registered with XaliStaff's client mod (`command-spy`: `"Command Spy"`, `social-spy`: `"Social Spy"`).

Templates use named `SafeFiller` placeholders (`{player}`, `{target}`, `{message}`, `{count}`, `{elements|number}`, `{elements|plural:result,results}`). See [Placeholders](Placeholders#language-file-placeholders-safefiller).

## Velocity `plugins/xalichat/config.yml`

| Key | Default | Applies on | Meaning |
|---|---|---|---|
| `debug` | `false` | Reload | Enables verbose relay diagnostics. |
| `tab-completion.enable` | `true` | Reload | Sends proxy-wide player lists to backend servers for `/msg` tab completion. |
| `tab-completion.debounce` | `500` | Reload | Milliseconds to wait after join, leave, or vanish before broadcasting an updated player list. |
| `cross-server-messages.enable` | `true` | Reload | Global switch for cross-server `/msg` and `/reply`. |
| `cross-server-messages.servers` | `[]` | Reload | Server patterns from `velocity.toml` (`*` and `?` wildcards, e.g. `skyblock-*`). Empty allows every server. Both sender and receiver servers must match. |
| `redis.enable` | `false` | Reload | Enables Redis announcement sync and `log-pings` on the proxy. |
| `redis.host` | `"localhost"` | Reload | Redis/Valkey host. |
| `redis.port` | `6379` | Reload | Redis/Valkey port. |
| `redis.username` | `""` | Reload | Redis ACL username. |
| `redis.password` | `""` | Reload | Redis password. |
| `redis.ssl` | `false` | Reload | Enables TLS. |
| `redis.prefix` | `"xalichat"` | Reload | Key and channel prefix; must match backend servers. |
| `log-pings` | `true` | Reload | Listens for Redis log pings so Plan's `/xalichat` page skips unchanged database polls. |
| `plan.page` | `true` | Reload | Serves `/xalichat` on Velocity's Plan web server and embeds logs in XaliChat's Plan cards. |
| `plan.messages` | `true` | Reload | Allows Plan users with `xalichat.messages` to read logged private messages. |
| `staff.history` | `true` | Reload | Registers XaliChat's log database with XaliStaff's chat history search on Velocity (connects even if `plan.page` is `false`). |
| `staff.messages` | `true` | Reload | Includes logged private messages in XaliStaff history for staff holding `xalichat.messages`. |
| `database.type` | `"mariadb"` | Reload | Read-only log driver: `mariadb`, `mysql`, or `sqlite`. |
| `database.table-prefix` | `"xalichat_"` | Restart | Must match backend servers' `database.table-prefix`. |
| `database.sqlite.filename` | `"xalichat.db"` | Reload | SQLite path relative to `plugins/xalichat/` (standalone proxy testing only). |
| `database.mysql.host` | `"localhost"` | Reload | Shared database host. |
| `database.mysql.port` | `3306` | Reload | Shared database port. |
| `database.mysql.database` | `"xalichat"` | Reload | The servers' XaliChat database (not Plan's database). |
| `database.mysql.username` | `"root"` | Reload | Read-only (`SELECT`) database user. |
| `database.mysql.password` | `""` | Reload | Database password. |
| `database.mysql.use-ssl` | `false` | Reload | Enables TLS. |
| `database.mysql.pool-size` | `3` | Reload | HikariCP pool size for read-only log queries. |
