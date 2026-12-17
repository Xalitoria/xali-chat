# Announcements and Network

This page covers timed and manual announcements, Redis sync, the Velocity network relay, `/chatlog`, Plan's web log viewer, and XaliStaff history search.

## Announcements (`announcements.yml`)

Each Paper server reads `plugins/XaliChat/announcements.yml`. On a network with Redis (a fast shared memory server), Velocity keeps the master copy in `plugins/xalichat/announcements.yml`. Each top-level key is one announcement.

### Simple Timed Announcement

Start with a basic announcement that prints a reminder every 30 minutes (starting 5 minutes after the server boots):

**File:** `plugins/XaliChat/announcements.yml`
```yaml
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
  - command: 'title @a actionbar {"text":"Join our Discord!","color":"aqua"}'
```

Run it manually anytime:

```text
/xannounce discord
```

**What players see when `/xannounce discord` runs:**

```text
========================================

Join the Discord: https://discord.gg/example

========================================
```

### Advanced Example: Conditions With a Subject Player

You can also pass an optional player name when running an announcement manually (`/xannounce <key> <player>` or `/xgannounce <key> <player>`).

> [!IMPORTANT]
> **Subject vs. audience**: The optional `[player]` is the **subject** used to fill placeholders (`{name}`, `{uuid}`, `%...%`) and check conditions. Every `message` step is still a public announcement shown to **everyone online** (who has not muted broadcasts). If you want to message just that one player privately, run a `command` step like `xmsg {name} ...`.

**File:** `plugins/XaliChat/announcements.yml`
```yaml
"rank-titan":
  servers:
  - "skyblock-*"                  # Only runs on servers matching this pattern
  actions:
  - condition: "%discordsrv_linked%"
    'true':
    - message: "&6★ &e%player_name% &7just supported the server with &bTitan &7rank!"
    - condition: '%luckperms_group% != "titan"'
      'true':
      - command: "lp user {uuid} parent add titan"
      - command: "playsound minecraft:entity.player.levelup master @a"
      'false':
      - message: "&7Thanks to &e%player_name% &7for renewing &bTitan &7rank!"
    'false':
    - message: "&6★ &e%player_name% &7just unlocked &bTitan &7rank! Link Discord for bonus perks."
    - command: "xmsg {name} Link your Discord at https://discord.gg/example to claim your bonus perks!"
```

Run it across every `skyblock-*` server using `Steve` as the subject:

```text
/xgannounce rank-titan Steve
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
> Empty servers never run announcements or their console commands. Repeating timed announcements (`repeat > 0`) skip empty servers and try again on the next interval. One-time timed runs (`repeat: 0`, `delay > 0`) are skipped if nobody is online, and manual runs tell you that nobody is online.

### Action Steps

Each step under `actions` has one **action type** (`condition` steps also take `'true'` and `'false'` branches):

| Action Type | Value | What It Does |
|---|---|---|
| `message` | One string or a list of strings | Sends to **every** online player who has not turned on `/silence broadcasts`. Console logs one short summary line (`Announcement <key>`). Supports `&` codes, `&#RRGGBB`, CMI gradients (`{#a0a>}...{#fff<}`), and MiniMessage (`<gradient:...>`, `<click:...>`). Use `""` for a blank line. |
| `command` | Command text | Runs as console on the global thread. Leading `/` is optional. |
| `delay` | Duration or number | Pauses before the next step. Mix `t` (ticks), `ms`, `s`, `m`, `h`, and `d`; bare numbers count as seconds (`2s 10t` = 2.5 seconds). |
| `condition` | Check expression | Runs `'true'` if the check passes, or `'false'` if it fails. Either branch can be omitted or nested. |

- **Conditions**:
  - Single values pass for `true`, `yes`, `on`, or `1` (any case) and fail for anything else (including missing placeholders).
  - Comparisons support `==`, `!=`, `>=`, `<=`, `>`, and `<`. Numbers compare as numbers; text compares for exact match on `==` and `!=`. Quotes around values are stripped (`%luckperms_group% != "titan"`).
  - XaliChat splits the comparison operator **before** filling placeholders. For example, in `%player_name% == "Admin"`, even if a player's value contained `==`, it stays plain text on the left side and cannot trick the check.
- **Subject vs. viewer placeholders**:
  - When you pass a `[player]` subject (`/xannounce <key> Steve` or `/xgannounce <key> Steve`), `{name}`, `{uuid}` (with dashes), `%player_name%`, and PlaceholderAPI placeholders resolve for that subject across `message`, `command`, and `condition` — while every eligible online player still sees `message` steps.
  - Without a subject (like timed runs), `message` lines fill separately for each viewer, while `command` and `condition` have no subject player.
- **Older formats**: Older `messages:` and `commands:` lists still load automatically (turning `delay 2s` commands into `delay` steps) without rewriting your file.
- **Saving vs. reloading**: Saving `announcements.yml` syncs across Redis right away, but **running timers and changes only take effect after startup, `/xalichat reload`, or `/xalichatv greload`**.

## How Announcements Sync with Redis

Redis is a fast shared memory server that lets your Velocity proxy and Paper servers stay in sync even when a server has zero players online. When `redis.enable: true` and `redis.prefix` match on Velocity and every Paper server:

- **Master file vs. server copies**: Velocity's `plugins/xalichat/announcements.yml` holds **all** announcements. Each Paper server's file holds only announcements whose `servers` filter matches its `database.server-name`.
- **Edit on any server or proxy**: Saving `announcements.yml` on any Paper server or on Velocity syncs only the announcements you added, changed, or deleted.
- **Newest edit wins**: Redis tracks each change's age using `announcements.state.json`, so minor clock differences between servers will not overwrite newer edits.
- **Changing `servers` vs. deleting**: If you change an announcement's `servers` filter so a server no longer matches, it disappears from that server's file without deleting it from Redis or Velocity.
- **Safe against YAML mistakes**: If a file has a syntax error, XaliChat logs the problem and keeps your running announcements active. It skips syncing to Redis and saves the last valid copy in `announcements.yml.bak`.
- **Keep the state file**: Always copy `announcements.state.json` alongside `announcements.yml` if you move files between servers. Never rename `announcements.yml` and reload while Redis sync is on (that deletes those announcements across the network).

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
> Turn on Redis save-to-disk storage on a real disk — either **AOF** (`appendonly yes` and `appendfsync everysec`, which logs changes to disk every second) or **RDB** (periodic full snapshots). Otherwise, announcements you deleted while a server was offline can come back after a Redis restart.

> [!WARNING]
> Redis traffic is **not** signed with your Velocity secret. Because announcements can run console commands, always set a strong Redis password and keep Redis off the public internet.

## Velocity Network Relay

When `xali-chat-<version>-velocity.jar` is installed and modern forwarding is enabled, Paper servers and Velocity relay network features automatically:

- **Cross-server private messages**: Relays `/msg` and `/reply` across servers, including held-item previews, ping, custom tags, clickable links, vanish checks, and SocialSpy priorities. It also reports back whether the message was delivered, ignored, declined, or sent to an offline player.
- **Global broadcasts and announcements**: Relays `/xgbroadcast` and `/xgannounce`, plus keeps `/xgannounce` tab completion up to date with enabled master announcements.
- **Network tab completion**: Shares online player lists across servers for `/msg` tab completion (filtering vanished players per viewer when PremiumVanish is installed).
- **Proxy command logging**: Sends Velocity-level commands (such as `/server` or `/glist`) to the player's current Paper server so they are saved in the command log. They appear in Plan and XaliStaff history, not `/chatlog` (which searches public chat only).
- **Network reload**: Lets `/xalichatv greload` trigger `/xalichat reload` on every Paper server with online players.

Every message between Velocity and Paper is signed with your Velocity forwarding secret. Old copies expire after **60 seconds** (so someone cannot resend an old packet later), fake messages from game clients are dropped, and large messages split and rejoin automatically.

### How Each Transport Works

| Transport | What It Carries | Requirements | Security |
|---|---|---|---|
| Velocity plugin relay | Cross-server `/msg` and `/reply`, `/xgbroadcast`, `/xgannounce`, player list, proxy commands, spy priorities, `/xalichatv greload`. | Velocity modern forwarding + at least one online player on sending and receiving servers. | Signed with Velocity forwarding secret; messages expire after 60 seconds; client packets dropped. |
| Redis | `announcements.yml` sync and Plan `log-pings`. | Shared Redis/Valkey reachable by all servers (works even on empty servers). | Not signed; protect with a password and private network. |
| Shared database | Chat, command, and PM logs, server version check-ins, ignores, silence settings, optional shared nicknames. | MariaDB/MySQL reachable by Paper servers (and read-only by Velocity for Plan/XaliStaff). | Database login and optional TLS. |

## Chat Logging and `/chatlog`

- **Background saving**: Chat, commands, and private messages are grouped and saved in the background (batched) to keep chat responsive. If `logging.chat.database` is `false` (or the database fails), public chat falls back to `CHATLOG|...` lines in your server log. If `logging.commands.database` is `false` (or the database fails), commands fall back to `CMDLOG|...` lines. Private messages (`logging.messages.enable: true`) are **only** saved to the database on the sender's server.
- **What `/chatlog` searches**: `/chatlog` queries **public chat only** — never command logs or `CMDLOG|...` lines. It reads `CHATLOG|...` text logs **only** when `logging.chat.database` is `false`, not when a write falls back to the server log during a database outage.
- **Full command names**: Paper saves commands with their plugin prefix (like `/essentials:gmc` or `/eco:pay`). Velocity forwards proxy commands as `<plugin>:<command>` (like `velocity:server`) and respects `logging.commands.ignored-commands`.
- **Searching in game (`/chatlog`)**: Mix any of `player:<name|uuid>`, `since:<duration>` (`30m`, `2h`, `1d`), `text:<word>`, `server:<name|*>`, and `page:<n>`. Each search or export returns up to **500 matching entries** (newest first) and shows 9 entries per page (`page:<n>` reuses your last search for 5 minutes, and `server` defaults to your current server):

```text
/chatlog player:Steve since:2h
/chatlog text:diamond server:* since:1d
/chatlog page:2
/chatlog export grief-check player:Steve since:24h
/chatlog import grief-check
```

**What you see in-game (newest messages first):**

```text
Showing page 1/2 (14 results)
2026-04-12 14:23:18
Steve: Meet me by the portal
2026-04-12 14:21:05
Steve: Trading 12 diamonds at spawn
```

- **Exporting and reading files**:
  - `/chatlog export <filename> [filters]` saves up to **500** matching entries as plain-text lines (`YYYY-MM-DD HH:MM:SS | <uuid> | <username> | <message>`) inside `plugins/XaliChat/exports/`.
  - **Filename rules**: Up to **64 characters**, using only letters, digits, `.`, `_`, and `-`, and **cannot start with `.`**. XaliChat adds `.txt` automatically only when your filename has no dot (so `grief-check` saves as `grief-check.txt`, while `grief.log` stays `grief.log`).
  - `/chatlog import <filename>` displays an export file read-only in chat. Both `export` and `import` require the base `xalichat.admin.chatlog` permission plus `xalichat.admin.chatlog.export` or `xalichat.admin.chatlog.import`.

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
  - Shows a version footer using server check-ins (heartbeats) updated every 5 minutes, highlighting amber if servers run mixed XaliChat versions.
  - With `redis.enable: true` and `log-pings: true`, servers ping Redis after writing logs so `/xalichat` skips empty database checks.
- **Proxy setup**: If Plan's web server runs on Velocity, set `plan.page: true` and add a read-only database login to Velocity's `plugins/xalichat/config.yml` (pointing at XaliChat's database, not Plan's database).
- **Plan web permissions**: Plan web login **must be turned on** (unauthenticated access is blocked). Grant Plan web users `xalichat.log` for chat/command logs and `xalichat.messages` for private messages. These are Plan web permissions, not Minecraft permissions.

## XaliStaff Log History (Velocity)

When **XaliStaff** is installed on Velocity and `staff.history: true` in `plugins/xalichat/config.yml`, XaliChat shares its log database with XaliStaff's client mod for scroll-back and server log search:

- **Channels, tabs, and permissions**: XaliChat writes to XaliStaff's `general` channel for public chat (`xalichat.log`), `command-spy` for commands (`xalichat.log`, plus `xalistaff.channel.command-spy` for live spy), and `social-spy` for private messages (`xalichat.messages` when `staff.messages: true`, plus `xalistaff.channel.social-spy` for live spy), all alongside `xalistaff.history`. XaliStaff's client mod groups those channels into tabs.
- **Spy priority checks**: Commands and private messages respect the staff member's command and social spy priorities on their current Paper server. Priorities update on join and spy toggles, and reset when switching servers or disconnecting.
