# Announcements and Network

This page covers scheduled and manual announcements, layout-preserving Redis synchronization, the signed Velocity plugin-messaging relay, database logging, Plan web integration, and XaliStaff history search.

## Announcements (`announcements.yml`)

Each server reads `plugins/XaliChat/announcements.yml` (and the Velocity proxy keeps the master copy in `plugins/xalichat/announcements.yml`). Every top-level key defines one announcement.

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

### Announcement Keys

| Key | Default | Meaning |
|---|---|---|
| `enable` | `true` | `false` disables the announcement everywhere, including `/xannounce` and `/xgannounce`. |
| `delay` | `0` | Seconds before the first automatic run. |
| `repeat` | `0` | Seconds between automatic runs (`0` runs once if `delay > 0`). If both `delay` and `repeat` are `0`, the announcement only runs via `/xannounce` or `/xgannounce`. |
| `servers` | `[]` (all) | Server name patterns matched against `velocity.toml` and each server's `database.server-name` using `*` and `?` wildcards. Empty targets every server. Local `/xannounce` ignores this filter. |
| `actions` | `[]` | Ordered list of actions executed top to bottom. |

> [!NOTE]
> An empty server never runs announcements or their console commands. Scheduled timers due on an empty server are skipped (repeating timers retry on their next interval), and `/xannounce` / `/xgannounce` report that nobody is online.

### Actions

Each element of `actions` is a map containing **exactly one** of the following keys:

| Key | Value | Behavior |
|---|---|---|
| `message` | Single line or list of lines | Sends chat to online players who have not muted broadcasts (`/silence broadcasts`). Console logs a single summary line (`Announcement <key>` or `Announcement <key> for <player>`). Supports `&` codes, `&#RRGGBB`, and MiniMessage (`<gradient:...>`, `<click:...>`). Use `""` for a blank line. |
| `command` | Command string | Runs as console on the global region thread. Leading `/` is optional. |
| `delay` | Duration string or number | Pauses subsequent actions. Combines tokens `t` (ticks), `ms`, `s`, `m`, `h`, `d`; bare numbers are seconds (`2s 10t` = 2.5 seconds). |
| `condition` | Test expression | Runs `'true'` list if truthy, `'false'` list otherwise. Either branch may be omitted or contain nested conditions. |

- **Conditions**: Placeholders expand first. A standalone value is true for `true`, `yes`, `on`, or `1` (case-insensitive) and false otherwise (including unresolved placeholders). Supported binary operators: `==`, `!=`, `>=`, `<=`, `>`, `<`. Numeric pairs compare numerically; non-numeric pairs use exact equality for `==`/`!=` and return false for ordering operators. Surrounding quotes are stripped (`%luckperms_group% != "titan"`), and the operator is matched on the raw expression before placeholder expansion so a placeholder value containing `==` cannot alter the test.
- **Placeholders**: `{name}`, `{uuid}` (dashed), `%player_name%`, and PlaceholderAPI placeholders resolve for the target player of `/xannounce <key> [player]` or `/xgannounce <key> [player]`. Without a target player (timers or no argument), each message viewer receives their own placeholders while commands and conditions have no player context.
- **Legacy compatibility**: Older files using `messages:` and `commands:` lists still load (converting `delay 2s` commands into `delay` actions) without rewriting your file.
- **Save vs. Reload**: Editing and saving `announcements.yml` syncs changes over Redis immediately, but **running timers and loaded definitions only update on startup, `/xalichat reload`, or `/xalichatv greload`**. Half-finished edits never disrupt live timers.

## How Announcements Are Shared (Redis)

When `redis.enable: true` in both backend servers and Velocity (with the same `redis.prefix`):
- **Master vs. server subsets**: Velocity's `plugins/xalichat/announcements.yml` holds **every** announcement. Each Paper server's `announcements.yml` holds only the keys whose `servers` list matches its `database.server-name`.
- **Edit anywhere**: Saving `announcements.yml` on any server or on the proxy pushes only changed keys (new, edited, or deleted) to Redis hash `<prefix>:announcements` and publishes on `<prefix>:announcements:changed`.
- **Newest save wins (skew-proof)**: Each key stores its timestamp in Redis's own clock by transmitting the save age from `announcements.state.json`. A Redis Lua script compares timestamps atomically so server clock drift cannot cause stale overwrites.
- **Re-scoping vs. deleting**: If a key's `servers` filter is changed so it no longer matches a server, that server removes the key from its local file without publishing a deletion to Redis.
- **Parse safety**: Invalid YAML logs an error, leaves loaded announcements running, sends nothing to Redis, and keeps the last valid text in `announcements.yml.bak`.
- **Always keep `announcements.state.json`**: Never copy `announcements.yml` between machines without its companion `announcements.state.json`.

### Preserving Comments and Layout

XaliChat's `Layout` parser splits `announcements.yml` into each announcement's own lines and standalone file sections:

```yaml
# Lobby header comment         <- separated by a blank line: stays local to this file

# Remind players to vote.      <- directly above key: travels with "vote"
"vote":
  repeat: 1800                 # inline comment: travels with "vote"
  actions:
  # - message: "Old line"      <- inside block: travels with "vote"
  - message: "&6Vote for us!"
```

- Comments directly above a key, inline comments, key quoting, and setting order travel with that announcement.
- File headers, footers, blank lines, and comments separated from the next key by a blank line stay local and untouched.
- Untouched announcements are never reformatted. (Files using YAML aliases `*ref` or flow `{...}` mappings fall back to normalized YAML output.)

> [!WARNING]
> Enable Redis persistence (`appendonly yes` with `appendfsync everysec`, or RDB snapshots) on a persistent volume so deletions made while a server is offline are not resurrected after a Redis restart.

> [!WARNING]
> Unlike the `xalichat:main` plugin channel, Redis traffic is **not HMAC-signed**. Because announcements can execute console commands, always set a Redis password and keep Redis off the public internet.

## Velocity Relay & `xalichat:main` Protocol

With `xali-chat-<version>-velocity.jar` installed and modern forwarding enabled on Velocity and Paper, servers and the proxy communicate over plugin channel `xalichat:main`.

Every frame is wrapped in `SIGNED` (`UTF "SIGNED"`, 32-byte HMAC-SHA256 using Velocity's forwarding secret, 8-byte UTC timestamp, 8-byte random nonce, payload). Frames with clock skew > 60 seconds, duplicate nonces, invalid signatures, or client origins are dropped. Messages exceeding 30,000 bytes are split into `CHUNK` frames (up to 64 chunks, 30-second reassembly timeout).

| Message | Direction | Purpose |
|---|---|---|
| `BROADCAST` | Paper -> Velocity -> all Paper | Relays `/xgbroadcast` (Adventure JSON + `bypassMute`). |
| `ANNOUNCE` / `ANNOUNCE_ACK` | Paper <-> Velocity -> matching Paper | Relays `/xgannounce` to matching servers and returns `PLAYED`, `UNKNOWN`, `DISABLED`, or `NOBODY_ONLINE`. |
| `ANNOUNCEMENT_KEYS` | Velocity -> Paper | Sends enabled master announcement keys for `/xgannounce` tab completion. |
| `WHISPER` / `WHISPER_RICH` | Paper -> Velocity -> Paper | Delivers cross-server `/msg` and `/reply` (carrying bypass, vanish, link permission, sender social spy priority, and optional pre-rendered interactive Adventure JSON). |
| `WHISPER_ACK` | Paper -> Velocity -> Paper | Returns `DELIVERED` (with exact receiver name and social spy priority), `NOT_FOUND`, `IGNORED`, or `DECLINED`. |
| `SPY_PRIORITY` | Paper -> Velocity | Reports a player's command/social spy priorities and local vanish status while connected to that server. |
| `PLAYERS` | Velocity -> Paper | Debounced (`tab-completion.debounce`) proxy-wide player list with per-viewer PremiumVanish hiding rules. |
| `PROXY_COMMAND` | Velocity -> Paper | Forwards Velocity-handled commands (such as `velocity:server`, `velocity:glist`) to the player's server for command logging. |
| `RELOAD` | Velocity -> Paper | Triggers `/xalichat reload` on servers reached by `/xalichatv greload`. |

### Redis vs. Plugin Messaging

| Transport | Carries | Needs | Trust Model |
|---|---|---|---|
| Plugin messaging (`xalichat:main`) | Cross-server `/msg`/`/reply`, `/xgbroadcast`, `/xgannounce`, proxy player list, proxy commands, spy priorities, `/xalichatv greload`. | Velocity modern forwarding + at least one online player on the sending/receiving server. | HMAC-SHA256 signed with forwarding secret; 60s replay window; client packets dropped. |
| Redis | Master/server `announcements.yml` sync and `log-pings`. | Shared Redis/Valkey reachable by servers and proxy (works on empty servers). | Unsigned; protect with password and private network. |
| Shared Database | Chat/command/PM logs, `servers` heartbeat, ignores, settings, optional remote nicknames. | MariaDB/MySQL reachable by servers (and read-only by Velocity for Plan/XaliStaff). | Database credentials. |

## Chat Logging & `/chatlog`

- **Batched async writes**: Chat, command, and private message entries queue off-thread and flush in batches of up to 200. If `logging.chat.database` or `logging.commands.database` is `false` (or a database write fails), entries fall back to `CHATLOG|...` and `CMDLOG|...` lines in the server log, which `/chatlog` can still search. Private messages (`logging.messages.enable: true`) are recorded **only** in the database on the sender's server.
- **Namespaced commands**: Paper logs commands with their owning plugin namespace (e.g. `/essentials:gmc`, `/eco:pay`). Velocity-handled commands never reach Paper, so Velocity's XaliChat forwards them as `<plugin-id>:<command>` (e.g. `velocity:server`) to the player's server, applying `logging.commands.ignored-commands`.
- **In-game search (`/chatlog`)**: Supports combinable filters `player:<name|uuid>`, `since:<dur>` (`30m`, `2h`, `1d`), `text:<word>`, `server:<name|*>` (default: current server), and `page:<n>` (9 entries/page; `page:<n>` alone reuses the last search for 5 minutes).
- **Export & Import**: `/chatlog export <filename> [filters]` writes plain text (`YYYY-MM-DD HH:MM:SS | <uuid> | <username> | <message>`) into `plugins/XaliChat/exports/<filename>.txt` (filenames restricted to letters, digits, `.`, `_`, `-`). `/chatlog import <filename>` views an export read-only in chat.

## Plan Web Integration

When **Plan (Player Analytics)** is installed and `plan.enable: true` (Paper) / `plan.page: true` (Velocity):

- **Extensions**:
  - **Player page**: *Chat* and *Commands* tabs showing message/command counts and the latest `plan.rows` entries (default 25, max 100; Plan truncates table cells at 50 characters).
  - **Server page**: 24-hour and total counts for chat, commands, and (when enabled) private messages, plus recent tables.
  - **Network page (Velocity)**: Aggregated counts across all servers and embedded network-wide log card.
- **Searchable Log Console (`/xalichat`)**:
  - Serves chat (light blue), commands (deep purple), and private messages (orange) in one unified newest-first timeline with interactive search (`player:<name|uuid>`, `server:<name>`, text highlighting), zoomable ~120-bar activity histogram (`12h`, `24h`, `7d`, `30d`, `All`), right-click **Jump to message** context, and live 3-second polling.
  - Automatically follows Plan's browser theme, sidebar color, and night mode.
  - Embedded directly into XaliChat's card on Plan's `/player/<uuid>/plugins/<server>`, `/server/<uuid>/plugins/XaliChat`, and `/network/plugins/XaliChat` pages via `/xalichat/plan.js`.
  - **Plugin version footer**: Each Paper server writes a version heartbeat to `<prefix>servers` on startup and every 5 minutes (active window: 15 minutes). The footer displays server and proxy versions and turns amber if servers run mixed versions.
  - **Redis `log-pings`**: With `redis.enable: true` and `log-pings: true`, servers emit at most one ping per second to `<prefix>:logs:changed` after flushing a batch. Plan's `/xalichat` endpoint checks the counter and answers empty polls without querying the database (with a 30-second safety bump).
- **Where Plan's web server runs**: On a Velocity network, Plan's web UI normally runs on Velocity (while backend Paper servers have their own Plan web server disabled). Configure `plan.page: true` and read-only `database` credentials in Velocity's `plugins/xalichat/config.yml` so the proxy serves `/xalichat` and `/network/plugins/XaliChat`.
- **Plan Web Permissions**: Plan login **must be enabled** (unauthenticated access is always refused). Grant Plan web users `xalichat.log` to access the log console/cards and `xalichat.messages` to view private messages. These are Plan web permissions, not Minecraft permissions, and are intentionally non-nested because Plan treats shorter prefixes as parents.

## XaliStaff Log History (Velocity)

When **XaliStaff** is loaded on Velocity and `staff.history: true` in `plugins/xalichat/config.yml`, XaliChat registers the shared log database as a history source for XaliStaff's client mod (allowing staff to scroll back before join time or run **Search the server's log**):
- **Channel & permission mapping**: Public chat appears in `general` (`xalichat.log`), commands in `command-spy` (`xalichat.log`), and private messages in `social-spy` (`xalichat.messages`, when `staff.messages: true`), all on top of `xalistaff.history`.
- **Spy priority enforcement**: Commands and private messages are filtered by the staff member's command and social spy priorities reported by their current Paper server (`SPY_PRIORITY`). A server updates the proxy on join and spy toggles; priorities reset on server switch or disconnect.
