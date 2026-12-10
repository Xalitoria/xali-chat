# Announcements and Network

This page covers scheduled and manual announcements, layout-preserving Redis sync, the signed Velocity relay (`xalichat:main`), database logging, Plan web integration, and XaliStaff history search.

## Announcements (`announcements.yml`)

Paper servers read `plugins/XaliChat/announcements.yml`; Velocity maintains the master copy in `plugins/xalichat/announcements.yml`. Each top-level key defines one announcement.

**File** `announcements.yml`

```yaml
"discord":
  enable: true
  delay: 300
  repeat: 1800
  actions:
  - message:
    - "========================================"
    - ""
    - "Join the Discord: https://discord.gg/example"
    - ""
    - "========================================"
  - command: "playsound minecraft:block.note_block.pling master @a"
  - delay: 2s 10t
  - command: "another-command"

"rank-titan":
  servers:
  - "skyblock-*"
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

Manual execution examples:

```text
/xannounce discord
/xgannounce rank-titan Steve
```

### Announcement Keys

| Key | Default | Meaning |
|---|---|---|
| `enable` | `true` | `false` disables the announcement everywhere, including `/xannounce` and `/xgannounce`. |
| `delay` | `0` | Seconds before the first scheduled run. |
| `repeat` | `0` | Seconds between scheduled runs (`0` runs once if `delay > 0`). If both are `0`, the announcement runs only when triggered manually. |
| `servers` | `[]` (all) | Server patterns matched against `velocity.toml` and `database.server-name` (`*`, `?` wildcards). Empty targets all servers. Local `/xannounce` ignores this filter. |
| `actions` | `[]` | Ordered action list executed top to bottom. |

> [!NOTE]
> Empty servers never run announcements or their console commands. Scheduled runs on an empty server are skipped (repeating timers retry next interval), and `/xannounce` / `/xgannounce` report that nobody is online.

### Actions

Each item under `actions` contains **exactly one** key:

| Key | Value | Behavior |
|---|---|---|
| `message` | String or list of strings | Sends to online players without `/silence broadcasts`. Console logs one summary line (`Announcement <key>` or `Announcement <key> for <player>`). Supports `&` codes, `&#RRGGBB`, and MiniMessage (`<gradient:...>`, `<click:...>`). Use `""` for a blank line. |
| `command` | Command string | Runs as console on the global region thread. Leading `/` is optional. |
| `delay` | Duration string or number | Pauses subsequent actions. Combines `t` (ticks), `ms`, `s`, `m`, `h`, `d`; bare numbers are seconds (`2s 10t` = 2.5 seconds). |
| `condition` | Test expression | Runs `'true'` branch if truthy, `'false'` otherwise. Either branch may be omitted or nested. |

- **Conditions**: Placeholders expand first. Standalone values are true for `true`, `yes`, `on`, or `1` (case-insensitive) and false otherwise (including unresolved placeholders). Binary operators: `==`, `!=`, `>=`, `<=`, `>`, `<`. Numeric pairs compare numerically; non-numeric pairs use exact equality for `==`/`!=` and return false for ordering operators. Surrounding quotes are stripped (`%luckperms_group% != "titan"`), and the operator is matched before placeholder expansion so a placeholder value containing `==` cannot alter the test.
- **Placeholders**: `{name}`, `{uuid}` (dashed), `%player_name%`, and PlaceholderAPI placeholders resolve for the target player of `/xannounce <key> [player]` or `/xgannounce <key> [player]`. Without a target player (timers or no argument), `message` lines resolve per viewer while `command` and `condition` have no player context.
- **Legacy compatibility**: Older `messages:` and `commands:` lists still load (converting `delay 2s` commands to `delay` actions) without rewriting the file.
- **Save vs. reload**: Saving `announcements.yml` syncs over Redis immediately, but **live timers and definitions update only on startup, `/xalichat reload`, or `/xalichatv greload`**.

## How Announcements Are Shared (Redis)

With `redis.enable: true` and matching `redis.prefix` on Velocity and backend servers:
- **Master vs. server subsets**: Velocity's `plugins/xalichat/announcements.yml` holds **every** announcement. Each Paper server's file holds only keys whose `servers` filter matches its `database.server-name`.
- **Edit anywhere**: Saving `announcements.yml` on any node pushes only changed keys (added, edited, deleted) to Redis hash `<prefix>:announcements` and publishes on `<prefix>:announcements:changed`.
- **Newest save wins**: Each key's timestamp uses Redis's clock via save age from `announcements.state.json`. An atomic Redis Lua script compares timestamps so host clock drift cannot overwrite newer edits.
- **Re-scoping vs. deleting**: Changing a key's `servers` filter so a server no longer matches removes the key locally without deleting it in Redis.
- **Parse safety**: Invalid YAML logs an error, leaves running announcements active, pushes nothing to Redis, and keeps the last valid copy in `announcements.yml.bak`.
- **State file**: Always keep `announcements.state.json` beside `announcements.yml` when copying files between servers.

### Preserving Comments and Layout

XaliChat's `Layout` parser splits `announcements.yml` into per-key blocks and standalone file sections:

**File** `announcements.yml`

```yaml
# Lobby header comment         <- separated by a blank line: stays local to this file

# Remind players to vote.      <- directly above key: travels with "vote"
"vote":
  repeat: 1800                 # inline comment: travels with "vote"
  actions:
  # - message: "Old line"      <- inside block: travels with "vote"
  - message: "&6Vote for us!"
```

- Comments directly above a key, inline comments, key quoting, and field order travel with the announcement.
- File headers, footers, blank lines, and comments separated by a blank line stay local.
- Untouched announcements are never reformatted. *(YAML aliases `*ref` and flow `{...}` mappings fall back to normalized YAML output.)*

> [!WARNING]
> Enable Redis persistence (`appendonly yes` with `appendfsync everysec`, or RDB snapshots) on a persistent volume so deletions made while a server is offline do not reappear after a Redis restart.

> [!WARNING]
> Unlike `xalichat:main`, Redis traffic is **not HMAC-signed**. Because announcements can execute console commands, require a Redis password and keep Redis off the public internet.

## Velocity Relay and `xalichat:main` Protocol

With `xali-chat-<version>-velocity.jar` installed and modern forwarding enabled, Paper servers and Velocity communicate on plugin channel `xalichat:main`.

Every frame is wrapped in `SIGNED` (`UTF "SIGNED"`, 32-byte HMAC-SHA256 with Velocity's forwarding secret, 8-byte UTC timestamp, 8-byte random nonce, payload). Frames with clock skew over 60 seconds, duplicate nonces, invalid signatures, or client origins are dropped. Payloads over 30,000 bytes split into `CHUNK` frames (up to 64 chunks, 30-second timeout).

| Message | Direction | Purpose |
|---|---|---|
| `BROADCAST` | Paper -> Velocity -> all Paper | Relays `/xgbroadcast` (Adventure JSON + `bypassMute`). |
| `ANNOUNCE` / `ANNOUNCE_ACK` | Paper <-> Velocity -> matching Paper | Relays `/xgannounce` and returns `PLAYED`, `UNKNOWN`, `DISABLED`, or `NOBODY_ONLINE`. |
| `ANNOUNCEMENT_KEYS` | Velocity -> Paper | Sends enabled master announcement keys for `/xgannounce` tab completion. |
| `WHISPER` / `WHISPER_RICH` | Paper -> Velocity -> Paper | Delivers cross-server `/msg` and `/reply` (bypass, vanish, link permission, sender social spy priority, optional pre-rendered interactive Adventure JSON). |
| `WHISPER_ACK` | Paper -> Velocity -> Paper | Returns `DELIVERED` (exact receiver name + social spy priority), `NOT_FOUND`, `IGNORED`, or `DECLINED`. |
| `SPY_PRIORITY` | Paper -> Velocity | Reports a player's command/social spy priorities and local vanish state while on that server. |
| `PLAYERS` | Velocity -> Paper | Debounced (`tab-completion.debounce`) proxy player list with per-viewer PremiumVanish filtering. |
| `PROXY_COMMAND` | Velocity -> Paper | Forwards Velocity-handled commands (`velocity:server`, `velocity:glist`, etc.) to the player's server for logging. |
| `RELOAD` | Velocity -> Paper | Triggers `/xalichat reload` on servers reached by `/xalichatv greload`. |

### Transport Summary

| Transport | Carries | Requirements | Trust Model |
|---|---|---|---|
| Plugin messaging (`xalichat:main`) | Cross-server `/msg`/`/reply`, `/xgbroadcast`, `/xgannounce`, player list, proxy commands, spy priorities, `/xalichatv greload`. | Velocity modern forwarding + at least one online player on sending/receiving servers. | HMAC-SHA256 signed with forwarding secret; 60s replay window; client packets dropped. |
| Redis | `announcements.yml` sync and `log-pings`. | Shared Redis/Valkey reachable by all nodes (works on empty servers). | Unsigned; protect with password and private network. |
| Shared database | Chat/command/PM logs, `servers` heartbeat, ignores, silence settings, optional remote nicknames. | MariaDB/MySQL reachable by servers (and read-only by Velocity for Plan/XaliStaff). | Database credentials. |

## Chat Logging and `/chatlog`

- **Batched writes**: Chat, command, and PM entries queue off-thread and flush in batches of up to 200. When `logging.chat.database` or `logging.commands.database` is `false` (or a database write fails), entries fall back to `CHATLOG|...` and `CMDLOG|...` in the server log, which `/chatlog` still searches. Private messages (`logging.messages.enable: true`) write **only** to the database on the sender's server.
- **Namespaced commands**: Paper logs commands with their plugin namespace (e.g. `/essentials:gmc`, `/eco:pay`). Velocity forwards proxy commands as `<plugin-id>:<command>` (e.g. `velocity:server`) to the player's server, applying `logging.commands.ignored-commands`.
- **In-game search (`/chatlog`)**: Combines `player:<name|uuid>`, `since:<dur>` (`30m`, `2h`, `1d`), `text:<word>`, `server:<name|*>`, and `page:<n>` (9 entries/page; `page:<n>` alone reuses the last search for 5 minutes; `server` defaults to the current server):

```text
/chatlog player:Steve since:2h
/chatlog text:diamond server:* since:1d
/chatlog page:2
/chatlog export grief-check player:Steve since:24h
/chatlog import grief-check
```

- **Export and import**: `/chatlog export <filename> [filters]` writes plain text (`YYYY-MM-DD HH:MM:SS | <uuid> | <username> | <message>`) to `plugins/XaliChat/exports/<filename>.txt` (filenames allow letters, digits, `.`, `_`, `-`). `/chatlog import <filename>` displays an export read-only in chat.

## Plan Web Integration

When **Plan (Player Analytics)** is installed and `plan.enable: true` (Paper) / `plan.page: true` (Velocity):

- **Extensions**:
  - **Player page**: *Chat* and *Commands* tabs with totals and the latest `plan.rows` entries (default `25`, max `100`; Plan truncates cells at 50 characters).
  - **Server page**: 24-hour and total counts for chat, commands, and (when enabled) private messages, plus recent tables.
  - **Network page (Velocity)**: Aggregated counts across all servers and an embedded network-wide log card.
- **Searchable log console (`/xalichat`)**:
  - Unified newest-first timeline for chat (light blue), commands (deep purple), and private messages (orange) with search (`player:<name|uuid>`, `server:<name>`, text highlighting), ~120-bar zoomable activity histogram (`12h`, `24h`, `7d`, `30d`, `All`), right-click **Jump to message**, and 3-second live polling.
  - Matches Plan's theme, sidebar color, and dark mode automatically.
  - Embedded into XaliChat's cards on `/player/<uuid>/plugins/<server>`, `/server/<uuid>/plugins/XaliChat`, and `/network/plugins/XaliChat` via `/xalichat/plan.js`.
  - **Version footer**: Paper servers write a version heartbeat to `<prefix>servers` on startup and every 5 minutes (15-minute active window). The footer highlights amber on mixed versions.
  - **Redis `log-pings`**: With `redis.enable: true` and `log-pings: true`, servers publish at most one ping per second to `<prefix>:logs:changed` after flushing logs so `/xalichat` skips empty database polls (with a 30-second safety refresh).
- **Proxy setup**: On a Velocity network, Plan's web server typically runs on Velocity while Paper servers disable theirs. Set `plan.page: true` and read-only `database` settings in Velocity's `plugins/xalichat/config.yml`.
- **Plan web permissions**: Plan web login **must be enabled** (unauthenticated access is refused). Grant Plan web users `xalichat.log` for the log console/cards and `xalichat.messages` for private messages. These are Plan web permissions, not Minecraft permissions, and are intentionally non-nested because Plan treats shorter prefixes as parents.

## XaliStaff Log History (Velocity)

When **XaliStaff** is loaded on Velocity and `staff.history: true` in `plugins/xalichat/config.yml`, XaliChat registers the shared database as a history source for XaliStaff's client mod (scroll-back before join time and **Search the server's log**):
- **Channels and permissions**: Public chat maps to `general` (`xalichat.log`), commands to `command-spy` (`xalichat.log`), and private messages to `social-spy` (`xalichat.messages`, when `staff.messages: true`), all on top of `xalistaff.history`.
- **Spy priority enforcement**: Commands and PMs filter by the staff member's command and social spy priorities reported by their current Paper server (`SPY_PRIORITY`). Priorities update on join and spy toggles, and reset on server switch or disconnect.
