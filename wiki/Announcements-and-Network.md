# Announcements and Network

This page covers timed and manual announcements, Redis sync, the Velocity network relay, `/chatlog`, Plan's web log viewer, and XaliStaff history search.

## Announcements (`announcements.yml`)

Each Paper server reads `plugins/XaliChat/announcements.yml`. On a network with Redis, Velocity keeps the master copy in `plugins/xalichat/announcements.yml`. Each top-level key is one announcement.

**File:** `plugins/XaliChat/announcements.yml`
```yaml
# Scheduled Discord reminder every 30 minutes (starts 5 minutes after boot)
"discord":
  enable: true
  delay: 300                      # Seconds before the first run
  repeat: 1800                    # Seconds between runs
  actions:
  - message:
    - "========================================"
    - ""
    - "Join the Discord: https://discord.gg/example"
    - ""
    - "========================================"
  - command: "playsound minecraft:block.note_block.pling master @a"
  - delay: 2s 10t                 # Wait 2.5 seconds (2 seconds + 10 ticks)
  - command: "another-command"

# Manual announcement targeting one player on skyblock servers
"rank-titan":
  servers:
  - "skyblock-*"                  # Only runs on servers matching this pattern
  actions:
  - condition: "%discordsrv_linked%"
    'true':
    - message: "%player_name% purchased Titan rank!"
    - condition: '%luckperms_group% != "titan"'
      'true':
      - command: "lp user {uuid} parent add titan"
      - command: "playsound minecraft:entity.player.levelup master @a"
      'false':
      - message: "You already have this rank"
    'false':
    - message:
      - "&cLink your Discord first"
      - "<click:open_url:'https://discord.gg/example'>Join here</click>"
```

Run an announcement manually:

```text
/xannounce discord
/xgannounce rank-titan Steve
```

**What players see when `/xannounce discord` runs:**

```text
========================================

Join the Discord: https://discord.gg/example

========================================
```

### Announcement Options

| Key | Default | Meaning |
|---|---|---|
| `enable` | `true` | Set `false` to disable the announcement everywhere, including `/xannounce` and `/xgannounce`. |
| `delay` | `0` | Seconds to wait before the first timed run. |
| `repeat` | `0` | Seconds between timed runs (`0` runs once if `delay > 0`). If both are `0`, it only runs manually. |
| `servers` | `[]` (all) | Server patterns matching `velocity.toml` and `database.server-name` (`*` and `?` wildcards). Empty targets every server. Local `/xannounce` ignores this filter. |
| `actions` | `[]` | Ordered list of steps run from top to bottom. |

> [!NOTE]
> Empty servers never run announcements or their console commands. Timed runs skip empty servers and try again next interval, and manual runs report that nobody is online.

### Action Steps

Each step under `actions` has **one** key:

| Key | Value | What It Does |
|---|---|---|
| `message` | One string or a list of strings | Sends to online players who have not turned on `/silence broadcasts`. Console logs one short summary line (`Announcement <key>`). Supports `&` codes, `&#RRGGBB`, CMI gradients (`{#a0a>}...{#fff<}`), and MiniMessage (`<gradient:...>`, `<click:...>`). Use `""` for a blank line. |
| `command` | Command text | Runs as console on the global thread. Leading `/` is optional. |
| `delay` | Duration or number | Pauses before the next step. Mix `t` (ticks), `ms`, `s`, `m`, `h`, and `d`; bare numbers count as seconds (`2s 10t` = 2.5 seconds). |
| `condition` | Check expression | Runs `'true'` if the check passes, or `'false'` if it fails. Either branch can be omitted or nested. |

- **Conditions**: Placeholders fill in first. Single values pass for `true`, `yes`, `on`, or `1` (any case) and fail for anything else (including missing placeholders). Comparisons support `==`, `!=`, `>=`, `<=`, `>`, and `<`. Numbers compare numerically; text compares for exact match on `==` and `!=`. Quotes around values are stripped (`%luckperms_group% != "titan"`), and operators are parsed before placeholders expand so player data cannot hijack a check.
- **Placeholders**: `{name}`, `{uuid}` (with dashes), `%player_name%`, and PlaceholderAPI placeholders resolve for the target player of `/xannounce <key> [player]` or `/xgannounce <key> [player]`. Without a target player, `message` lines fill per viewer while `command` and `condition` have no target player.
- **Older formats**: Older `messages:` and `commands:` lists still load automatically (turning `delay 2s` commands into `delay` steps) without rewriting your file.
- **Saving vs. reloading**: Saving `announcements.yml` syncs across Redis right away, but **running timers and changes only take effect after startup, `/xalichat reload`, or `/xalichatv greload`**.

## How Announcements Sync with Redis

When `redis.enable: true` and `redis.prefix` match on Velocity and every Paper server:

- **Master file vs. server copies**: Velocity's `plugins/xalichat/announcements.yml` holds **all** announcements. Each Paper server's file holds only announcements whose `servers` filter matches its `database.server-name`.
- **Edit on any server**: Saving `announcements.yml` on any node syncs only the announcements you added, changed, or deleted.
- **Newest edit wins**: Redis tracks each change's age using `announcements.state.json`, so minor clock differences between servers will not overwrite newer edits.
- **Changing `servers` vs. deleting**: If you change an announcement's `servers` filter so a server no longer matches, it disappears from that server's file without deleting it from Redis or Velocity.
- **Safe against YAML mistakes**: If a file has a syntax error, XaliChat logs the problem and keeps your running announcements active. It skips syncing to Redis and saves the last valid copy in `announcements.yml.bak`.
- **Keep the state file**: Always copy `announcements.state.json` alongside `announcements.yml` if you move files between servers.

### Keeping Comments and Layout

XaliChat edits `announcements.yml` one block at a time instead of rewriting the whole file:

**File:** `plugins/XaliChat/announcements.yml`
```yaml
# Lobby header comment         <- separated by a blank line: stays local to this file

# Remind players to vote.      <- directly above key: travels with "vote"
"vote":
  repeat: 1800                 # inline comment: travels with "vote"
  actions:
  # - message: "Old line"      <- inside block: travels with "vote"
  - message: "&6Vote for us!"
```

- Comments right above an announcement, inline comments, quotes, and key order travel with that announcement.
- Top-of-file headers, footers, blank lines, and comments separated by a blank line stay local to that server.
- Announcements you did not touch are left exactly as written.

> [!WARNING]
> Turn on Redis persistence on a persistent disk — either AOF (append-only file) logging with `appendonly yes` and `appendfsync everysec` (which saves changes to disk every second), or RDB snapshots (periodic full backups). Otherwise, announcements you deleted while a server was offline can come back after a Redis restart.

> [!WARNING]
> Redis traffic is **not** signed with your Velocity secret. Because announcements can run console commands, always set a strong Redis password and keep Redis off the public internet.

## Velocity Network Relay

When `xali-chat-<version>-velocity.jar` is installed and modern forwarding is enabled, Paper servers and Velocity relay network features automatically:

- **Cross-server private messages**: Relays `/msg` and `/reply` across servers, including held-item previews, ping, custom tags, clickable links, vanish checks, and SocialSpy priorities. It also reports back whether the message was delivered, ignored, declined, or sent to an offline player.
- **Global broadcasts and announcements**: Relays `/xgbroadcast` and `/xgannounce`, plus keeps `/xgannounce` tab completion up to date with enabled master announcements.
- **Network tab completion**: Shares online player lists across servers for `/msg` tab completion (filtering vanished players per viewer when PremiumVanish is installed).
- **Proxy command logging**: Sends Velocity-level commands (such as `/server` or `/glist`) to the player's current Paper server so they are saved in the command log. They appear in Plan and XaliStaff history, not `/chatlog` (which searches public chat only).
- **Network reload**: Lets `/xalichatv greload` trigger `/xalichat reload` on every Paper server with online players.

Every message between Velocity and Paper is signed with your Velocity forwarding secret and includes replay protection. Messages with invalid signatures, forged client origins, or clocks off by more than 60 seconds are dropped automatically. Large messages are split and reassembled automatically.

### How Each Transport Works

| Transport | What It Carries | Requirements | Security |
|---|---|---|---|
| Velocity plugin relay | Cross-server `/msg` and `/reply`, `/xgbroadcast`, `/xgannounce`, player list, proxy commands, spy priorities, `/xalichatv greload`. | Velocity modern forwarding + at least one online player on sending and receiving servers. | Signed with Velocity forwarding secret; 60-second replay window; client packets dropped. |
| Redis | `announcements.yml` sync and Plan `log-pings`. | Shared Redis/Valkey reachable by all servers (works even on empty servers). | Not signed; protect with a password and private network. |
| Shared database | Chat, command, and PM logs, server version heartbeats, ignores, silence settings, optional shared nicknames. | MariaDB/MySQL reachable by Paper servers (and read-only by Velocity for Plan/XaliStaff). | Database login and optional TLS. |

## Chat Logging and `/chatlog`

- **Background batching**: Chat, commands, and private messages save in background batches so chat never lags. If `logging.chat.database` is `false` (or the database fails), public chat falls back to `CHATLOG|...` lines in your server log. If `logging.commands.database` is `false` (or the database fails), commands fall back to `CMDLOG|...` lines. Private messages (`logging.messages.enable: true`) are **only** saved to the database on the sender's server.
- **What `/chatlog` searches**: `/chatlog` queries **public chat only** — never command logs or `CMDLOG|...` lines. It reads `CHATLOG|...` text logs **only** when `logging.chat.database` is `false`, not when a write falls back to the server log during a database outage.
- **Full command names**: Paper saves commands with their plugin prefix (like `/essentials:gmc` or `/eco:pay`). Velocity forwards proxy commands as `<plugin>:<command>` (like `velocity:server`) and respects `logging.commands.ignored-commands`.
- **Searching in game (`/chatlog`)**: Mix any of `player:<name|uuid>`, `since:<duration>` (`30m`, `2h`, `1d`), `text:<word>`, `server:<name|*>`, and `page:<n>`. Results show 9 entries per page (`page:<n>` reuses your last search for 5 minutes, and `server` defaults to your current server):

```text
/chatlog player:Steve since:2h
/chatlog text:diamond server:* since:1d
/chatlog page:2
/chatlog export grief-check player:Steve since:24h
/chatlog import grief-check
```

**What you see in-game:**

```text
Showing page 1/2 (14 results)
2026-04-12 14:21:05
Steve: Trading 12 diamonds at spawn
2026-04-12 14:23:18
Steve: Meet me by the portal
```

- **Exporting and reading files**: `/chatlog export <filename> [filters]` saves plain-text lines (`YYYY-MM-DD HH:MM:SS | <uuid> | <username> | <message>`) into `plugins/XaliChat/exports/<filename>.txt` (filenames allow letters, digits, `.`, `_`, and `-`). `/chatlog import <filename>` displays an export in chat.

## Plan Web Integration

When **Plan (Player Analytics)** is installed and `plan.enable: true` (Paper) or `plan.page: true` (Velocity):

- **Plan pages**:
  - **Player page**: *Chat* and *Commands* tabs with totals and the latest `plan.rows` lines (default `25`, max `100`).
  - **Server page**: 24-hour and total counts for chat, commands, and (when enabled) private messages, plus recent tables.
  - **Network page (Velocity)**: Combined totals across all servers and an embedded network-wide log viewer.
- **Searchable web console (`/xalichat`)**:
  - Shows chat (light blue), commands (deep purple), and private messages (orange) in one newest-first feed.
  - Supports search (`player:<name|uuid>`, `server:<name>`, text highlighting), a zoomable activity chart (`12h`, `24h`, `7d`, `30d`, `All`), right-click **Jump to message**, and automatic 3-second live updates.
  - Automatically matches Plan's theme, sidebar color, and dark mode.
  - Shows a version footer using server heartbeats updated every 5 minutes (highlighting amber if servers run mixed versions).
  - With `redis.enable: true` and `log-pings: true`, servers ping Redis after writing logs so `/xalichat` skips empty database checks.
- **Proxy setup**: On a Velocity network, Plan's web server usually runs on Velocity. Set `plan.page: true` and add a read-only database login to Velocity's `plugins/xalichat/config.yml` (pointing at XaliChat's database, not Plan's database).
- **Plan web permissions**: Plan web login **must be turned on** (unauthenticated access is blocked). Grant Plan web users `xalichat.log` for chat/command logs and `xalichat.messages` for private messages. These are Plan web permissions, not Minecraft permissions.

## XaliStaff Log History (Velocity)

When **XaliStaff** is installed on Velocity and `staff.history: true` in `plugins/xalichat/config.yml`, XaliChat shares its log database with XaliStaff's client mod for scroll-back and server log search:

- **Tabs and permissions**: Public chat appears in `general` (`xalichat.log`), commands in `command-spy` (`xalichat.log`), and private messages in `social-spy` (`xalichat.messages`, when `staff.messages: true`), all alongside `xalistaff.history`.
- **Spy priority checks**: Commands and private messages respect the staff member's command and social spy priorities on their current Paper server. Priorities update on join and spy toggles, and reset when switching servers or disconnecting.
