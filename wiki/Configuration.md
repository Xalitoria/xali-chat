# Configuration

XaliChat keeps its configuration compact: all Paper server settings live in `plugins/XaliChat/config.yml`, all player-facing text lives in `plugins/XaliChat/language/<language>.yml`, and scheduled or on-demand announcements live in `plugins/XaliChat/announcements.yml`. Velocity keeps its own `plugins/xalichat/config.yml` and master `announcements.yml`.

> [!NOTE]
> XaliChat does not split chat formatting, interactive chat, character filtering, or DiscordSRV settings into separate `channels.yml`, `formats.yml`, `filters.yml`, `mentions.yml`, `interactive.yml`, or `discord.yml` files. Every Paper setting is configured under a dedicated section in `plugins/XaliChat/config.yml`.

## Files

### Paper (`plugins/XaliChat/`)

| Path | Purpose |
|---|---|
| `config.yml` | Main Paper plugin configuration. Created on first start. |
| `language/<language>.yml` | All player-facing messages and formats. Selected by `language` in `config.yml` (default `en-us.yml`). |
| `announcements.yml` | Server-specific scheduled and manual announcements. See [Announcements and Network](Announcements-and-Network). |
| `announcements.state.json` | Save timestamps and pending sync state for `announcements.yml`. Always keep beside `announcements.yml`. |
| `xalichat.db` | Local SQLite database when `database.type` is `sqlite` (filename set by `database.sqlite.filename`). |
| `nicknames.db` | Local SQLite nickname store used when `database.type` is `mariadb`/`mysql`, `nickname.remote` is `false`, and neither EssentialsX nor CMI is enabled. |
| `exports/` | Plain-text log exports created by `/chatlog export` and read by `/chatlog import`. |
| `assets/` | Cached vanilla Minecraft client jar (`<version>-client.jar`) used to render DiscordSRV interactive PNG embeds. |

### Velocity (`plugins/xalichat/`)

| Path | Purpose |
|---|---|
| `config.yml` | Velocity relay, Redis, Plan log page, XaliStaff history, and read-only database settings. |
| `announcements.yml` | Master announcement file shared with all backend servers when Redis is enabled. |
| `announcements.state.json` | Save timestamps for the master `announcements.yml`. |
| `libraries/` | Runtime libraries downloaded and SHA-256 verified on the proxy's first start. |

## File Handling, Reloading, and Migrations

- **Admin files are never overwritten on load**: YAML files are created with defaults only when missing. Unknown keys are ignored, and existing comments and layout stay untouched. A file that fails to parse leaves the currently loaded settings unchanged (and writes the last working copy as `.bak` for `announcements.yml`).
- **Adding new settings on upgrade**: Missing keys fall back to their defaults automatically. To generate a fresh file containing comments for newly added keys, rename your file and reload.
- **Automatic schema migration (`config-version`)**: When `plugins/XaliChat/config.yml` has an older `config-version` (for example, version `1` with legacy scalar `interactive-chat: true` or `false`), XaliChat saves a backup (`config.yml.v<n>.bak`), migrates only the changed section in place while preserving unrelated settings and comments, and validates the result before writing atomically.
- **Reloading**: Run `/xalichat reload` on Paper to reload `config.yml`, `language/<language>.yml`, and `announcements.yml`. Run `/xalichatv reload` on Velocity to reload the proxy, or `/xalichatv greload` to reload the proxy and ask every server with at least one online player to reload.

## Paper `config.yml`

### Core Settings

| Key | Default | Applies on | Meaning |
|---|---|---|---|
| `config-version` | `2` | Startup / Reload | Internal schema version for automatic migrations. Do not edit manually. |
| `debug` | `false` | Reload | Enables verbose diagnostic logging in the server console. |
| `language` | `"en-us"` | Reload | Language file name under `plugins/XaliChat/language/<language>.yml`. Path traversal values fall back to `en-us`. |
| `chat-format` | `"<{player}> {message}"` | Reload | Public chat template. Supports `{player}`, `{message}`, `{vault_prefix}`, `{vault_suffix}`, `{vault_group}`, PlaceholderAPI (`%...%`, `%rel_...%`), and Nexo `<glyph:...>`/`<shift:...>` tags. Legacy `{0}` and `{1}` also work. |
| `protocolor` | `true` | Reload | Enables packet listeners (auto-detects PacketEvents first, falls back to ProtocolLib) for colored tab list, scoreboard, boss bars, titles, items, entity names, and chat-signing diagnostics. |
| `cross-server-messages` | `true` | Reload | Allows `/msg` and `/reply` to reach players on other servers behind Velocity (and lets this server receive theirs). |
| `log-pings` | `true` | Reload | Publishes rate-limited Redis pings (at most once per second) after database log batches so Plan's `/xalichat` log page avoids unnecessary queries. Requires `redis.enable: true`. |

### `interactive-chat`

Expands configured tokens in public chat (and private messages when `private-messages: true`) in a single longest-match-first pass. Blank entries in `placeholders` are ignored; an empty list disables that token type even when `enable: true`. Applies on reload.

| Key | Default | Meaning |
|---|---|---|
| `interactive-chat.enable` | `true` | Master switch for all interactive chat tokens. |
| `interactive-chat.private-messages` | `true` | Expands interactive tokens in `/msg` and `/reply`. Cross-server PMs expand `item`, `ping`, and `custom` tokens; `inventory` and `ender-chest` snapshots remain same-server only. |
| `interactive-chat.item.enable` | `true` | Enables the main-hand item token (`xalichat.interactive.item`). |
| `interactive-chat.item.placeholders` | `["[item]", "[i]", "[hand]"]` | Literal tokens triggering the held-item display. |
| `interactive-chat.inventory.enable` | `true` | Enables clickable inventory snapshots via `/xview` (`xalichat.interactive.inventory`). |
| `interactive-chat.inventory.placeholders` | `["[inv]", "[inventory]"]` | Literal tokens triggering an inventory snapshot. |
| `interactive-chat.inventory.replacement` | `"&b&n[Inventory]"` | Clickable chat text (and plain-text Discord stand-in). Leave blank to keep the typed literal styled in underlined aqua. |
| `interactive-chat.ender-chest.enable` | `true` | Enables clickable ender chest snapshots via `/xview` (`xalichat.interactive.ender`). |
| `interactive-chat.ender-chest.placeholders` | `["[ender]", "[ec]", "[enderchest]"]` | Literal tokens triggering an ender chest snapshot. |
| `interactive-chat.ender-chest.replacement` | `"&b&n[Ender Chest]"` | Clickable chat text (and plain-text Discord stand-in). |
| `interactive-chat.ping.enable` | `true` | Enables latency display as `[<ms>ms]` (`xalichat.interactive.ping`). |
| `interactive-chat.ping.placeholders` | `["[ping]"]` | Literal tokens triggering the ping display. |
| `interactive-chat.custom.<key>` | `{}` (empty) | Custom named replacement entries, each containing `enable` (`true`), `placeholders` (list), `replacement` (formatted string with `{player}`, `{placeholder}`, and PAPI), and `permission` (`""` allows everyone). |

### `database`

| Key | Default | Applies on | Meaning |
|---|---|---|---|
| `database.type` | `"sqlite"` | Restart | Backend driver: `sqlite`, `mariadb`, or `mysql`. Use `mariadb` for MariaDB servers. |
| `database.table-prefix` | `"xalichat_"` | Restart | Prefix for all tables (`[A-Za-z0-9_]*`). A new prefix starts with empty tables. |
| `database.server-name` | `"server"` | Restart | Unique identifier for this server in the `servers` table. Match your `velocity.toml` and Plan server name. |
| `database.sqlite.filename` | `"xalichat.db"` | Restart | SQLite filename inside `plugins/XaliChat/`. |
| `database.mysql.host` | `"localhost"` | Restart | MariaDB/MySQL host. |
| `database.mysql.port` | `3306` | Restart | MariaDB/MySQL port. |
| `database.mysql.database` | `"xalichat"` | Restart | Database/schema name. |
| `database.mysql.username` | `"root"` | Restart | Database username. |
| `database.mysql.password` | `""` | Restart | Database password. |
| `database.mysql.use-ssl` | `false` | Restart | Enables TLS (`sslMode=verify-full` for MariaDB, `useSSL=true` for MySQL). |
| `database.mysql.pool-size` | `10` | Restart | HikariCP maximum pool size. |

### `redis`

Shared announcement synchronization and `log-pings` transport. Every server and the proxy must use the same host and `prefix`.

| Key | Default | Applies on | Meaning |
|---|---|---|---|
| `redis.enable` | `false` | Reload | Enables Redis sync. When `false`, announcements stay local to each server's file. |
| `redis.host` | `"localhost"` | Reload | Redis/Valkey hostname. |
| `redis.port` | `6379` | Reload | Redis/Valkey port. |
| `redis.username` | `""` | Reload | Redis ACL username (leave empty if ACLs are unused). |
| `redis.password` | `""` | Reload | Redis password. |
| `redis.ssl` | `false` | Reload | Enables TLS for the Redis connection. |
| `redis.prefix` | `"xalichat"` | Reload | Key and pub/sub channel prefix (`<prefix>:announcements`, `<prefix>:announcements:changed`, `<prefix>:logs:changed`). Change to isolate multiple networks on one Redis instance. |

> [!NOTE]
> `log-pings` is a top-level key beside `redis`, not inside it. If an older config had `redis.log-pings: false`, move it to top-level `log-pings: false`.

### `nickname`

| Key | Default | Applies on | Meaning |
|---|---|---|---|
| `nickname.enable` | `true` | Restart (command) / Reload | Enables `/nickname`. When `false`, XaliChat does not register `/nickname` labels on startup. |
| `nickname.remote` | `false` | Restart | When `true` and using MariaDB/MySQL (without EssentialsX or CMI), stores nicknames in the shared database. When `false`, stores them locally in `plugins/XaliChat/nicknames.db`. |
| `nickname.max-length` | `16` | Reload | Maximum visible characters (formatting tags excluded), clamped to `1..64`. |
| `nickname.unique` | `true` | Reload | Rejects nicknames whose plain text matches another player's nickname or real username. |

### `command-overrides`

Controls whether XaliChat claims and registers plain (non-`x`) command aliases on startup. Setting an entry to `false` leaves those plain aliases to vanilla or another plugin while keeping `/x<command>`, `/x<alias>`, and `/xalichat <subcommand>` active. All entries default to `true` and require a **restart**.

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

Limits player-typed chat to basic ASCII printable characters (`U+0020` through `U+007E`). Applies on reload.

| Key | Default | Meaning |
|---|---|---|
| `characters.mode` | `"allow"` | One of `allow` (off), `alert` (deliver and notify console + `xalichat.admin.alert.characters`), `strip` (remove disallowed characters, notify sender, block if empty), or `block` (cancel and report disallowed characters). Invalid values log a warning and behave as `allow`. |
| `characters.messages` | `true` | Applies the same rule to player-sent `/msg` and `/reply` (console is never restricted). |
| `characters.allow` | `""` | Extra characters permitted on top of basic ASCII, written together (for example `"éñü"`). |

### `plan`

Controls Plan (Player Analytics) integration on Paper. Changes require a **restart**.

| Key | Default | Meaning |
|---|---|---|
| `plan.enable` | `true` | Master toggle for Paper's Plan extension and log page registration. |
| `plan.chat` | `true` | Shows chat counts and recent messages on Plan pages (requires `logging.chat.database`). |
| `plan.commands` | `true` | Shows command counts and recent commands on Plan pages (requires `logging.commands.database`). |
| `plan.rows` | `25` | Number of recent entries listed in Plan's built-in tables (capped at `100`). |
| `plan.page` | `true` | Serves the searchable `/xalichat` log console when Plan's web server runs on this server. Harmless to leave `true` on servers behind a Velocity proxy. |

### `discord`

Controls DiscordSRV-Ascension (3.0) interactive embeds. Applies on reload.

| Key | Default | Meaning |
|---|---|---|---|
| `discord.interactive-embeds` | `true` | Attaches rendered Minecraft PNG embeds and interactive slot/book controls to Discord messages for `[item]`, `[inv]`, and `[ender]`. |
| `discord.download-assets` | `true` | Downloads and caches the matching vanilla Minecraft client jar into `plugins/XaliChat/assets/` for textures, fonts, translations, and models. |
| `discord.resource-pack` | `""` | Optional path (absolute or relative to `plugins/XaliChat/`) to a server resource pack zip overlaid on top of vanilla assets. When empty, XaliChat reads Nexo's live in-memory pack (when Nexo is enabled) or auto-detects `plugins/Nexo/pack/pack.zip`, `plugins/Oraxen/pack/pack.zip`, or `plugins/ItemsAdder/output/generated.zip`. |

### `logging`

| Key | Default | Meaning |
|---|---|---|
| `logging.chat.database` | `true` | Writes public chat logs to the database. When `false` (or on write failure), falls back to `CHATLOG|...` lines in the server log. |
| `logging.commands.database` | `true` | Writes command logs to the database. When `false` (or on write failure), falls back to `CMDLOG|...` lines in the server log. |
| `logging.commands.ignored-commands` | `["login", "l", "register", "reg", "unregister", "changepassword", "changepass", "2fa", "totp", "xmessage", "xmsg", "msg", "tell", "w", "whisper", "m", "r", "reply"]` | Case-insensitive command labels (without namespace) excluded from command logging. |
| `logging.messages.enable` | `false` | Records `/msg` and `/reply` (including console messages) in the database on the sender's server. Never written to the plain-text server log. |

## Paper `language/<language>.yml`

The language file (default `plugins/XaliChat/language/en-us.yml`) contains every player-facing string organized under two top-level keys:

- **`commands`**: Help text, permission errors, and subsections for `message` (`player` and `console` sender/target templates, offline/declined messages), `reload`, `spam`, `ignore`, `mute` (`players`, `broadcasts`, `messages`), `command-spy`, `social-spy`, `chat-log`, `nickname`, `interactive` (`expired`, `inventory-title`, `ender-title`, `hover`), `broadcast` (`format`, empty-server notices), `announce`, and `characters`.
- **`staff`**: Display names declared to XaliStaff's client mod (`command-spy`: `"Command Spy"`, `social-spy`: `"Social Spy"`).

Templates use named placeholders (`{player}`, `{target}`, `{message}`, `{count}`, `{elements|number}`, `{elements|plural:result,results}`). See [Placeholders](Placeholders#language-file-placeholders-safefiller) for the full list.

## Velocity `plugins/xalichat/config.yml`

| Key | Default | Applies on | Meaning |
|---|---|---|---|
| `debug` | `false` | Reload | Enables verbose relay diagnostic logging. |
| `tab-completion.enable` | `true` | Reload | Sends proxy-wide player lists to backend servers for `/msg` tab completion. |
| `tab-completion.debounce` | `500` | Reload | Milliseconds to wait after a join, leave, or vanish before broadcasting a consolidated player list. |
| `cross-server-messages.enable` | `true` | Reload | Global toggle for cross-server `/msg` and `/reply` across the proxy. |
| `cross-server-messages.servers` | `[]` | Reload | Server name patterns from `velocity.toml` (supports `*` and `?` wildcards, e.g. `skyblock-*`). Empty means every server. Both sender and receiver servers must match. |
| `redis.enable` | `false` | Reload | Enables Redis announcement sync and `log-pings` on the proxy. |
| `redis.host` | `"localhost"` | Reload | Redis/Valkey hostname. |
| `redis.port` | `6379` | Reload | Redis/Valkey port. |
| `redis.username` | `""` | Reload | Redis ACL username. |
| `redis.password` | `""` | Reload | Redis password. |
| `redis.ssl` | `false` | Reload | Enables TLS for Redis. |
| `redis.prefix` | `"xalichat"` | Reload | Key and channel prefix; must match backend servers. |
| `log-pings` | `true` | Reload | Listens for Redis log pings from servers so Plan's `/xalichat` page skips unchanged database polls. |
| `plan.page` | `true` | Reload | Serves `/xalichat` on Velocity's Plan web server and embeds the log inside XaliChat's Plan cards. |
| `plan.messages` | `true` | Reload | Lets Plan users with `xalichat.messages` read logged private messages. |
| `staff.history` | `true` | Reload | Registers XaliChat's database logs with XaliStaff's chat history search on Velocity (connects the database even if `plan.page` is `false`). |
| `staff.messages` | `true` | Reload | Includes logged private messages in XaliStaff history for staff holding `xalichat.messages`. |
| `database.type` | `"mariadb"` | Reload | Read-only log database type: `mariadb`, `mysql`, or `sqlite`. |
| `database.table-prefix` | `"xalichat_"` | Restart | Must match backend servers' `database.table-prefix`. |
| `database.sqlite.filename` | `"xalichat.db"` | Reload | SQLite file path relative to `plugins/xalichat/` (standalone proxy testing only). |
| `database.mysql.host` | `"localhost"` | Reload | Shared database host. |
| `database.mysql.port` | `3306` | Reload | Shared database port. |
| `database.mysql.database` | `"xalichat"` | Reload | The servers' XaliChat database (not Plan's database). |
| `database.mysql.username` | `"root"` | Reload | Read-only (`SELECT`) database user. |
| `database.mysql.password` | `""` | Reload | Database password. |
| `database.mysql.use-ssl` | `false` | Reload | Enables TLS. |
| `database.mysql.pool-size` | `3` | Reload | HikariCP connection pool size for read-only log queries. |
