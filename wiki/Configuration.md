# Configuration

XaliChat keeps its main files in just a few places:

| Platform | File | What It Holds |
|---|---|---|
| Paper / Folia | `plugins/XaliChat/config.yml` | All main server settings in one file. |
| Paper / Folia | `plugins/XaliChat/language/<language>.yml` | Every player-facing message and format. |
| Paper / Folia | `plugins/XaliChat/announcements.yml` | Timed and manual announcements for this server. |
| Velocity | `plugins/xalichat/config.yml` | Proxy relay, Redis, Plan, XaliStaff, and read-only DB settings. |
| Velocity | `plugins/xalichat/announcements.yml` | Master announcements synced across your network. |

> [!NOTE]
> XaliChat keeps all Paper settings inside one `config.yml` file. You do not need to hunt through separate `channels.yml`, `formats.yml`, `filters.yml`, or `discord.yml` files.

## Example Configurations

### Single-Server Setup

**File:** `plugins/XaliChat/config.yml`
```yaml
language: "en-us"                                                  # Language file inside language/
chat-format: "{vault_prefix}{player}{vault_suffix}&7: &f{message}" # Public chat layout
protocolor: true                                                   # Format colors in tab lists and scoreboards

interactive-chat:
  enable: true                                                     # Allow [item], [inv], [ender], and [ping]
  private-messages: true                                           # Also allow tags in /msg and /reply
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
    replacement: "&b&n[Inventory]"                                 # Clickable text shown in chat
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
      permission: "xalichat.interactive.custom.coords"             # Leave "" to allow everyone

nickname:
  enable: true                                                     # Enable /nickname
  remote: false                                                    # Keep nicknames in local SQLite
  max-length: 16                                                   # Max visible characters (1..64)
  unique: true                                                     # Block duplicate nicknames

characters:
  mode: "allow"                                                    # allow | alert | strip | block
  messages: true                                                   # Also check /msg and /reply
  allow: ""                                                        # Extra characters to allow, e.g. "éñü"

logging:
  chat:
    database: true                                                 # Save public chat to the database
  commands:
    database: true                                                 # Save commands to the database
  messages:
    enable: false                                                  # Save private messages to the database
```

### Multi-Server Network (MariaDB + Redis)

Add this to each Paper server's `config.yml`, setting `database.server-name` to match `velocity.toml`:

**File:** `plugins/XaliChat/config.yml`
```yaml
cross-server-messages: true     # Allow /msg and /reply across Velocity servers
log-pings: true                 # Notify Plan via Redis when new logs are written

database:
  type: "mariadb"               # Use "mariadb" for MariaDB, "mysql" for MySQL
  table-prefix: "xalichat_"     # Shared prefix across all servers
  server-name: "survival"       # Unique name matching velocity.toml
  mysql:
    host: "10.0.0.10"
    port: 3306
    database: "xalichat"
    username: "xalichat"
    password: "change-me"
    use-ssl: false
    pool-size: 10

redis:
  enable: true                  # Sync announcements.yml and log pings over Redis
  host: "10.0.0.10"
  port: 6379
  username: ""
  password: "change-me"
  ssl: false
  prefix: "xalichat"            # Must match Velocity and all backend servers

nickname:
  enable: true
  remote: true                  # Store nicknames in the shared database
```

Set matching Redis details and a read-only database login on Velocity:

**File:** `plugins/xalichat/config.yml`
```yaml
cross-server-messages:
  enable: true                  # Allow cross-server /msg and /reply
  servers: []                   # Empty allows all servers; wildcards like "skyblock-*" work

log-pings: true                 # Listen for Redis log pings for faster Plan updates

redis:
  enable: true
  host: "10.0.0.10"
  port: 6379
  username: ""
  password: "change-me"
  ssl: false
  prefix: "xalichat"

plan:
  page: true                    # Serve the /xalichat web log page on Velocity's Plan
  messages: true                # Allow Plan users with xalichat.messages to view PMs

staff:
  history: true                 # Share database logs with XaliStaff on Velocity
  messages: true                # Include PMs for staff with xalichat.messages

database:
  type: "mariadb"
  table-prefix: "xalichat_"
  mysql:
    host: "10.0.0.10"
    port: 3306
    database: "xalichat"
    username: "xalichat_ro"     # Read-only (SELECT) user
    password: "change-me"
    use-ssl: false
    pool-size: 3
```

> [!NOTE]
> Notice the shape of `cross-server-messages` differs by platform: on **Paper** it is a simple `true`/`false` switch (`cross-server-messages: true`), while on **Velocity** it is a section with `enable` and a `servers` filter list.

## Plugin Files

### Paper (`plugins/XaliChat/`)

| Path | Purpose |
|---|---|
| `config.yml` | Main Paper settings file. Created on first start. |
| `language/<language>.yml` | Player messages and formats. Chosen by `language` in `config.yml` (default `en-us.yml`). |
| `announcements.yml` | Timed and manual announcements for this server. See [Announcements and Network](Announcements-and-Network). |
| `announcements.state.json` | Sync timestamps for `announcements.yml`. Always keep it beside `announcements.yml`. |
| `xalichat.db` | Local SQLite database when `database.type` is `sqlite` (also holds nicknames if EssentialsX and CMI are absent). |
| `nicknames.db` | Local nickname file used **only** when `database.type` is `mariadb`/`mysql`, `nickname.remote` is `false`, and EssentialsX/CMI are absent. |
| `exports/` | Plain-text log exports created by `/chatlog export` and read by `/chatlog import`. |
| `assets/` | Cached Minecraft client jar (`<version>-client.jar`) used to render Discord item images. |

### Velocity (`plugins/xalichat/`)

| Path | Purpose |
|---|---|
| `config.yml` | Relay, Redis, Plan web viewer, XaliStaff history, and read-only database settings. |
| `announcements.yml` | Master announcement file synced to all Paper servers when Redis is enabled. |
| `announcements.state.json` | Save timestamps for the master `announcements.yml`. |
| `libraries/` | Runtime libraries downloaded and verified on first start. |

## File Handling, Reloading, and Upgrades

- **Safe file loading**: XaliChat only creates YAML files when they are missing and never overwrites your edits. Unknown keys are ignored, and your comments stay intact. If a file has a YAML mistake, XaliChat keeps your last working settings running (and keeps the last valid `announcements.yml` in `announcements.yml.bak`).
- **Normal updates vs. automatic migrations**:
  - **Normal updates**: Missing keys simply fall back to default values without touching your file. For `config.yml` or `language/<language>.yml`, you can rename the file and reload if you want to inspect a fresh copy with comments for new keys.
  - **Automatic `config-version` upgrades**: When XaliChat upgrades an older `config.yml` format (like version `1` to `2`), it backs up your old file to `config.yml.v<n>.bak`, updates only the changed keys without wiping unrelated comments, and checks the result before saving.
- **Reloading**: Run `/xalichat reload` on Paper to reload `config.yml`, `language/<language>.yml`, and `announcements.yml`. On Velocity, run `/xalichatv reload` for the proxy or `/xalichatv greload` to reload both Velocity and every server with at least one online player.

> [!WARNING]
> **Never rename and reload a Redis-synced `announcements.yml`!** If Redis sync is enabled and you rename `announcements.yml` away, XaliChat treats the missing keys as deletions and removes them across your entire network. To back up or restore announcements safely, always copy `announcements.yml` and `announcements.state.json` together while the server is stopped (or edit a separate copy outside the plugin folder).

## Paper `config.yml` Reference

### Core Settings

| Key | Default | Applies On | Meaning |
|---|---|---|---|
| `config-version` | `2` | Startup / Reload | Tracks config upgrades. Do not edit this by hand. |
| `debug` | `false` | Reload | Prints detailed diagnostic logs to console. |
| `language` | `"en-us"` | Reload | Language file inside `plugins/XaliChat/language/<language>.yml`. Unsafe paths fall back to `en-us`. |
| `chat-format` | `"<{player}> {message}"` | Reload | Public chat template. Supports `{player}`, `{message}`, `{vault_prefix}`, `{vault_suffix}`, `{vault_group}`, PlaceholderAPI (`%...%`, `%rel_...%`), and Nexo `<glyph:...>`/`<shift:...>` tags. Old `{0}` and `{1}` placeholders still work. |
| `protocolor` | `true` | Reload | Uses PacketEvents (preferred) or ProtocolLib to color tab lists, scoreboards, boss bars, titles, items, and entity names. |
| `cross-server-messages` | `true` | Reload | Lets `/msg` and `/reply` reach players on other servers behind Velocity. |
| `log-pings` | `true` | Reload | Sends at most one Redis ping per second after saving logs so Plan's `/xalichat` page updates without extra database polling. Needs `redis.enable: true`. |

### `interactive-chat`

Expands interactive tags in public chat (and in `/msg`/`/reply` when `private-messages: true`) in one pass, matching longer tags first. Blank entries in `placeholders` are ignored; an empty list turns that tag off even if `enable: true`. Applies on reload.

| Key | Default | Meaning |
|---|---|---|
| `interactive-chat.enable` | `true` | Master toggle for interactive chat tags. |
| `interactive-chat.private-messages` | `true` | Expands tags in `/msg` and `/reply`. Cross-server PMs expand `item`, `ping`, and `custom`; `inventory` and `ender-chest` stay same-server only. |
| `interactive-chat.item.enable` | `true` | Shows the player's held item (`xalichat.interactive.item`). |
| `interactive-chat.item.placeholders` | `["[item]", "[i]", "[hand]"]` | Words that expand into the held item. |
| `interactive-chat.inventory.enable` | `true` | Adds clickable inventory previews (`xalichat.interactive.inventory`). |
| `interactive-chat.inventory.placeholders` | `["[inv]", "[inventory]"]` | Words that trigger an inventory preview. |
| `interactive-chat.inventory.replacement` | `"&b&n[Inventory]"` | Clickable chat text (and plain Discord text). Leave blank to use the typed word in underlined aqua. |
| `interactive-chat.ender-chest.enable` | `true` | Adds clickable ender chest previews (`xalichat.interactive.ender`). |
| `interactive-chat.ender-chest.placeholders` | `["[ender]", "[ec]", "[enderchest]"]` | Words that trigger an ender chest preview. |
| `interactive-chat.ender-chest.replacement` | `"&b&n[Ender Chest]"` | Clickable chat text (and plain Discord text). |
| `interactive-chat.ping.enable` | `true` | Shows player ping as `[<ms>ms]` (`xalichat.interactive.ping`). |
| `interactive-chat.ping.placeholders` | `["[ping]"]` | Words that expand into ping. |
| `interactive-chat.custom.<key>` | `{}` (empty) | Custom tags with `enable` (`true`), `placeholders` (list), `replacement` (supports `{player}`, `{placeholder}`, `{vault_prefix}`, `{vault_suffix}`, `{vault_group}`, and PlaceholderAPI), and `permission` (`""` allows everyone). |

### `database`

| Key | Default | Applies On | Meaning |
|---|---|---|---|
| `database.type` | `"sqlite"` | Restart | Database driver: `sqlite`, `mariadb`, or `mysql`. Use `mariadb` for MariaDB servers. |
| `database.table-prefix` | `"xalichat_"` | Restart | Prefix for table names (`[A-Za-z0-9_]*`). Changing it creates fresh empty tables. |
| `database.server-name` | `"server"` | Restart | Unique name for this server. Match `velocity.toml` and Plan's server name. |
| `database.sqlite.filename` | `"xalichat.db"` | Restart | SQLite filename inside `plugins/XaliChat/`. |
| `database.mysql.host` | `"localhost"` | Restart | MariaDB or MySQL host address. |
| `database.mysql.port` | `3306` | Restart | MariaDB or MySQL port. |
| `database.mysql.database` | `"xalichat"` | Restart | Database name. |
| `database.mysql.username` | `"root"` | Restart | Database username. |
| `database.mysql.password` | `""` | Restart | Database password. |
| `database.mysql.use-ssl` | `false` | Restart | Turns on TLS (encrypted network traffic) and checks the database server's security certificate and address (`sslMode=verify-full` for MariaDB, `sslMode=VERIFY_IDENTITY` for MySQL) to block impostor servers. |
| `database.mysql.pool-size` | `10` | Restart | Maximum number of open database connections kept ready. |

### `redis`

Redis (a fast shared memory server) syncs `announcements.yml` and carries `log-pings`. Every Paper server and Velocity must share the same host and `prefix`.

| Key | Default | Applies On | Meaning |
|---|---|---|---|
| `redis.enable` | `false` | Reload | Turns on Redis sync. When `false`, announcements stay local to each server. |
| `redis.host` | `"localhost"` | Reload | Redis or Valkey host address. |
| `redis.port` | `6379` | Reload | Redis or Valkey port. |
| `redis.username` | `""` | Reload | Redis ACL (named user login) username. Leave blank if your Redis server only uses a password. |
| `redis.password` | `""` | Reload | Redis password. |
| `redis.ssl` | `false` | Reload | Turns on TLS (encrypted traffic to Redis). |
| `redis.prefix` | `"xalichat"` | Reload | Prefix for Redis keys and channels (`<prefix>:announcements`, `<prefix>:announcements:changed`, `<prefix>:logs:changed`). Change this if two networks share one Redis server. |

> [!NOTE]
> `log-pings` is a top-level setting next to `redis`, not inside it. Move any older `redis.log-pings` entry to the top level.

### `nickname`

| Key | Default | Applies On | Meaning |
|---|---|---|---|
| `nickname.enable` | `true` | Restart (command) / Reload | Turns on `/nickname`. When `false`, nickname commands are not registered at startup. |
| `nickname.remote` | `false` | Restart | Applies only when EssentialsX and CMI are absent and your main database is MariaDB/MySQL. Set `true` to store nicknames in that shared database; leave `false` to keep them locally in `plugins/XaliChat/nicknames.db`. When `database.type` is `sqlite`, nicknames always stay inside `xalichat.db`. |
| `nickname.max-length` | `16` | Reload | Maximum visible characters (not counting color codes). Values below `1` become `1`, and values above `64` become `64`. |
| `nickname.unique` | `true` | Reload | Stops players from taking a nickname that matches another player's nickname or real username. |

### `command-overrides`

Controls whether XaliChat claims plain command aliases (without a leading `x`) at startup. Setting an entry to `false` lets vanilla or another plugin keep those plain aliases, while `/x<command>`, `/x<alias>`, and `/xalichat <subcommand>` keep working. All entries default to `true` and require a **restart**.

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

Limits player-typed chat to standard printable English keyboard characters — letters, numbers, spaces, and basic symbols (Unicode range `U+0020`–`U+007E`). Applies on reload.

| Key | Default | Meaning |
|---|---|---|
| `characters.mode` | `"allow"` | `allow` (off), `alert` (deliver and alert console + staff with `xalichat.admin.alert.characters`), `strip` (remove disallowed characters, warn sender, cancel if nothing is left), or `block` (cancel and tell sender which characters were blocked). Invalid values act like `allow`. |
| `characters.messages` | `true` | Applies the same check to player `/msg` and `/reply` messages (console is exempt). |
| `characters.allow` | `""` | Extra characters to allow, written together (for example `"éñü"`). |

### `plan`

Controls Plan (Player Analytics) integration on Paper. Changes require a **restart**.

| Key | Default | Meaning |
|---|---|---|
| `plan.enable` | `true` | Master toggle for Paper's Plan stats and `/xalichat` web page. |
| `plan.chat` | `true` | Shows chat totals and recent messages in Plan (needs `logging.chat.database: true`). |
| `plan.commands` | `true` | Shows command totals and recent commands in Plan (needs `logging.commands.database: true`). |
| `plan.rows` | `25` | Number of recent entries shown in Plan's built-in tables (max `100`). |
| `plan.page` | `true` | Hosts `/xalichat` when Plan's web server runs on this server. Safe to leave `true` behind Velocity. |

### `discord`

Controls DiscordSRV-Ascension (3.0) item and inventory previews. Applies on reload.

| Key | Default | Meaning |
|---|---|---|
| `discord.interactive-embeds` | `true` | Attaches rendered Minecraft PNG images and interactive buttons to Discord messages for `[item]`, `[inv]`, and `[ender]`. |
| `discord.download-assets` | `true` | Downloads and caches the matching vanilla Minecraft client jar in `plugins/XaliChat/assets/` for item textures, fonts, and models. |
| `discord.resource-pack` | `""` | Optional path to a resource pack zip layered over vanilla textures. Leave empty to use Nexo's live pack automatically or auto-detect Nexo, Oraxen, or ItemsAdder zip files. |

### `logging`

| Key | Default | Meaning |
|---|---|---|
| `logging.chat.database` | `true` | Saves public chat to the database. When `false` (or if the database fails), falls back to `CHATLOG\|...` lines in the server log. `/chatlog` reads those text lines only when this is `false`. |
| `logging.commands.database` | `true` | Saves commands to the database. When `false` (or if the database fails), falls back to `CMDLOG\|...` lines in the server log. |
| `logging.commands.ignored-commands` | `["login", "l", "register", "reg", "unregister", "changepassword", "changepass", "2fa", "totp", "xmessage", "xmsg", "msg", "tell", "w", "whisper", "m", "r", "reply"]` | Command names (case-insensitive, without plugin prefix) skipped by command logging. |
| `logging.messages.enable` | `false` | Saves `/msg` and `/reply` (including console messages) to the database on the sender's server. Never written to plain server logs. |

## Paper `language/<language>.yml`

Every player-facing message lives in `plugins/XaliChat/language/<language>.yml` (default `en-us.yml`) under two top-level sections:

- **`commands`**: Help lines, permission errors, and templates for `message`, `reload`, `spam`, `ignore`, `mute`, `command-spy`, `social-spy`, `chat-log`, `nickname`, `interactive`, `broadcast`, `announce`, and `characters`.
- **`staff`**: Labels for XaliChat's XaliStaff channels (`command-spy: "Command Spy"` and `social-spy: "Social Spy"`), which XaliStaff's client mod groups into tabs (using `xalistaff.channel.command-spy` and `xalistaff.channel.social-spy`).

Here is a short snippet from `language/en-us.yml`:

**File:** `plugins/XaliChat/language/en-us.yml`
```yaml
commands:
  no-permission: "You don't have permission to use this command."
  message:
    player:
      # Placeholders: {sender}, {target}, {message}
      sender: "&7To {target}: {message}"
      target: "&7From {sender}: {message}"
    target-offline: "{player} is offline."
    declined: "{player} isn't accepting messages from you."
  broadcast:
    # Placeholders: {message}
    format: "&8[&6Broadcast&8] &f{message}"
  interactive:
    # Placeholders: {player}
    inventory-title: "{player}'s inventory"
    ender-title: "{player}'s ender chest"

staff:
  command-spy: "Command Spy"
  social-spy: "Social Spy"
```

Templates support named placeholders like `{player}`, `{target}`, `{message}`, `{elements|number}`, and `{elements|plural:result,results}`. See [Placeholders](Placeholders#language-file-placeholders) for the full list.

## Velocity `plugins/xalichat/config.yml` Reference

### Relay and Cross-Server Messaging

| Key | Default | Applies On | Meaning |
|---|---|---|---|
| `debug` | `false` | Reload | Prints detailed relay logs to console. |
| `tab-completion.enable` | `true` | Reload | Shares the network-wide player list with Paper servers for `/msg` tab completion. |
| `tab-completion.debounce` | `500` | Reload | Debounce delay in milliseconds — waits briefly after joins, leaves, or vanish changes so rapid updates bundle into one player-list sync. |
| `cross-server-messages.enable` | `true` | Reload | Master toggle for cross-server `/msg` and `/reply`. |
| `cross-server-messages.servers` | `[]` | Reload | Allowed server name patterns from `velocity.toml` (`*` and `?` wildcards, e.g. `skyblock-*`). Empty allows every server. Both servers must match. |

### Redis and Log Pings

| Key | Default | Applies On | Meaning |
|---|---|---|---|
| `redis.enable` | `false` | Reload | Enables Redis announcement sync and `log-pings` on Velocity. |
| `redis.host` | `"localhost"` | Reload | Redis or Valkey host address. |
| `redis.port` | `6379` | Reload | Redis or Valkey port. |
| `redis.username` | `""` | Reload | Redis ACL (named user login) username. Leave blank if unused. |
| `redis.password` | `""` | Reload | Redis password. |
| `redis.ssl` | `false` | Reload | Turns on TLS (encrypted traffic to Redis). |
| `redis.prefix` | `"xalichat"` | Reload | Key and channel prefix. Must match all Paper servers. |
| `log-pings` | `true` | Reload | Listens for Redis log pings so Plan's `/xalichat` page avoids extra database queries. |

### Plan and XaliStaff Integration

| Key | Default | Applies On | Meaning |
|---|---|---|---|
| `plan.page` | `true` | Reload | Serves `/xalichat` on Velocity's Plan web server and embeds logs into XaliChat's Plan cards. |
| `plan.messages` | `true` | Reload | Lets Plan web users with `xalichat.messages` view logged private messages. |
| `staff.history` | `true` | Reload | Connects XaliChat's log database to XaliStaff's history search on Velocity (works even when `plan.page` is `false`). |
| `staff.messages` | `true` | Reload | Includes logged private messages in XaliStaff history for staff with `xalichat.messages`. |

### Read-Only Database Connection

| Key | Default | Applies On | Meaning |
|---|---|---|---|
| `database.type` | `"mariadb"` | Reload | Database driver for reading logs: `mariadb`, `mysql`, or `sqlite`. |
| `database.table-prefix` | `"xalichat_"` | Restart | Must match your Paper servers' `database.table-prefix`. |
| `database.sqlite.filename` | `"xalichat.db"` | Reload | SQLite path inside `plugins/xalichat/` (for standalone proxy testing only). |
| `database.mysql.host` | `"localhost"` | Reload | Shared database host address. |
| `database.mysql.port` | `3306` | Reload | Shared database port. |
| `database.mysql.database` | `"xalichat"` | Reload | The servers' XaliChat database (not Plan's database). |
| `database.mysql.username` | `"root"` | Reload | Read-only (`SELECT`) database username. |
| `database.mysql.password` | `""` | Reload | Database password. |
| `database.mysql.use-ssl` | `false` | Reload | Turns on TLS (encrypted network traffic) and checks the database server's security certificate and address (`sslMode=verify-full` for MariaDB, `sslMode=VERIFY_IDENTITY` for MySQL). |
| `database.mysql.pool-size` | `3` | Reload | Maximum number of open read-only database connections kept ready. |
