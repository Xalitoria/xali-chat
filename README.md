# XaliChat

**XaliChat** is a chat plugin for Paper and Folia. It provides formatted chat, private messages, nicknames, ignore and
silence settings, command and social spying, chat logging, interactive chat tokens, scheduled announcements and an
optional DiscordSRV 3.0 (Ascension) integration. A small Velocity plugin relays what the servers send each other.

## Contents

- [Installation](#installation): [Requirements](#requirements), [Modules](#modules),
  [Building and installing](#building-and-installing), [Removal](#removal)
- [Configuration](#configuration): [Files](#files), [config.yml](#configyml), [Limiting characters](#limiting-characters),
  [Formatting syntax](#formatting-syntax)
- [Usage](#usage): [Commands](#commands), [Searching the chat log](#searching-the-chat-log),
  [Interactive chat](#interactive-chat)
- [Announcements](#announcements), [Proxy sync](#proxy-sync), [Working with other plugins](#working-with-other-plugins)
- [Permissions](#permissions)
- [Troubleshooting](#troubleshooting)
- [Architecture](#architecture)
- [Development](#development)
- [See also](#see-also)

## Installation

### Requirements

| Plugin | Needed | Purpose |
|---|---|---|
| PlaceholderAPI | Yes | Placeholders in chat, messages and announcements. |
| SignedVelocity | Yes | Keeps signed chat working behind Velocity. |
| PacketEvents, ProtocolLib | No | Colored tab list, scoreboard, boss bars, titles, items and entity names, plus chat-session debug logging (`protocolor` in `config.yml`). Auto-detected; PacketEvents is preferred when both are installed. |
| Vault, VaultUnlocked | No | Prefix, suffix and group for the chat format. |
| DiscordSRV-Ascension | No | Chat bridge to Discord. |
| Plan | No | Chat, command and private message log on Plan's pages, see [Plan](#plan). On a network, Plan on the proxy serves it. |
| SuperVanish, PremiumVanish | No | Vanished players are hidden from player lists and private messages. |
| [XaliStaff](../staff/README.md) | No | Private messages and the social spy and command spy lines go to the channels of a player who has its client mod, see [XaliStaff](#xalistaff). |
| Essentials | No | Plain labels it owns are taken over once the server has started, whatever the load order, see [Commands](#commands). When enabled, `/nickname` reads and updates EssentialsX's own nickname data instead of XaliChat's table. |
| CMI | No | When enabled (and Essentials is not), `/nickname` reads and updates CMI's own nickname data instead of XaliChat's table. |

### Modules

| Module | Description |
|---|---|
| `chat/paper` | The Paper plugin, `xali-chat-<version>-paper.jar`. Everything below is this module unless it says otherwise. |
| `chat/velocity` | The Velocity plugin, `xali-chat-<version>-velocity.jar`: the [relay](#velocity-relay), and the [log page](#on-a-network-plan-on-the-proxy) when Plan's web UI runs on the proxy. |
| `chat/api` | What other Paper plugins compile against to take part in XaliChat, see [Working with other plugins](#working-with-other-plugins). Shaded into the Paper jar. |
| `chat/common` | What both plugins share: the wire format (signed frames, chunking, message encodings), the announcement sync, and the log tables, queries and Plan log page. No platform API; both jars bundle it. Targets Java 17. |

How the modules fit together is under [Architecture](#architecture).

### Building and installing

```console
user $ ./gradlew :chat:paper:shadowJar :chat:velocity:shadowJar
```

Copy `build/libs/chat/xali-chat-<version>-paper.jar` into each server's `plugins` folder and
`build/libs/chat/xali-chat-<version>-velocity.jar` into the proxy's `plugins` folder.

> [!NOTE]
> The Paper plugin's libraries (the database drivers, Exposed, Jedis and the Xali utility library) are downloaded by
> Paper when the plugin loads, so a server needs internet access on its first start.
>
> The Velocity plugin downloads its libraries (kaml, kotlinx.serialization, Jedis, and Exposed with the database drivers
> for the [log page](#on-a-network-plan-on-the-proxy)) into `plugins/xalichat/libraries` the first time it starts. The
> checksums are built into the jar. The proxy needs internet access once.

For a dev server, `./gradlew :chat:paper:runServer` and `./gradlew :chat:velocity:runProxy` start the shared Folia server
and Velocity proxy with this plugin installed (see the [root README](../README.md#dev-servers)). The dev proxy still
needs its `velocity.toml` pointed at the server and `player-info-forwarding-mode = "modern"`.

The [CI workflow](https://github.com/Xalitoria/xali-chat/actions/workflows/ci.yml) uploads each built JAR as an individual
Actions artifact. On pushes to `main`, it also creates a GitHub release tagged with the version in `build.gradle.kts` if
that version does not already have a release, attaching all built JARs.

The descriptors and the library loader come from the [Gradle plugin](../xali-gradle/README.md); the `paper { }` and
`velocity { }` blocks are in `chat/build.gradle.kts`.

### Removal

Delete the jars. `plugins/XaliChat/` (`plugins/xalichat/` on the proxy) and the tables `<prefix>servers`, `chat_log`,
`message_log`, `command_log`, `ignore`, `setting` and `nickname` stay. Plugins that use XaliChat's API (XaliFriends does)
treat it as optional, see [Working with other plugins](#working-with-other-plugins).

## Configuration

### Files

| File | Holds |
|---|---|
| `plugins/XaliChat/config.yml` | Main settings, see [below](#configyml). Created on the first start. |
| `plugins/XaliChat/language/<language>.yml` | Every message, written with the defaults on the first start. `language` in `config.yml` picks the file (`en-us`). |
| `plugins/XaliChat/announcements.yml` | [Announcements](#announcements). |
| `plugins/XaliChat/announcements.state.json` | Save times of the announcements. Keep it with the file. |
| `plugins/XaliChat/xalichat.db` | The database when `database.type` is `sqlite` (the file name is `database.sqlite.filename`). |
| `plugins/XaliChat/nicknames.db` | Nicknames, when neither EssentialsX nor CMI is enabled, `database` is shared (MariaDB or MySQL), and `nickname.remote` is off. |
| `plugins/XaliChat/exports/` | Output of `/chatlog export`. |
| `plugins/XaliChat/assets/` | Cached vanilla Minecraft client jar used to render interactive chat PNG embeds for DiscordSRV-Ascension. |
| `plugins/xalichat/config.yml` (proxy) | Settings of the [Velocity relay](#velocity-relay), and of the [log page](#on-a-network-plan-on-the-proxy) there. |
| `plugins/xalichat/announcements.yml`, `announcements.state.json`, `libraries/` (proxy) | The master announcements with their save times, and the libraries the proxy plugin downloaded. |

A YAML file the plugin writes (the configuration, the language; on the proxy too) is written with its defaults when it is missing and
not rewritten on ordinary starts or reloads, so your comments and layout stay. A setting or message that a later version adds takes its default
until you add it yourself; to get a fresh file with everything in it, rename yours and reload. When `config.yml`'s `config-version`
is older than the plugin's schema (for instance, an earlier file with `interactive-chat: true` and no `config-version`), XaliChat saves a
backup (`config.yml.v<n>.bak`) and migrates only the changed section in place while keeping your other settings and comments intact.

A message of the language file names its values: `{player} is offline.` The comment above it lists the names it takes, and a
translation can use them in any order, more than once, or not at all. Files written before 1.6 filled them by position (`{0}`,
`{1}`, in the order the comment lists the names, in `chat-format` too), and those keep working.

`/xalichat reload` reads the configuration, the messages and `announcements.yml` again. On the proxy, `/xalichatv reload`
reloads the proxy's own plugin and `/xalichatv greload` the proxy and every server, see [Velocity relay](#velocity-relay).

### config.yml

| Key | Default | Meaning |
|---|---|---|
| `config-version` | `2` | Internal schema version used to migrate older `config.yml` files automatically. Leave as set by the plugin. |
| `debug` | `false` | Verbose logging. |
| `language` | `en-us` | Name of the language file. |
| `chat-format` | `<{player}> {message}` | `{player}` is the name, `{message}` the message. `{vault_prefix}`, `{vault_suffix}`, `{vault_group}` and PlaceholderAPI placeholders work. |
| `interactive-chat` | on | Master `enable`, `private-messages` (on — expand tokens in `/msg` and `/reply`), per-type `enable` and `placeholders` lists (`item`, `inventory`, `ender-chest`, `ping`), display `replacement` for `inventory` and `ender-chest`, and `custom` named replacements, see [Interactive chat](#interactive-chat). Legacy `true`/`false` configs migrate automatically. Applies on reload. |
| `protocolor` | `true` | Packet listeners (auto-detects PacketEvents first, falling back to ProtocolLib). Turn off to rule out a packet plugin conflict without removing it. Applies on reload. |
| `cross-server-messages` | `true` | Private messages to and from other servers behind the proxy, see [Velocity relay](#velocity-relay). |
| `database` | SQLite | `type` (`sqlite`, `mysql` or `mariadb`), `table-prefix` (`xalichat_`; a new prefix means new, empty tables), `server-name`, and the `sqlite` and `mysql` connection settings. Servers that share a database need different `server-name` values. |
| `redis` | off | Announcement sharing, see [Redis](#redis). |
| `log-pings` | on | Tells the other servers and the proxy when logs were written, see [Redis](#redis). Needs `redis.enable`. |
| `nickname` | on | `enable`, `remote` (keep nicknames in the shared database when using XaliChat's own table), `max-length` (16, at most 64), `unique`. When EssentialsX or CMI is enabled, `/nickname` reads and changes that plugin's nickname data instead. |
| `command-overrides` | all `true` | Per-command toggles (`chat`, `message`, `reply`, `spam`, `ignore`, `silence`, `msgtoggle`, `commandspy`, `socialspy`, `chatlog`, `broadcast`, `gbroadcast`, `announce`, `gannounce`, `nickname`) controlling whether XaliChat claims and registers plain (non-`x`) aliases. Setting one to `false` leaves those plain aliases to vanilla or other plugins while keeping `/x<command>`, `/x<alias>` and `/xalichat <subcommand>`. Needs a restart. |
| `characters` | `allow` | Limits chat to [basic characters](#limiting-characters): `allow`, `alert`, `strip` or `block`. |
| `plan` | on | See [Plan](#plan). |
| `discord` | on | DiscordSRV-Ascension interactive embeds: `interactive-embeds` (PNG embeds and interactive controls), `download-assets` (cache vanilla client assets into `plugins/XaliChat/assets/`), `resource-pack` (optional overlay pack zip; empty auto-detects Nexo, Oraxen or ItemsAdder). Applies on reload. |
| `logging` | database | `chat.database`, `commands.database` and `commands.ignored-commands`. Without the database, entries go to the server log as `CHATLOG|...` and `CMDLOG|...` lines. `messages.enable` (off) also records private messages, in the database only. |

`database.type: mariadb` uses MariaDB's driver and `mysql` MySQL's. The MySQL driver cannot read MariaDB 11's metadata,
so use `mariadb` for a MariaDB server.

### Limiting characters

`characters` limits chat to what a basic keyboard types: ASCII letters, numbers, symbols and spaces (`U+0020` to
`U+007E`). Emoji, accents, other alphabets, tabs, line breaks and `§` are outside it.

| Key | Default | Meaning |
|---|---|---|
| `mode` | `allow` | What happens to a message with characters outside the set: |
| | | `allow`: nothing, the limit is off. |
| | | `alert`: the message is sent as it is; the console and players with `xalichat.admin.alert.characters` are told who used which characters. |
| | | `strip`: the characters are removed and the rest is sent, and the sender is told. A message with nothing left is refused. |
| | | `block`: the message is refused and the sender is told which characters are not allowed. |
| `messages` | `true` | The same applies to private messages (`/msg`, `/reply`). The console is never limited. |
| `allow` | empty | Characters allowed on top, written together: `"éñü"` for accents. |

A mode that is none of the four is reported on reload and treated as `allow`. The settings apply on reload.

**What is never limited**

- **Other plugins' characters.** The check is made on what the player typed, not on what plugins made of it, so a
  glyph that Nexo, ItemsAdder or an emoji plugin swaps in for `:name:` never counts. Private-use characters, which those
  plugins draw their glyphs from, are allowed wherever they come from. Under `strip`, only the characters the player typed
  are removed, and the message keeps its colors and events.
- **Operators**, and players with `xalichat.bypass.characters`.

An alert names the player and the characters but not the message, as it may be private. What was typed is still written
to the chat log when a message is refused or stripped. The messages are `commands.characters.blocked`, `stripped`,
`alert-chat` and `alert-message` in the language file. There is no phrase filter.

### Formatting syntax

Chat and messages accept legacy `&` codes, `&#RRGGBB`, CMI gradients (`{#a0a>}text{#fff<}`) and MiniMessage tags, each
limited by the [format permissions](#formatting).

## Usage

### Commands

Every command's main label starts with `x`. Each alias works with and without the `x` (`/xbroadcast`, `/broadcast`,
`/xbc`, `/bc`), and each user-facing command is also a subcommand of `/xalichat` under its canonical name without the `x`
(`/xalichat broadcast`, `/xalichat message`). The tables list the main label and the aliases without the `x`.

When another plugin (EssentialsX, for one) already owns a plain label such as `/reply` or `/nickname`, XaliChat takes it
over at startup and logs which labels it took. `/xsilence` has no `/mute` alias, so punishment plugins keep `/mute`.
To leave a command's plain aliases to vanilla or another plugin (while keeping XaliChat's `x`-prefixed labels and
`/xalichat <subcommand>`), set its entry under `command-overrides` in `config.yml` to `false` and restart.

| Command | Aliases | Description | Permission |
|---|---|---|---|
| `/xalichat reload` | `chat` | Reload the config, messages and `announcements.yml`; the announcements that run are the ones in the file now. | `xalichat.reload` |
| `/xmessage <target> [message]` | `message`, `msg` | Send a private message to a player on any server behind the proxy. | `xalichat.message` |
| `/xreply <message>` | `reply`, `r` | Answer the last player exchanging private messages with the sender, on any server. Forgotten when the sender leaves the server. | `xalichat.message` |
| `/xspam say <repeat> <message>` | `spam` | Send a message repeatedly. | `xalichat.spam` |
| `/xspam stop` | | Stop the repeating message. | `xalichat.spam` |
| `/xignore <player>` | `ignore` | Toggle ignoring a player's chat and messages. | `xalichat.ignore` |
| `/xsilence players` | `silence` | Toggle hiding global chat from other players (a personal setting). | `xalichat.setting.mute.players` |
| `/xsilence broadcasts` | `silence` | Toggle hiding broadcasts and announcements (a personal setting). | `xalichat.setting.mute.broadcasts` |
| `/xcommandspy` | `commandspy` | Toggle seeing other players' commands, those of players of your command [spy priority](#spy-priority) or lower. | `xalichat.admin.spy.command` |
| `/xsocialspy` | `socialspy` | Toggle seeing private messages, those between players of your social [spy priority](#spy-priority) or lower. | `xalichat.admin.spy.social` |
| `/xnickname <nickname\|reset\|off>` | `nickname`, `nick` | Set or clear the sender's nickname. | `xalichat.command.nickname` |
| `/xnickname <player\|uuid> <nickname\|reset\|off>` | `nickname`, `nick` | Set or clear another player's nickname, offline players included. | `xalichat.command.nickname.others` |
| `/xbroadcast <message>` | `broadcast`, `bcast`, `bc` | Announce to every online player on this server. The console gets `Broadcast by <sender>`, not the message. | `xalichat.admin.broadcast` |
| `/xgbroadcast <message>` | `gbroadcast`, `gbcast`, `gbc` | The same on every server behind the proxy. | `xalichat.admin.broadcast.global` |
| `/xannounce <announcement> [player]` | `announce`, `ann` | Play an [announcement](#announcements) on this server, for that player if one is given. | `xalichat.admin.announce` |
| `/xgannounce <announcement> [player]` | `gannounce`, `gann` | Play it on every server its `servers` list names, from any server: a server holds only the announcements that name it, so the proxy's master decides what exists, and the command tells you if it has no such announcement, it is disabled, or nobody is online on any server it applies to. Tab completion offers the master's keys too. | `xalichat.admin.announce.global` |
| `/xview <id>` | | Open an item, inventory or ender chest snapshot from chat. Used by the clickable tokens. | none |

The `g` commands (global) travel through the proxy, so they need [Velocity forwarding](#proxy-sync) and a player online
to carry the message. Without Velocity forwarding they fall back to this server only and say so; when forwarding is on
but nobody is online here, they say nothing was sent anywhere. On an empty server `/xbroadcast` and `/xannounce` also
report that nobody is online instead of claiming to have run.

`/xbroadcast` wraps the message in `commands.broadcast.format` of the language file, where `{message}` is. The sender's formatting is limited
by `xalichat.format.broadcast.*` (see [Formatting](#formatting)): a tag the sender may not use is removed, and so is a
code (`&c` without `.color`). Announcements are written by administrators and use everything. Broadcasts and
announcements parse with their own `Colorizer`, not the shared color parser, so CMI gradients (`{#a0a>}`) are not
supported there; use `<gradient:#a0a:#fff>` instead.

### Searching the chat log

`/chatlog` searches logged chat. Every filter is optional, and filters combine.

| Subcommand | Description | Permission |
|---|---|---|
| `/chatlog [player:<name\|uuid>] [since:<dur>] [text:<word>] [server:<name\|*>] [page:<n>]` | Search and page through logged chat, 9 entries per page. `since` takes durations such as `30m`, `2h` or `1d`. `server` defaults to this server and `*` searches all. `page:<n>` alone reuses the last search for 5 minutes. | `xalichat.admin.chatlog` |
| `/chatlog help` | Show usage. | `xalichat.admin.chatlog` |
| `/chatlog export <filename> [filters]` | Write the matching entries as plain text to `plugins/XaliChat/exports/<filename>.txt`. Takes the same filters as a search, except `page`. | `xalichat.admin.chatlog.export` |
| `/chatlog import <filename>` | View a previously exported file in the chat menu. Read-only: it never writes to the stored logs. | `xalichat.admin.chatlog.import` |

Export lines look like `2026-09-26 14:03:11 | <uuid> | <username> | <message>`. Filenames may only contain letters,
numbers, `.`, `_` and `-`, so they always stay inside the `exports` folder.

### Interactive chat

Configured placeholders typed in public chat — and in private messages (`/msg`, `/reply`) while `interactive-chat.private-messages` is `true` — are replaced in a single pass (longest match first) with hoverable, clickable, or formatted components.
`interactive-chat.enable: false` switches the whole feature off, `interactive-chat.private-messages: false` limits tokens to public chat, and each type (`item`, `inventory`, `ender-chest`, `ping`) has its
own `enable` toggle and `placeholders` list. Blank entries in `placeholders` (such as `""`) are ignored, and an empty list disables
that type even when `enable` is `true`.

On the same server, all enabled tokens work in `/msg` and `/reply` (including clickable `/xview` snapshots for `inventory` and `ender-chest`, visible to the sender, recipient, and social spies). Across servers behind Velocity, `item` (with full hover tooltips), `ping`, and `custom` tokens expand and travel with the message, while `inventory` and `ender-chest` stay literal because snapshots live on the sender's server.

`inventory` and `ender-chest` also take a `replacement` string that controls the clickable text shown in chat (and its plain-text
stand-in on Discord); leave it blank to keep the typed placeholder styled in underlined aqua. Under `custom`, administrators can define
arbitrary named replacements with their own `enable`, `placeholders`, `replacement`, and optional `permission` (empty allows everyone).
Every `replacement` template supports `&` codes, `&#RRGGBB`, CMI gradients, MiniMessage tags (`<hover>`, `<click>`), `{player}`,
`{placeholder}`, and PlaceholderAPI placeholders (resolved for the sender).

**File** `config.yml`

```yaml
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
    pos:
      enable: true
      placeholders:
      - "[pos]"
      - "[coords]"
      replacement: "&a[%player_x%, %player_y%, %player_z%]"
      permission: "xalichat.interactive.custom.pos"
```

| Type | Default placeholders | Default replacement | Shows | Permission |
|---|---|---|---|---|
| `item` | `[item]`, `[i]`, `[hand]` | held item display name + hover | The item in the main hand. | `xalichat.interactive.item` |
| `inventory` | `[inv]`, `[inventory]` | `&b&n[Inventory]` | A snapshot of the inventory (`/xview`). | `xalichat.interactive.inventory` |
| `ender-chest` | `[ender]`, `[ec]`, `[enderchest]` | `&b&n[Ender Chest]` | A snapshot of the ender chest (`/xview`). | `xalichat.interactive.ender` |
| `ping` | `[ping]` | `[<ms>ms]` | The latency. | `xalichat.interactive.ping` |
| `custom.<key>` | configured per entry | configured per entry | Custom formatted component (and plain text on Discord). | `permission` field (empty = everyone) |

Older `config.yml` files with `interactive-chat: true` or `interactive-chat: false` (schema version 1) are automatically
migrated on startup or `/xalichat reload` with a backup saved to `config.yml.v1.bak`, preserving unrelated settings and
comments. Legacy scalar values also continue to decode if the config file is read-only.

With DiscordSRV-Ascension installed, outgoing messages strip formatting tags and replace tokens with readable
stand-ins. When `discord.interactive-embeds` is on (the default), XaliChat also attaches rendered Minecraft PNG
embeds directly to the Discord message:

- **`[item]`** renders the item's icon (2D layered textures, 3D Blockbench/vanilla `elements` models with `display.gui`
  lighting and Z-buffering, `composite` models, `select`/`condition`/`range_dispatch` definitions, legacy `overrides`,
  dye/potion/firework/custom-model-data tinting, and enchantment glint) and a Minecraft-styled tooltip PNG (with custom
  `tooltip_style` frames/backgrounds, enchantments, armor trims, potion effects, lore, durability, Nexo bitmap glyphs,
  and a nested container grid for shulker boxes and bundles). Written and writable books also get a **Read Book** button
  that opens an ephemeral rendered page viewer with **Previous** / **Next** pagination. Shulker boxes and bundles get a
  slot-picker dropdown to inspect individual items ephemerally.
- **`[inv]`** renders the player's inventory GUI (armor, offhand, XP level, 3×9 storage, and hotbar) with a slot-picker
  dropdown for ephemeral item tooltips.
- **`[ender]`** renders the player's ender chest GUI with a slot-picker dropdown.

Vanilla textures, models, bitmap/space font providers (`ascii.png`, `nonlatin_european.png`, `accented.png`) and English
translations are downloaded once from Mojang's version manifest and cached in
`plugins/XaliChat/assets/<version>-client.jar` when `discord.download-assets` is on. An optional server resource pack
zip (`discord.resource-pack`, or auto-detected from Nexo, Oraxen or ItemsAdder when empty) is layered on top with full
`pack.mcmeta` version overlay support. When Nexo is installed and `discord.resource-pack` is empty, XaliChat reads
Nexo's live in-memory `ResourcePack` directly (working even with Nexo's ZIP obfuscation enabled), reloads assets
automatically on `NexoPackFinishedEvent` / `NexoItemsLoadedEvent`, expands `<glyph:...>` and `<shift:...>` tags in
`chat-format` and interactive replacement templates, preserves Nexo-decorated chat glyphs and `ShadowColor` styling, and
strips private-use glyph/shift characters from plain-text Discord embed titles and dropdowns while rendering them in PNG
tooltips. A built-in pure-bitmap pixel fallback handles ASCII, common symbols and missing glyphs on headless Linux
servers without `fontconfig` or system fonts.

For incoming Discord messages, colors are limited by `xalichat.format.discord` of the linked player; unlinked users get
none.

## Announcements

`plugins/XaliChat/announcements.yml` maps a key to an announcement. The proxy's copy is the master. It is created on the
proxy's first start with two switched-off examples. A server's file holds only the keys that name it. A server without a
file reads what Redis holds first and creates its file from that, empty if no key names it. With Redis off, it writes an
empty file at once.

**File** `announcements.yml`

```yaml
"discord":
  enable: true # default
  delay: 300 # seconds
  repeat: 1800 # seconds
  actions:
  - message:
    - "========================================"
    - ""
    - "Join the Discord: https://discord.gg/rosaic"
    - ""
    - "========================================"
  - command: "playsound @a pling"
  - delay: 2s 10t # 2.5 seconds total
  - command: "another-command"
"rank-titan":
  servers:
  - "skyblock"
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
      - "<click:open_url:'https://discord.gg/rosaic'>Join here</click>"
```

| Key | Default | Meaning |
|---|---|---|
| `enable` | `true` | `false` switches it off everywhere, including the commands. |
| `delay` | `0` | Seconds before the first automatic run. |
| `repeat` | `0` | Seconds between automatic runs; `0` runs it once. |
| `servers` | all | The servers that hold and run it, matched against their names in `velocity.toml` with `*` and `?` wildcards (`skyblock-*`). A server's `database.server-name` in `config.yml` must be the same name. Empty means every server. `/xannounce` ignores the list. |
| `actions` | none | What it does, in order, see [Actions](#actions). |

A file the plugin creates explains these settings once in a comment at its head. After that the file is yours: an update
from Redis [changes only the announcements it is about](#comments-and-layout), each written as whoever saved it wrote it,
so nothing adds settings you left out or takes out ones you set. A file written by an earlier version has every setting
and a comment above each, which stay until you delete them.

An announcement with a `delay` or `repeat` runs by itself on every server that matches `servers`. One with neither runs
only from `/xannounce` or `/xgannounce`.

Saving `announcements.yml` does not change what runs: the announcements and their timers are the ones from the last
start or reload, so an edit is safe to leave half done. `/xalichat reload` runs the file on that server, and
`/xalichatv greload` on every server at once. Saving still [shares](#how-announcements-are-shared) the change.

`/xannounce <announcement> [player]` runs it for the player, if one is given. Without one it runs for nobody in
particular, like a timer does.

A server with nobody online runs nothing, an announcement's commands included. A timer that comes due then is skipped
(a repeating one tries again at its next turn), `/xannounce` answers that nobody is online, and `/xgannounce` answers
that it did not run anywhere when nobody is online here to carry it to the proxy or when none of the servers it applies
to has a player online.

#### Actions

`actions` is a list; each item is a map with exactly one of these keys, and they run top to bottom.

| Key | Value | Does |
|---|---|---|
| `message` | A line, or a list of lines | Sends chat lines to every online player who has not muted broadcasts. The console does not repeat the text: it gets one line when the announcement fires, `Announcement <key>`, with ` for <player>` when it is about one. `""` is a blank line. They accept `&` codes, `&#RRGGBB` and MiniMessage tags (`<gradient:red:blue>`, `<click:open_url:...>`). |
| `command` | A command | Runs it as the console, a leading `/` is optional. |
| `delay` | A time | Pauses the rest of the list. Tokens are a number and a unit, added together: `t` ticks, `ms`, `s`, `m`, `h`, `d`. A bare number is seconds, so `1` is a second and `2s 10t` is 2.5 seconds. |
| `condition` | A test | Runs the actions under `'true'` if it holds and those under `'false'` if it does not. Either can be left out or empty; both can hold more conditions. |

A file with an action that has none of these keys (a typo, say), more than one, or a bad `delay` fails to parse, like any
other invalid YAML.

- **Conditions** are a value that is true or false by itself, or two values with an operator between them. Placeholders
  are expanded first. `true`, `yes`, `on` and `1` (in any case) are true; everything else is false, including a
  placeholder that did not resolve. The operators are `==`, `!=`, `>=`, `<=`, `>` and `<`. Two numbers are compared as
  numbers; otherwise `==` and `!=` compare the text exactly and the others are false. Quotes around a value are dropped
  (`%luckperms_group% != "titan"`), and the operator is found in the text as you wrote it, so a placeholder whose value
  contains `==` does not change the test.
- **Placeholders** resolve for the player the announcement runs for: `{name}`, `{uuid}` (dashed), `%player_name%` and
  any PlaceholderAPI placeholder, in messages, commands and conditions. With no player (a timer, or no player given to
  the command), each viewer of a message gets their own, but commands and conditions see no player, so a player
  placeholder in them stays as written. Text from `/xbroadcast` is never expanded.
- Keys should be single words, since the commands take them as one argument.

> [!NOTE]
> The older format with `messages:` and `commands:` lists is still read: the messages become one `message` action and the
> commands follow it as `command` actions, a `delay 2s` command becoming a `delay` action. The file stays as you wrote
> it.

### How announcements are shared

Announcements are shared through [Redis](#redis), so the servers and the proxy agree on one set without a player online.
The proxy's `announcements.yml` holds every announcement; a server's file holds only the ones whose `servers` name it. An
announcement can be edited on any server, or in the master on the proxy, and ends up where it belongs:

- **Saving the file** offers each key that changed (new, edited or deleted) to Redis, which tells everyone else. Each
  server the key names writes it into its own file. Nothing is reloaded by it: the new announcements run after a
  `/xalichat reload` there, or a `/xalichatv greload` for every server. Only keys whose own lines changed count,
  [comments and layout](#comments-and-layout) included. Every update that changes something is logged, with or without `debug`:
  `Synced announcements.yml from Redis: updated a, b; removed c; it runs after /xalichat reload here, or /xalichatv greload on every server`,
  and `Sent 1 changed announcement (a) to Redis` for a save made there.
- **The newest save wins.** Every key carries the time its file was saved, and an older copy never replaces a newer
  one. An edit made on a server while it was down loses to a later one made elsewhere.
- **A first start** has no file: the server reads what Redis holds and creates `announcements.yml` from the keys that
  name it. The file is empty if none do, or after ten seconds if Redis does not answer; what arrives later is added.
- **Connecting** (startup, `/xalichat reload` and a reconnect after the connection was lost) reads everything Redis holds and writes what is
  newer into the file; after a startup or a reload that is also what runs, after a reconnect it waits for the next
  reload. It then offers everything in the file, so a Redis that was wiped or down during an edit catches up. A key that
  was deleted elsewhere, or no longer names this server, is dropped from the file then. Dropping a key that only
  stopped naming this server is not a deletion: it stays in Redis and in the proxy's master, and is never offered back
  as a removal. Making an announcement specific to other servers therefore moves it off this server's file and nothing
  else.
- A file that fails to parse is logged, the announcements already loaded stay, nothing is sent and it is not written:
  an update from Redis that arrives meanwhile is dropped and read again with the next sync. The last working version is
  written beside it as `announcements.yml.bak`.

The times are kept in `announcements.state.json` beside the file (on the proxy too), so a file should not be copied
without it.

#### Comments and layout

An announcement is shared the way you wrote it. Which lines are its own decides what travels:

```yaml
# Lobby announcements.        <- set apart by a blank line: stays in this file

# Remind players to vote.     <- directly above the key: shared with "vote"
"vote":
  repeat: 1800                # half an hour: shared
  actions:
  # - message: "Old text"     <- inside the announcement: shared
  - message: "&6Vote for us!"
```

| In the file | When another holder's save is written into it |
|---|---|
| An announcement's own lines: the comments directly above its key, the key and everything under it | Replaced by the lines of the newer save, comments, quoting and order of settings as its writer had them. |
| Blank lines, and comments set apart from the next key by a blank line, the head of the file and its end included | Kept where they are. They are never shared. |
| Announcements the update isn't about | Untouched. |
| A new announcement | Added after the others. |
| A removed announcement | Its own lines are taken out; the comments set apart from it stay. |

Changing only a comment of an announcement is a save of it like any other, and the newest one wins. Lines that only
make sense inside their own file, such as a YAML alias (`*name`) pointing at another announcement, or a file written as
one `{...}` mapping, can't be shared as written: the announcement is written out from its settings instead, without
comments.

Upgrading from 1.4 changes no save times: the comments already in a file are shared from the next save of their
announcement on.

### Redis

Add the same section to the `config.yml` of every server and of the proxy plugin (`plugins/xalichat/config.yml`).

**File** `config.yml`

```yaml
redis:
  enable: true # default false: announcements stay in each server's own file
  host: localhost
  port: 6379
  username: "" # empty when Redis has no ACL users
  password: ""
  ssl: false
  prefix: xalichat # starts every key and channel; change it to keep two networks apart
log-pings: true # tell the others when logs were written, see below
```

The `redis` section is the one every Xali plugin that uses Redis has (`RedisConfig` in the `redis` library of [util](../util/README.md#redis-a-connection-that-is-kept-and-values-where-the-newest-save-wins)); `log-pings` is chat's own and sits beside it.
It used to be inside `redis`: a `redis.log-pings: false` from an older config is no longer read, so move it out.

`/xalichat reload` closes the connection and opens a new one from these settings, so a changed host or password needs no
restart on a server, and `/xalichatv reload` does the same on the proxy.

A server asks Redis for the latest as soon as it connects, on a reload, and after a lost connection; a saved file is
sent as soon as it changes, and Redis tells the others. It first sends what
it has saved that Redis has not taken, then reads the whole set and applies the keys that name it, then gives Redis
anything it lacks (which refills a Redis that lost its data). With Redis down, announcements keep running from the
files, saves are kept and go up when it is back, and the connection is retried (1 second, doubling up to 30).

Redis holds the hash `<prefix>:announcements` (a key to `<modified>|<json>`, nothing after the bar for a removal; the
json has the settings that differ from their defaults and, under `yaml`, the announcement's own lines) and
publishes the key to the channel `<prefix>:announcements:changed` whenever a save is taken. Redis decides in a script
which save of a key is newest, so two saves at once cannot both win.

**Log pings.** With `log-pings` on, a server that has written chat, commands or private messages to the shared database
publishes a ping to `<prefix>:logs:changed`, at most once a second: the first write starts a one-second window and one
ping goes out when it ends, so a busy chat sends one a second and never one per message. A ping carries no log, only the
server's name; it is sent after the batch has reached the database. Every server listening counts the pings it hears and
its own writes, and Plan's [log page](#the-log-page) uses that count to answer "anything new?" without reading the
database. Without a connection to Redis (or with `redis.enable` or `log-pings` off) nothing is heard from the others, so
the page reads the database as before. While connected the count is also bumped every 30 seconds, so a ping that was lost
costs a late read and not a missing entry.

**Time.** `<modified>` is Redis's clock, not the servers'. A sender says only how long ago it saved (a length of time by
its own clock), and Redis counts back from its own time. A server whose clock is wrong therefore cannot win or lose a
save by it, and a save made while Redis was down still counts as the age it has. A save that has not been sent is marked
pending in `announcements.state.json` and is never compared with Redis's times until it has been sent.

**Limits**

- The last save wins, so a stale copy open in an editor undoes an edit made elsewhere when it is saved. Reload the file
  in the editor first. A save made while an update from Redis was being applied is kept, and the update is written on
  top of it only by the next sync.
- A save from while a server was offline loses to a newer one made in the meantime (a warning names the key).
- Keys that stop naming a server leave its file at the next sync.

> [!WARNING]
> The hash is the only copy servers can refill each other from. A Redis that restarts empty is not a disaster (the next
> sync gives back what the servers hold), but a deletion made while a server was off can come back from it. Turn on
> persistence: `appendonly yes` with `appendfsync everysec` for Redis or Valkey, with the data directory on a volume
> that survives the container (in a Pelican panel, the egg's data folder). RDB snapshots (`save 60 1`) alone are enough
> if losing the last minute is acceptable.

> [!WARNING]
> Unlike the plugin channel below, nothing here is signed. Anyone who can write to the hash can add announcements that
> run console commands. Give Redis a password and keep it off the public internet.

## Proxy sync

Velocity forwarding switches on three things between the servers and the proxy plugin, all over the `xalichat:main`
plugin channel: `/xgbroadcast`, `/xgannounce` and the player list for `/msg` completion. Announcement sync uses
[Redis](#redis) instead.

The signing secret is the forwarding secret the server already has: `secret` under `proxies.velocity` in Paper's
`config/paper-global.yml` (with `enabled: true`), read once at startup. The proxy plugin takes the same value from the
file named by `forwarding-secret-file` in `velocity.toml` (`forwarding.secret` by default), so setting up Velocity's
modern forwarding is all it takes. Without it these features are off. The secret signs every message, because a client
can send to a plugin channel too, and a forged announcement would run console commands.

A plugin message needs a player's connection to ride on, so a message needs a player online. This is the format the
proxy and the servers speak (the code is in `chat/common`). All integers are big-endian, and strings use Java's
`writeUTF`.

| Frame | Layout | Meaning |
|---|---|---|
| `SIGNED` | `UTF "SIGNED"`, 32-byte HMAC-SHA256 of the rest, then the message | Wraps every message below. The HMAC is computed with the forwarding secret, as UTF-8 bytes. |
| `CHUNK` | `UTF "CHUNK"`, `UTF id`, `int index`, `int total`, bytes | One slice (at most 30 000 bytes) of a message too big for one plugin message (Bukkit's limit is 32 766). The slices, in index order, are the whole `SIGNED` frame. At most 64 slices; an unfinished transfer is dropped after 30 seconds. |
| `BROADCAST` | `UTF "BROADCAST"`, `boolean bypassMute`, Adventure JSON of the message | Server to proxy from `/xgbroadcast`; proxy to every server, including the sender. |
| `ANNOUNCE` | `UTF "ANNOUNCE"`, `UTF key`, `UTF uuid` (empty for no player), `UTF name` (may be empty), then `UTF id` (empty if none) and `boolean known` | Server to proxy from `/xgannounce`: `id` ties the answer to the command, and `known` says the sender's own file holds the key (for a proxy without a copy, Redis off). Proxy to the servers the master's `servers` list names, without `id` and `known`. A sender that stops after `name` is an older one that never asks for an answer. |
| `ANNOUNCE_ACK` | `UTF "ANNOUNCE_ACK"`, `UTF id`, `byte status` (0 played, 1 unknown, 2 disabled, 3 nobody online) | Proxy to the server that asked. Unknown: the master has no such key and the sender did not hold it. Nobody online: no matching server had a player online to receive the relay. |
| `ANNOUNCEMENT_KEYS` | `UTF "ANNOUNCEMENT_KEYS"`, `int count`, `UTF key` for each | Proxy to every server with a player, for tab completion of `/xgannounce`. Empty while Redis is off. |

Unsigned or wrongly signed frames are ignored.

### Velocity relay

Install `xali-chat-<version>-velocity.jar` in the proxy's `plugins` folder. It needs no configuration unless Redis is
used or Plan runs on the proxy (see the [log page](#on-a-network-plan-on-the-proxy)). The relay finds the forwarding secret the way Velocity does (the `VELOCITY_FORWARDING_SECRET` variable, else the
file named by `forwarding-secret-file` in `velocity.toml`), registers the channel with the servers, and then:

- keeps the master `plugins/xalichat/announcements.yml` (with its `announcements.state.json`) and shares it through
  [Redis](#redis) when `redis.enable` is on. A master edited by hand is shared the same way;
- relays a global broadcast to every server, the sender included, and logs it to its own console
  (`Broadcast from <server>`, without the text);
- plays a global announcement on the servers its `servers` list in the master names, the sender included, and answers
  the sender: played, no such announcement, disabled, or nobody online on any matching server. An announcement the master
  lacks is relayed to every server only if the sender holds it itself (Redis off); the servers then decide. It logs
  `Announcement <key>`, with ` for <player>` when it is about one, when at least one server received it. The master's
  keys go to the servers for tab completion, after changes and whenever someone joins or leaves;
- sends every server the names of everyone on the proxy, for tab completion of `/msg`, whenever someone joins, leaves
  or vanishes (a burst of those sends one list, after `tab-completion.debounce`). With PremiumVanish on the proxy, a
  vanished player is left out for each player who cannot see them, as PremiumVanish decides;
- finds the player a `/msg` is for when they are on another server (by name, or the start of one), passes the message to
  that server, and tells the sender's server how it went: delivered, no such player online, or ignored (the receiving
  server checks the ignore list, since it holds it). Social spies are told on both servers. This is skipped when
  `cross-server-messages` is off;
- drops anything a player sends on the channel, and anything with a missing or wrong signature;
- with Plan on the proxy, serves the [log page](#on-a-network-plan-on-the-proxy) from the servers' database;
- has the command `/xalichatv`: `reload` reads the proxy's `config.yml` and the master `announcements.yml` again and
  reconnects to Redis with the settings as they are now (a `config.yml` that doesn't parse is logged and the settings
  stay); `greload` does that and also asks every server to run its `/xalichat reload`. They need `xalichatv.reload` and
  `xalichatv.greload` (the console may always). The request is a signed message like the others, and a plugin message
  can only travel with a player, so a server with nobody on is not reached: `greload` names those (and the servers
  without XaliChat count as such), and `/xalichat reload` has to be run on them.

Private messages between servers can be switched off for the whole proxy (`cross-server-messages.enable` in its
`config.yml`), limited to some servers (`cross-server-messages.servers`, wildcards such as `skyblock-*`; a message needs
the sender's and the receiver's server both listed), or switched off for one server with `cross-server-messages: false`
in that server's `config.yml`. A server that is out gets "not found" for players elsewhere and is not found itself. A
vanished player (SuperVanish or PremiumVanish) that the sender cannot see counts as not found, on this server and
through the proxy.

The first start writes `plugins/xalichat/config.yml` (`debug`, `tab-completion`, `cross-server-messages`, `redis`, `log-pings`) and a
master `announcements.yml` with two switched-off examples, so there is something to edit.

`servers` patterns are matched against the server names in `velocity.toml`, and each server checks them against its own
`database.server-name`, so keep the two the same.

## Working with other plugins

`chat/api` (`net.xalitoria.chat`) lets a plugin take part without XaliChat knowing about it. List XaliChat as a
dependency of the plugin (`join-classpath` on; optional if the plugin can do without) and compile against
`compileOnly(project(":chat:api"))`. Both interfaces are found through Bukkit's services manager.

- **`PrivateMessageGate`** is registered by the plugin:
  `servicesManager.register(PrivateMessageGate::class.java, gate, plugin, ServicePriority.Normal)`. XaliChat asks every
  gate before it delivers a private message to a player on its server, for a sender on that server and for one that
  reached it through the proxy. If any gate says no, the sender is told `"{player} isn't accepting messages from you."`
  (`commands.message.declined` in the language file) and nothing is delivered. The question is asked on the main thread
  for every message, so a gate answers from memory. Senders with `xalichat.bypass.message.ignore` skip the gates.
  [XaliFriends](../friends/README.md) uses it for players who take messages from friends only.
- **`NetworkPlayers`** is provided by XaliChat. `isOnline(name, viewer)` says whether a player is online anywhere behind
  the proxy (as the proxy last told this server) and not vanished from the viewer. Without a proxy only this server's
  players count.

A plugin that carries its own copy of the Kotlin runtime cannot register Kotlin-typed objects with another plugin (a
`KSerializer` or a `KClass` from its copy is a different class from the other plugin's). Both interfaces therefore use
only Bukkit and Java types.

### XaliStaff

With [XaliStaff](../staff/README.md) on the server, a player who has its client mod gets these messages in a channel of the mod's chat instead of in
the main chat:

| Message | Channel |
|---|---|
| A private message the player sends or receives (when they have social spy on; otherwise falls back to the default channel) and social spy lines | `social-spy` |
| A command spy line | `command-spy` |

**Spying follows the toggle.** `/socialspy` and `/commandspy` are what turns the two spy channels on: XaliChat declares them to XaliStaff as opt-in channels and tells it when a staff member toggles one, so their mod is given the `social-spy` or `command-spy` channel (its tab, its live lines and the [history](#xalistaff) behind it) only while the command is on, and only if they also hold the channel's permission. Toggled off, the tab goes from their mod. Like the toggle itself, it holds on the server where it was turned on: a staff member who changes server starts with both off. Without XaliStaff, or with one too old to have opt-in channels, the spy lines still go only to those who toggled.

The text is the one in the language file, colored as it is in the chat. Nothing changes for a player without the mod, and nothing changes
without XaliStaff: the messages are sent as they always were. On start and reload, XaliChat declares its channel display names to XaliStaff
(`staff.command-spy` and `staff.social-spy` in the language file), and clears them on disable; permissions in XaliStaff's
`channels.yml` are never loosened, and a server that has removed a channel shows its messages in the default channel.
Messages of the other plugins and the chat itself are not sorted by this: for those, put a `[channel:<id>]` identifier at the start of the message in
the plugin's own message file, see XaliStaff's [Identifying a message](../staff/README.md#identifying-a-message).

XaliChat uses `net.xalitoria.staff.StaffChannels` of [XaliStaff's API](../staff/README.md#the-api) for this, asks for it each time it sends, and
touches it only from `external/StaffHook`.

**History for staff.** The proxy plugin also registers the chat, command and private message logs as a source of XaliStaff's [history](../staff/README.md#the-history): a staff member with the mod's staff tools open
presses **Search the server's log** in its chat search, or scrolls up past the top of a tab in the chat, and gets what was said before they joined, from the same database as the [log page](#searching-the-chat-log) (the proxy's `database` section; it is read, never written).
XaliStaff decides who is shown what, and the lines say what they need: chat is in the `general` channel, commands in `command-spy` (so staff who are given that channel), and private messages in `social-spy` (so staff who are given that channel); chat and commands need the permission `xalichat.log`
and private messages `xalichat.messages` (the nodes of the Plan page, now checked on the proxy for the staff member), on top of `xalistaff.history`. Commands and private messages are also limited by the staff member's command and social [spy priority](#spy-priority): they are shown only those of players of that priority or lower. `player:` is matched exactly against a name or uuid here. In the proxy's `config.yml`:

| Key | Default | Description |
|---|---|---|
| `staff.history` | `true` | Registers the log with XaliStaff, when XaliStaff is loaded on the proxy. The database is then connected even when Plan's page is off. |
| `staff.messages` | `true` | Whether private messages are offered too (to those with `xalichat.messages`). Only servers with `logging.messages.enable` log them. |

The log is read newest first, a page at a time (the rows older than the page before), and a word is looked for in what comes back: when a batch of rows holds too few matches the next, older batch is read (at most five), so a rare word costs a few queries and not an empty page. A batch that ends among the rows of one millisecond is read again from that millisecond, so none is missed.

Nothing changes without XaliStaff, or with a XaliStaff too old to have the history API (the proxy says so in its log). The code is `ChatHistory` in `chat/velocity`; only it and `XaliChat` touch XaliStaff's classes there.

### Plan

With [Plan](https://github.com/plan-player-analytics/Plan) (Player Analytics) installed and `plan.enable` on (the
default), XaliChat adds its logs to Plan in two ways: an extension called XaliChat on Plan's player and server pages,
and a searchable [log page](#the-log-page). Both are registered at startup, so a change to the `plan` section needs a
restart. XaliChat hooks in whenever Plan enables, whichever of the two loads first, and again if Plan reloads. The Plan
classes are touched only when Plan is present. A network has one web server (usually the proxy's), so see
[On a network](#on-a-network-plan-on-the-proxy) for where the page is served from.

| Where | What |
|---|---|
| Player page, *Chat* tab | The number of messages the player sent on this server, and a table of their latest `plan.rows` (25 by default, at most 100). |
| Player page, *Commands* tab | The same for commands, as logged: without the labels in `logging.commands.ignored-commands`, so private messages and logins never show. |
| Server page | Chat messages, commands and, with `logging.messages.enable`, private messages sent from this server, in the last 24 hours and in total, and tables of the latest `plan.rows` of chat and commands. |
| Network page (proxy) | The same counts over every server, from the proxy's own extension, see [On a network](#on-a-network-plan-on-the-proxy). Private messages are counted once any are logged. |

A command is logged with the namespace of the plugin that owns it, as the command map knows it: `/gmc audizian` is
logged as `/essentials:gmc audizian` and `/pay audizian 100` as `/eco:pay audizian 100`. A label typed with a
namespace is kept, and one the command map doesn't know is logged as typed. Commands the Velocity proxy handles itself
(`/server`, `/glist`) never reach the server, so the proxy's XaliChat sends them to the player's server over the
[relay](#velocity-relay), which logs them like its own (as `<plugin>:<label>`, `velocity:server` for the proxy's own, with the same
`logging.commands` rules). Without the proxy's XaliChat they are not logged.

Only what `logging.chat.database` and `logging.commands.database` write to the database can be shown, so the chat and
command parts are left out when those are off (or with `plan.chat` or `plan.commands` set to `false`). Plan keeps 50
characters of a table value, so a long message or command is cut with an ellipsis. Plan refreshes a player's data when
they join and leave, and the server's now and then. Everyone who may see a player's page in Plan sees their chat, so hand
out Plan's web permissions accordingly.

#### The log page

> [!IMPORTANT]
> The page is served by the XaliChat that is on the same machine as Plan's web server. On a network that is usually the
> proxy: Plan on the servers then only feeds the shared database and switches its own web server off, so a log page
> registered by the servers' XaliChat is never reachable. See [On a network](#on-a-network-plan-on-the-proxy).

With `plan.page` on (the default) Plan's web server also serves `/xalichat`: chat, commands and private messages as one
list, newest at the top, from every server that shares the database and back to the first entry logged. It looks like a
debug console: each log has its own color, names get theirs, and times are in the browser's own time zone.

| Control | Does |
|---|---|
| *Chat*, *Commands*, *Messages* | Show or hide that log. At least one stays on, and the choice is remembered. *Messages* is there for users with `xalichat.messages`, and only while `logging.messages.enable` is on. |
| Search bar | Text that has to be in a message, command or name, marked in the list. `player:<name or uuid>` keeps one player (a private message matches either end) and `server:<name>` one server. `/xalichat/?q=player:Steve` opens the page with a search. The search is part of the database query, as are the logs shown. |
| Timeline | Bars over the list showing how many entries of each log there are over time, for the logs and search as they are (about 120 bars, bigger ones for a longer log). Drag on it to pick a stretch of time for the list, drag its edges or its middle to change it, click a bar to pick that stretch, double click for all of it. *12h*, *24h*, *7d*, *30d* and *All* pick the last stretch of time. A stretch that ends at the right edge stays open, so the list keeps following new entries. The arrow at its left hides it. |
| Click on a name or server | Keeps only that player or server, as if typed into the search bar. |
| Right click on an entry | *Jump to message* clears the search (keeping its server) and the picked time and shows the log around the entry, with older entries below and newer ones above. *Back to latest* or Escape returns to the list. *Show only* the player or server, *Copy line* and *Copy text* are there too. |

The page brings 50 entries, and 50 more whenever you scroll to the bottom, for the logs and the search as they are then.
At the top, the list follows new entries (it asks every 3 seconds, and the server answers without touching the
database while the [Redis pings](#redis) say nothing was written); scrolled down, a *N new* button waits instead of moving
the list. Private messages are only recorded with `logging.messages.enable`, on the sender's server.

##### In Plan's plugin pages

The log is also put into XaliChat's card on Plan's plugin pages, above the card's counts, by a script (`/xalichat/plan.js`)
added to Plan's own page. The log is on XaliChat's own page only, not on the `plugins-overview` page that lists every
plugin. It needs a user with `xalichat.log`; others see no log there. The counts, which Plan lists
one under another, are laid out as a row of tiles under the log.

| Plan page | Shows |
|---|---|
| `/player/<uuid>/plugins/<server>` | That player's entries on that server. On the proxy's page, on every server. |
| `/server/<uuid>/plugins/XaliChat` (the *XaliChat* entry in the sidebar, in Plan 5.8) | That server's log. A proxy's page shows every server's. |
| `/network/plugins/XaliChat` (Plan 5.8) | Every server's log, with a picker for one server. Needs the proxy's XaliChat, see [On a network](#on-a-network-plan-on-the-proxy). |

A server is matched to Plan's by name, ignoring case: `database.server-name` in XaliChat's config has to be the name Plan
has for the server, or the log is not limited to it. On a player's page, a right click on an entry has *Open in
<server> log*, which goes to that server's plugins page with the entry focused. The same page can be opened with
`?xalichat=<entry key>` added to its address. Where a server of that name isn't known to Plan, it opens `/xalichat/`
with the entry focused (`?focus=<key>`).

A server's page and a player's page show only that server's entries, so they have no server column and no server picker. The
network's page and `/xalichat` have both: the picker (shown when more than one server has logged) limits the list to one
server, and a click on a server name or *Show only <server>* in the right-click menu does the same.

**Plugin versions.** The footer of the log names the versions in use, and the tooltip lists them by server:

| Page | Footer |
|---|---|
| A server's or player's page | `XaliChat Server 0.10.1 · Proxy 0.10.1`: that server's version and the proxy's. Without a proxy (Plan on the server) it is the one version. |
| The network's page, `/xalichat` | `XaliChat Proxy 0.10.1 · Servers 0.10.1 ×2, 0.10.0`: the proxy's, then each version in use with how many servers run it. |

The proxy knows its own version. A server tells the database its version when it starts and every five minutes after, in
two columns of the `servers` table (`version`, `seen`, added by the plugin on its own); a server counts as in use when it
last reported in the past 15 minutes, so one that was shut down drops out of the list. The footer turns amber when more
than one version is in use, such as in the middle of an upgrade. A server on a release that doesn't report is left out of the
list, and a server's page shows only the proxy's version until its server name in Plan matches `database.server-name`.

While the log is in the card, Plan's own tables of the latest entries are hidden (the log has them, searchable and without
the 50 characters). The counts stay. Without the log (a user without `xalichat.log`, or a Plan without
`PAGE_EXTENSION_RESOURCES`) the tables are all there is.

The page takes Plan's theme: it reads the theme, sidebar color and night mode this browser has selected in Plan (or
Plan's defaults) and builds the same colors from them, so it follows a theme or night mode switched in Plan and a custom
theme saved in the browser. If Plan's theme can't be read it keeps Plan's default look. The kind colors are the ones the
extension's tables use: light blue for chat and deep purple for commands, plus orange for private messages.

The page uses Plan's login, so it only works with Plan's login switched on. Give a Plan user the web permission
`xalichat.log` to open it, and `xalichat.messages` to see private messages as well. Plan registers them when XaliChat
does, and they are not Minecraft permissions. Plan treats a permission as given by any shorter one it starts with, which
is why the two are not nested. Without a login nobody is let in.

##### On a network: Plan on the proxy

When the web UI (`plan.example.com`) is Plan's on the Velocity proxy, the proxy's XaliChat has to serve the page, and
for that it reads the same database as the servers. Install the Velocity jar next to Plan on the proxy and fill in its
`plugins/xalichat/config.yml`:

```yaml
plan:
  page: true        # serve /xalichat and the log in XaliChat's card; false leaves Plan alone
  messages: true    # whether xalichat.messages users may read private messages
database:
  type: "mariadb"   # as on the servers: sqlite, mariadb or mysql
  table-prefix: "xalichat_"
  mysql:
    host: "db.example.com"
    port: 3306
    database: "xalichat"   # the servers' database, not Plan's
    username: "xalichat"
    password: "..."
```

The proxy only reads: it never creates or alters a table (the servers do), so a database user that may `SELECT` on the
`xalichat_` tables is enough. A server that has written nothing yet is simply missing from the list. Everything else on the
page, including the right-click jump and the timeline, works as it does on a server. The `redis` section is the servers',
and with it on and `log-pings` the page stays quiet until a server wrote something.

The page is registered when Plan's web server is up, and the log shows in XaliChat's card on `/server/<id>/plugins/XaliChat`
once the servers have registered their XaliChat extension in Plan (they do that themselves).

The network's page, `/network/plugins/XaliChat`, has a card because the proxy registers an extension of its own with Plan
(it is what Plan lists as a network plugin). It counts what the logs of every server hold: chat messages and commands in the
last 24 hours and in total, and private messages once any are logged and `plan.messages` is on. The log of every server is
framed into that card, with a picker for one server. `/xalichatv reload` reads
the `database` section again, except `table-prefix`, which needs a restart. If the database can't be reached the proxy says
so in its log and leaves the page off. The servers' own `plan.page` can stay on, it is harmless where Plan has no web server.

## Permissions

### Formatting

Each prefix accepts the same sub-nodes: `<prefix>.gradient`, `.color`, `.shadow`, `.decor.<name|*>` and
`.tag.<name>`. Formatting the sender lacks is stripped from the message, again and again for as long as what is left
forms another tag or code (`<cl<red>ick:...>`), and a tag that is not closed is shown as typed. The tags that do more than color text are
stricter, for every prefix: see [Risky tags](#risky-tags).

> [!WARNING]
> Up to 1.5 a player without any formatting permission could type a split tag (`<cl<red>ick:run_command:...>`) that became a working
> click. A nickname set with one then is still stored: reset nicknames that hold a `<`.

`<prefix>.link` is different: it does not allow a tag, it makes **web addresses typed as plain text clickable**. With
`xalichat.format.global.link` a player's `https://example.com`, `http://example.com` or `www.example.com` in public chat
opens that page when clicked (Minecraft asks the viewer first, as it does for any link); without it the address is plain
text. Only `http`, `https` and a bare `www.` are linked, never another scheme, and the punctuation that ends a sentence
(`.`, `,`, `!`, a `)` that has no `(` in the address) stays outside the link. Typing the `<click>` tag yourself is allowed
by `.tag.click` and has nothing to do with this node. A part of the message that already has a click event is not linked
again, so a format that makes the whole line clickable shows no links in it. Granted to nobody by default.

Private messages (`/msg`, `/reply`) have their own prefix, so `xalichat.format.message.link` is what makes the addresses in a
player's private message links, for the sender's echo and for the receiver, on this server or another (the sender's server
tells the proxy, which tells the receiving server, since only the sender's server can check their permissions). The console's
lines and the social spy's copies are plain text. The `WHISPER` message has a field for this, so update the servers and the
proxy together.

| Prefix | Applies to |
|---|---|
| `xalichat.format.global` | Public chat (default prefix). |
| `xalichat.format.message` | Private messages (`/msg`, `/reply`) a player writes. Cleaned before anyone reads it, the log keeps what was typed. |
| `xalichat.format.discord` | Messages coming from Discord (the linked player's permissions; `.link` applies to addresses in them). |
| `xalichat.format.broadcast` | `/xbroadcast` and `/xgbroadcast`. |
| `xalichat.format.nickname` | The player's own nickname. |
| `xalichat.format.nickname.others` | Nicknames set on others. |
| `xalichat.format.sign` | Text written on signs. |

Decoration names: `obfuscated`/`magic`/`k`, `bold`/`b`/`l`, `strikethrough`/`st`/`m`, `underline`/`u`/`n`,
`italic`/`i`/`em`/`o`, `reset`/`r`. Tag names: `click`, `head`, `hover`, `insert`, `key`, `score`, `sprite`,
`data`/`nbt`, `selector`/`sel`.

#### Risky tags

The tags that do more than color text are removed from what a player types, under **every** prefix above, unless the
player holds the **exact** node `<prefix>.tag.<name>` (`xalichat.format.global.tag.click`, `xalichat.format.message.tag.click`...)
or is an **operator** (the console too). Granting a wildcard does not grant them: `*`, `xalichat.*`, `xalichat.format.*`,
`<prefix>.*` and `<prefix>.tag.*` all leave them out, whatever a permissions plugin makes of the wildcard. An operator who has
the node set to false does not get the tag either. Colors, gradients and decorations follow the usual sub-nodes, and
`rainbow`, `transition` and `pride` follow `<prefix>.gradient`. For private messages the text is cleaned before anyone reads it
(the receiver, the console and the social spy; the log keeps what was typed). `/xbroadcast` and `/xgbroadcast` follow the same
rule for their sender, and the console, which is an operator, may use every tag.

Before this rule `<prefix>.tag.*` allowed every tag, and `font`, `newline` and `lang` were never removed: an administrator who
relied on a wildcard now grants the nodes they want one by one.

| Node under `<prefix>.tag.` | Tag |
|---|---|
| `click` | `<click>`: runs a command, opens a link or copies text for whoever clicks. |
| `hover` | `<hover>`: shows text, an item or an entity. |
| `insert` | `<insert>`: puts text in the reader's chat box on a shift-click. |
| `key` | `<key>`: shows the reader's key binding. |
| `score`, `nbt` (or `data`), `selector` (or `sel`) | Read values of the server's scoreboard, data and entities. |
| `head`, `sprite` | Draw a player's head or a sprite. |
| `font` | Changes the font. |
| `newline` | Starts a new line, so a message can look like several. |
| `lang` (also `tr`, `translate`, `lang_or`, `tr_or`, `translate_or`) | Shows a translation key. |

`rainbow`, `transition` and `pride` follow `xalichat.format.message.gradient`. Any other `xalichat.format.*` prefix keeps
its rule above: `tag.*` counts there. Those also let a few tags through that this rule covers (`font`, `newline`, `lang`):
give those prefixes the same rule when it matters to the server.

### Bypass

| Permission | Effect |
|---|---|
| `xalichat.bypass.message.ignore` | The player cannot be added to an ignore list, others' ignore lists do not hide their chat or private messages, and a plugin that limits who may message a player (see [Working with other plugins](#working-with-other-plugins)) does not stop their private messages. |
| `xalichat.bypass.mute.players` | The player's chat still reaches players who muted global chat. |
| `xalichat.bypass.mute.broadcasts` | The player's broadcasts and announcements still reach players who muted broadcasts. |
| `xalichat.bypass.characters` | Chat and private messages are not limited by [`characters`](#limiting-characters). Operators are never limited. |

### Spy priority

Not every spy may read every player, and the two spies rank players separately: **command spy** and **social spy** each have a priority. A player's priority for a spy is the highest `xalichat.admin.spy.<spy>.<n>` they hold, with `<spy>`
`command` or `social` and `<n>` a whole number from 0 up, and 0 when they hold none. An **operator** has the highest priority of all in both, and so has a wildcard. A spy reads a command or a private message only when their priority **for that spy** is
**at least** that of every player in it (the one who ran the command; the sender *and* the receiver of a message), so a moderator never reads an administrator, an administrator never reads an operator, and an operator reads everyone. Players with
no node are all 0 and read each other. The numbers mean only their order, and the two spies need not agree: a senior moderator can be `xalichat.admin.spy.command.50` and `xalichat.admin.spy.social.10`.

| Permission | Effect |
|---|---|
| `xalichat.admin.spy.command.<n>` | The player's command spy priority is `n`, or the highest of those they hold. |
| `xalichat.admin.spy.social.<n>` | The player's social spy priority is `n`, or the highest of those they hold. |
| `xalichat.admin.spy.command.*`, `xalichat.admin.spy.social.*` | As an operator's, for that spy only: nothing outranks it. |
| `xalichat.admin.spy.*` | As an operator's, for both spies. |

The numbers are children of the permissions of the commands (`xalichat.admin.spy.command`, `xalichat.admin.spy.social`), which are still what allows `/commandspy` and `/socialspy`: a player with only `xalichat.admin.spy.command.50` cannot spy, and
one with only `xalichat.admin.spy.command` can, at priority 0. Beware that granting a command's wildcard (`xalichat.admin.spy.*`, or `xalichat.admin.spy.command.*`) therefore makes the player outrank everyone for that spy.

The rule is the same everywhere a spy line can be read:

- **Live**: `/commandspy` and `/socialspy` (and the `command-spy` and `social-spy` channels of the [mod](#xalistaff)) pass on only what the spy outranks or equals, by that spy's priority. The console counts as an operator when it sends a private message, so only operators spy on it.
- **History**: each command is stored with the command priority of the player who ran it, and each private message with the highest social priority of the two players, as they were when it happened (a receiver on another server is told back with the answer), so what is read
  later from the database follows the same rule even when the player is offline or their permissions have changed since. XaliStaff's history of the proxy plugin applies the staff member's own priority of each spy to the lines of that spy; chat has none and is not limited by it.
  Rows from before the column existed are priority 0, which every spy reads.
- A server tells the proxy both priorities of a player when they join, if either is above 0, and again when they toggle a spy, since the proxy has neither operators nor the server's permissions. The proxy forgets them when the player leaves or moves to another
  server, which tells it again; a staff member whose server has not said anything has priority 0 in the history. A priority changed in the middle of a session reaches the history at their next join or spy toggle.

The log page of Plan has its own [web permissions](#plan) and is not limited by this. Update the servers before the proxy: a server adds the `priority` column to the log tables on its first start, and a proxy that reads the log before that finds none.

### Everything else

`xalichat.reload`, `xalichat.message`, `xalichat.spam`, `xalichat.ignore`, `xalichat.setting.mute`,
`xalichat.setting.mute.players`, `xalichat.setting.mute.broadcasts`, `xalichat.command.nickname`,
`xalichat.command.nickname.others`, `xalichat.admin.spy.command`, `xalichat.admin.spy.social` (and the numbered [spy priority](#spy-priority) nodes under them),
`xalichat.admin.chatlog`, `xalichat.admin.chatlog.export`, `xalichat.admin.chatlog.import`,
`xalichat.admin.broadcast`, `xalichat.admin.broadcast.global`, `xalichat.admin.announce`,
`xalichat.admin.announce.global`, `xalichat.admin.alert.characters` (told when `characters.mode` is `alert`) and the four `xalichat.interactive.*` nodes are described in the tables above.

## Troubleshooting

### Announcements do not reach a server

1. Check that `redis.enable` is `true` in the `config.yml` of that server **and** of the proxy plugin, with the same
   `prefix`.
2. Check that the announcement's `servers` list matches the server's name in `velocity.toml` and that the server's
   `database.server-name` is the same name.
3. Run `/xalichat reload` on the server. With Redis off, the log says `Redis is off (redis.enable in config.yml)`; a rejected update is logged as `Dropped an update from Redis`.

### `/xgbroadcast` or `/xgannounce` only run on one server

The proxy plugin is missing, or the forwarding secret could not be read. The command says it ran on this server only.
Check `proxies.velocity.enabled` and `secret` in `config/paper-global.yml` and `forwarding-secret-file` in
`velocity.toml`, then see [Proxy sync](#proxy-sync).

### The proxy plugin does not start offline

It downloads its libraries once into `plugins/xalichat/libraries`. Start it once with internet access.

### A label such as `/reply` belongs to another plugin

XaliChat takes over plain labels at startup and logs which it took. If another plugin registers them later, load order
decides; list XaliChat as a dependency of that plugin or use the `x` form (`/xreply`).

## Architecture

XaliChat is two plugins and three ways for them to talk. The Paper plugin does nearly everything a player sees; the
Velocity plugin relays between servers and, where Plan's web UI runs on the proxy, serves the log page.

```
              ┌────────── Redis (optional): announcements, log pings ──────────┐
              │                                                                │
 players ▶ Paper server(s) ◀── signed plugin messages (xalichat:main) ──▶ Velocity proxy
           XaliChat (paper)                                              XaliChat (velocity)
              │ writes the logs                                             │ reads the logs and
              ▼                                                             ▼ adds /xalichat to Plan
        shared database (SQLite, MariaDB or MySQL) ─────────────────▶ Plan's web UI (on the proxy)
```

| Channel | Carries | Needs | Trust |
|---|---|---|---|
| Plugin messages on `xalichat:main` | Global broadcasts and announcements, private messages with their answer, the player list, reload requests. See [Proxy sync](#proxy-sync). | Velocity forwarding, and a player online to ride on. | Every message is HMAC-signed with the forwarding secret; the proxy drops anything a player sends on the channel. |
| Redis | The announcement set (a hash and a `changed` channel) and log pings. See [Redis](#redis). | A Redis shared by the servers and the proxy. Optional. | Not signed: protect it with a password. |
| The database | Chat, command and private message logs, the `servers` table, ignores, settings and (optionally) nicknames. | Credentials on every server; on the proxy only to read the logs. | Database credentials. |

Nothing depends on all three. Without Redis each server keeps its own announcements and the log page reads the database
every time; without a proxy the global commands run locally; without Plan there is no log page.

### Modules and what they may depend on

```
chat/api ───────────────┐
                        ▼
chat/common ──────▶ chat/paper  (shades common and api; libraries come from Paper's loader)
     │
     └────────────▶ chat/velocity  (shades common; downloads its libraries itself)
```

- **`chat/common`** has no Bukkit or Velocity API and targets Java 17, so both jars can bundle it. It holds the wire format
  (`protocol`), the announcement model and sync (`announce`), and everything the log page needs (`logs`): the table
  definitions, `LogRepository`, `LogPage` (the Plan resolver), `LogPings` and `LogStorage`. Its libraries (kaml,
  kotlinx.serialization, Jedis, Exposed, coroutines, Plan's API) are `compileOnly`: whoever packages it supplies them.
  `plan/log.html` and `plan/plan.js` are its resources.
- **`chat/paper`** is the plugin proper and the composition root: `XaliChat.onEnable` wires everything. Paper's library
  loader downloads util, the database drivers, Exposed and Jedis at startup (`loader.json`), so none of them is shaded.
- **`chat/velocity`** is small: the relay, `/xalichatv`, the vanish filter, and the log page's database connection and
  Plan hook. Velocity cannot download libraries, so a generated loader does, checking each against a built-in SHA-256.
- **`chat/api`** is the only part other plugins compile against, and it uses only Bukkit and Java types, because a
  plugin with its own copy of the Kotlin runtime cannot share Kotlin-typed objects with another.

### Inside the Paper plugin

`XaliChat.onEnable` runs in this order, and a failure in the database connection disables the plugin: coroutine scope;
the configuration files; the database (Hikari pool, Exposed, schema statements generated
by `MigrationUtils`, this server's row in `servers`). After those: log writers and pings, packet listeners (auto-detecting
PacketEvents first and falling back to ProtocolLib when `protocolor` is on),
Brigadier commands (registered in the `COMMANDS` lifecycle event), the proxy messenger, announcements, vanish
support, the Plan hook (whenever Plan enables, whichever loads first), the services other plugins use, interactive chat,
DiscordSRV, and the event listeners.

| Package | Role |
|---|---|
| `command` | One object per command, all built on `XCommand`: it registers each alias with and without the `x`, takes labels over from other plugins, and re-exposes the tree under `/xalichat`. |
| `listener` | `ChatEvent` (the chat pipeline), `PlayerCacheListener` (loads a player's ignores, settings and nickname on join, drops them on quit), command logging and spying, sign formatting. |
| `data/config` | The three YAML files as serializable classes, read again by `/xalichat reload`. |
| `data/db` | `DatabaseManager` (the pool and the schema), repositories, and `IgnoreCache` / `SettingCache`: in-memory, loaded on join, written through by their commands, so chat never waits on the database. |
| `data/log`, `concurrent` | `LogService` and `LogWriter`: entries are queued, written in batches of up to 200 off the main thread, and a failed or timed-out write falls back to `CHATLOG\|` / `CMDLOG\|` lines in the server log, which `/chatlog` can read back. Private messages have no such fallback. |
| `modal/announce`, `modal/ic` | The [announcement](#announcements) runner and [interactive chat](#interactive-chat) (item, inventory and ender chest snapshots, at most 200 kept, read on the thread that owns the player). |
| `external` | Everything that names another plugin's classes: PacketEvents, ProtocolLib, Vault, vanish plugins, DiscordSRV, Plan, EssentialsX and CMI. Each is touched only when that plugin is present. |
| `concurrent/ProxyMessenger` | The server end of `xalichat:main`: signs and sends, reassembles chunks, and acts on what the proxy sends. |

**Threads.** Chat events arrive asynchronously. Database work runs on a coroutine scope (`Dispatchers.IO`), and results
that touch a player or the world go back to the server through `util/Scheduling.kt`, which is built on the schedulers of
[`util`](../util/README.md#usage) (0.2.1 and later), never the Bukkit scheduler (which Folia doesn't have): a reply to a player or a change to one runs on the thread that owns them (their region on Folia,
the main thread on Paper), and console commands and conditions on the global region. Plan calls the log page off the
server thread, so the page reads the database directly.

### Following a chat message

1. `AsyncChatEvent` reaches `ChatEvent`. The text as typed is queued for the chat log first, so a message that is
   refused below, or that a viewer drops, is still logged.
2. [`characters`](#limiting-characters) checks what the sender typed (`originalMessage`, so other plugins' glyphs don't count) unless they are an operator or have the bypass, and alerts, strips or refuses.
3. The format is built: placeholders are expanded on the template only, so typed text is never resolved; `[item]` and the
   other tokens become hover and click components. The result is shared by every viewer unless the format has
   per-viewer `%rel_` placeholders.
4. Viewers who ignore the sender, or have muted global chat, are removed, unless the sender holds the bypass.

### Following a private message

`/msg` first applies [`characters`](#limiting-characters) to a player's text, then resolves the receiver here (players the sender can see, then the console). Someone on this server is
messaged at once after ignore, mute and any `PrivateMessageGate` are checked, expanding [interactive chat](#interactive-chat) tokens (when `interactive-chat.private-messages` is on) into the rendered body, spies are told, and the sender's server logs
the raw text (when `logging.messages.enable` is on). Someone elsewhere goes as a signed `WHISPER` (carrying whether the sender may [link](#formatting) addresses) — or `WHISPER_RICH` with the rendered Adventure JSON body when cross-server interactive tokens (`item`, `ping`, `custom`) expanded — to the proxy, which finds the
player by name or prefix and hands it to their server; that server checks ignore, gates and vanish, delivers it, and
answers with a `WHISPER_ACK` the proxy passes back. The sender waits at most five seconds for it. Each server tells its own spies.

### Following an announcement

`announcements.yml` is the file; `Layout` cuts it into each announcement's own lines and what lies between them, and
`AnnouncementStore` knows when each key last changed (by its content and those lines) and keeps
removals as stamps so an old copy cannot bring a key back. `AnnouncementSync` offers saved keys to Redis, where a script
decides which save of a key is newest, and receives the others' changes. What actually runs is a separate in-memory map
(`running`) that only a start or `/xalichat reload` replaces, so saving and syncing can never change what a timer does
halfway. The proxy runs the same store with every key; a server's holds only the keys that name it.

### The log pipeline and Plan

- **Write.** Servers write the three log tables; after each batch `LogPings` bumps a local counter and tells the others
  through Redis.
- **Read.** `LogRepository` merges the three tables into one newest-first stream (so a search, a page, a window around an
  entry and the timeline's histogram are each one query shape), reading through `LogStorage`, which holds the database and
  the table prefix. A server points `LogStorage` at its own pool; the proxy opens a read-only one.
- **Serve.** `LogPage` is a Plan resolver at `/xalichat`: the page, `/xalichat/log` (JSON) and `/xalichat/plan.js`, which
  Plan adds to its own page to frame the log into XaliChat's card. Plan's login and web permissions
  (`xalichat.log`, `xalichat.messages`) decide who may read it, and the page refuses everyone when Plan's login is off.
- **Where.** A Plan registers the page in its own process, and only the Plan whose web server is running serves it.
  Standalone, that is the server's; in a network it is the proxy's, which is why the Velocity plugin repeats the
  registration with its own read-only connection (see [On a network](#on-a-network-plan-on-the-proxy)). The cards
  themselves come from the extension each server's Plan registers in the shared Plan database.
- **Fresh.** The page asks for what is newer than what it has and sends the counter it saw; while pings are being heard
  and the counter is unchanged the answer is empty and nothing is read.

### Decisions worth knowing

- **Signed plugin channel, unsigned Redis.** The channel can be written by clients, so every message is signed; Redis is
  assumed to be private.
- **Database for logs, Redis for announcements.** Logs are large and queried; announcements are small, need "newest wins"
  and must reach a server with nobody on it, which a plugin message cannot.
- **Caches, not queries, in the chat path.** Ignore and mute state is loaded on join; the chat event never touches the database.
- **Config survives edits.** A file that fails to parse changes nothing, and the last good text is kept as `.bak`.
- **One definition of the log tables**, in `chat/common`, so the writer on a server and the reader on the proxy cannot drift.

### Known limits

- A plugin message needs a player online on the sending side, so global commands and `/xalichatv greload` cannot reach an empty server.
- The table prefix is read once per process (a new one needs a restart), on servers and on the proxy.
- Private messages are only logged on the sender's server, in the database, and only when asked for.

## Development

Sources are under `chat/<submodule>/kotlin`, tests under `chat/<submodule>/test` (see the
[root README](../README.md#source-layout)).

| Test | Covers |
|---|---|
| `chat/common` `Protocol` | Frames, signing, chunking and the message encodings (including `WHISPER` and `WHISPER_RICH` carrying pre-rendered interactive message bodies, sender social spy priority, and per-player priority reports). |
| `chat/common` `AnnouncementStore` | Reading, writing and merging `announcements.yml`: comments travel with their announcement and the rest of a file stays, files that can't be cut up or don't parse, and that a key which stopped naming a server is not offered to Redis as a removal. |
| `chat/common` `Actions` | The `actions` tree: reading and writing it through the file and the wire, the old `messages` and `commands` format, the errors for a bad action, delays and conditions. |
| `chat/common` `AnnouncementSync` | The sync between several participants, including skewed clocks. Needs a real Redis: skipped unless `XALI_REDIS_TEST` is set. |
| `chat/paper` `Colorizer` | Formatting permissions: what is stripped and what stays. |
| `chat/paper` `Links` | The `<prefix>.link` rule: which addresses become `open_url` links (`http`, `https`, `www.`), what is left out of them (ending punctuation, an unmatched `)`), other schemes ignored, and a component that already has a click event left alone. |
| `chat/paper` `PrivateFormat` | What is kept of a sender's formatting, for private messages and (the last test) every prefix: every risky tag is removed from a player with nothing, no wildcard grants one, the exact node or an operator keeps that tag only, an operator denied the node loses it, and colors follow their own nodes. |
| `chat/paper` `PlanExtension` | Plan's own validation of the extension's annotations, parameters and return types. |
| `chat/common` `LogPings` | Log pings: one a window however many writes, none to the sender itself, and a plain count without Redis. Needs a real Redis: skipped unless `XALI_REDIS_TEST` is set. |
| `chat/paper` `RemoteDatabase` | The schema setup and the log page's queries (newest-first search, an escaped `LIKE`, the timeline's grouping) on a real MariaDB and MySQL server, each with its own driver. Needs both: skipped unless `XALI_MARIADB_TEST` and `XALI_MYSQL_TEST` (`host:port`, root, empty `xalichat` database, over TLS) and `XALI_DB_PASSWORD` are set. |
| `chat/paper` `LogSearch` | The merged log search, the spy priority limit on commands and private messages and its focus window, the timeline's histogram, the page's search syntax and framed scope, the pings' short answer, and who the log page lets in. It tests code that lives in `chat/common` (`logs`) and runs here because it needs the Paper side's database setup. Uses a temporary SQLite database. |
| `chat/velocity` `ChatHistories` | What the log tells XaliStaff's history: the channel and the permission of each kind of line (chat in `general` and commands in `command-spy` with `xalichat.log`, private messages in `social-spy` with `xalichat.messages`), private messages left out by the config, a channel filter asking only the kinds of that channel, what goes to the database against what is checked afterwards, a page asking for the rows before a time, batches read until there are enough matches, and the priority of the staff member asking limiting commands and private messages, each by its own spy (a staff member the servers never vouched for reads priority 0). The database is a stand-in, except in the test that runs on a SQLite database. |
| `chat/velocity` `ProxyConfigFile` | The proxy's `config.yml` is written when it is missing, and one that is there is never written. |
| `chat/velocity` `ProxyAnnounce` | Proxy `/xgannounce` routing: disabled, unknown, relayed to matching servers, and `NOBODY_ONLINE` when no matching server has a player online. |
| `chat/common` `SpyPriorities` | Spy priority: what the nodes give for each spy (the highest, bad numbers ignored, the wildcards and operators above any number, one spy's nodes not counting for the other) and who may read whom. |
| `chat/paper` `Characters` | The basic-character rule: what it allows (private-use glyphs and `allow` included), strips and reports, and stripping a component without losing its colors. |
| `chat/paper` `Protocolor` | The colored-packet pass (`protocolor`): click values stay as written, backend auto-detection prefers PacketEvents over ProtocolLib, and PacketEvents item/entity-metadata re-coloring. |
| `chat/paper` `InteractiveRenderTest` | Asset pack resolution (2D items, 3D Blockbench/vanilla `elements` rasterization, `select`/`condition`/`range_dispatch`/`composite`/tints, legacy `overrides`, `pack.mcmeta` overlays, custom `tooltip_style`, `en_us.json` placeholders, merged vanilla + overlay `bitmap`/`space`/`reference` font providers), Nexo `ShadowColor`/negative-shift/tall-glyph rendering and Discord plain-text sanitization, headless rendering without `fontconfig` or downloaded assets, and PNG rendering for item icons, tooltips, shulker/ender containers, player inventories and book pages, on a generated pack and (skipped unless `XALI_CLIENT_JAR` names a Minecraft client jar) on the real one. |
| `chat/common` `AnnouncementSummary` | The log line that names what Redis updated and removed. |
| `chat/paper` `Announce` | Whether an announcement starts (unknown, disabled, server filter, nobody online) and default language messages for empty servers. |
| `chat/paper` `Injection` | Text from a player without the permissions never becomes a tag that clicks, hovers or inserts, in chat, private messages or broadcasts, with random mixes of the pieces. |
| `chat/paper` `Messages` | The language file and `chat-format`: values filled by name, files that use positions, and a spied command that cannot run anything. |
| `chat/paper` `NicknameStore` | Nickname backend selection (EssentialsX, CMI, local), legacy `§`/`&` serialization and plain-text stripping across formats, uniqueness matching, and local SQLite persistence. |
| `chat/paper` `InteractiveChatConfigTest` | `interactive-chat` YAML schema (`config-version`, `private-messages`, per-type `enable` and `placeholders`, `inventory`/`ender-chest` `replacement`, `custom` entries, blank/null filtering, legacy scalar and `replacements` decoding), single-pass longest-first expansion with tag-injection safety, private-message & SocialSpy body composition with JSON round-trip, and comment-preserving `config.yml` v1-to-v2 auto-migration with backups. |
| `chat/paper` `CommandOverridesTest` | `command-overrides` defaults, partial YAML decoding, serialized comments, and `XCommand.resolveAliases` with plain overrides enabled vs disabled. |
| `chat/paper` `DiscordComponentIdsTest` | DiscordSRV interactive select-menu and book-button component IDs: `ComponentIdentifier` pattern compliance, per-instance ownership routing across servers sharing a Discord bot, legacy/malformed ID rejection, and slot-option value parsing. |

```console
user $ ./gradlew :chat:common:test :chat:paper:test
user $ docker run -d --rm --name xali-redis-test -p 6390:6379 redis:7-alpine redis-server --requirepass secret
user $ XALI_REDIS_TEST=127.0.0.1:6390 XALI_REDIS_PASSWORD=secret ./gradlew :chat:common:test --rerun-tasks
```

The database tests need a MariaDB and a MySQL server with an empty `xalichat` database each (the same root password on both):

```console
user $ docker run -d --rm --name xali-maria-test -e MARIADB_ROOT_PASSWORD=pw -e MARIADB_DATABASE=xalichat -p 3307:3306 mariadb:11
user $ docker run -d --rm --name xali-mysql-test -e MYSQL_ROOT_PASSWORD=pw -e MYSQL_DATABASE=xalichat -p 3308:3306 mysql:9.3
user $ XALI_MARIADB_TEST=127.0.0.1:3307 XALI_MYSQL_TEST=127.0.0.1:3308 XALI_DB_PASSWORD=pw ./gradlew :chat:paper:test --rerun-tasks
```

**Adding a command**

1. Add an object built on `XCommand` (`modal/command/XCommand.kt`) in `chat/paper/.../command`, with its main label (it starts
   with `x`) and its Brigadier `builder()`. `XCommand` registers each alias with and without the `x`, takes labels over from
   other plugins (unless disabled in `command-overrides`) and re-exposes the tree under `/xalichat`. If the command has plain
   aliases, add a matching toggle to `MainConfig.CommandOverrides`.
2. Add it to the `all` list of `XaliChatCommand`, so that `XaliChat` registers it in the `COMMANDS` lifecycle event.
3. Add its help and messages to `MessageConfig` (the language file gets them on the next start), its permission to the table
   under [Permissions](#permissions), and a row to [Commands](#commands).

**Adding a setting**

1. Add the field, with a default, to `data/config/MainConfig.kt`. The YAML files are serializable classes; a file that does not parse
   changes nothing and the last good text is kept as `.bak`.
2. Say in the README whether it applies on reload (a setting read once, such as the table prefix, needs a restart).

**Adding an integration with another plugin**

Put every class that names it in `external/`, and create it only after checking that the plugin is present. Declare the plugin as
a soft dependency in `chat/build.gradle.kts` (`required = false`). XaliStaff is declared with `load = BEFORE` and asked for its service on every use, so it needs
no order beyond that and chat does not depend on it at start.

**Trying it on a server**

`./gradlew :chat:paper:runServer` and `:chat:velocity:runProxy` start the shared dev server and proxy ([Dev servers](../README.md#dev-servers));
the proxy needs `velocity.toml` pointed at the server and modern forwarding on. The relay, the signed messages and the
global commands were tested live with two servers behind a proxy and bots as players.

Where things are: commands in `chat/paper/.../command`, event listeners in `listener`, ProtocolLib and Plan hooks in
`external`, the database in `data/db`, the configuration classes in `data/config`, announcements and interactive chat in
`modal`. What both plugins use has no platform code and lives in `chat/common`: the announcement sync in `announce`, the
wire format in `protocol`, and in `logs` the log tables, `LogRepository`, the Plan `LogPage` and its HTML and script
(`chat/common/resources/plan`). The proxy's own pieces are in `chat/velocity`. See [Architecture](#architecture) for how
they interact.

### Live test: private messages across servers

`chat/live` sets up a scratch network (a proxy and two servers, `lobby` and `survival`, Folia with the stand-in below and Paper with the real PremiumVanish, with MariaDB and Redis behind them) and plays nine bots on it to
check `/msg`, `/reply` and the social spy across servers, with vanished players, PremiumVanish's layered see levels and LuckPerms on every part. Nothing is installed:
MariaDB and Redis come from the Nix store (`nix build`, using the nixpkgs revision of `~/.config/home-manager`), and everything lives in `$XC_DIR` (`/tmp/xc-live`).

```console
user $ export JAVA_HOME=<a JDK 25> XC_DIR=/tmp/xc-live
user $ chat/live/setup.sh                 # builds the jars, nix builds MariaDB and Redis, downloads LuckPerms, writes every config
user $ chat/live/setup.sh start           # MariaDB 33061, Redis 63791, lobby 25611, survival 25612, proxy 25610
user $ chat/live/perms.sh                 # the LuckPerms groups, through the proxy's console
user $ NODE_PATH=<menu/live/bot/node_modules> node chat/live/msg.js       # /msg, /reply, social spy
user $ NODE_PATH=<menu/live/bot/node_modules> node chat/live/friends.js   # XaliFriends with vanished friends
user $ NODE_PATH=<menu/live/bot/node_modules> node chat/live/friendmsg.js # XaliFriends' gate on /msg and /reply, cross-server messaging on and off
user $ NODE_PATH=<menu/live/bot/node_modules> node chat/live/staff.js     # XaliStaff's player picker, focus and tab completion
user $ chat/live/setup.sh stop
```

`setup.sh cmd <lobby|survival|proxy|redis|db> ...` sends a console command or runs `redis-cli` and `mariadb`. A bot joins the server a forced host of the proxy names
(`lobby.test`, `survival.test`). Both servers share the `xalichat` database (their `database.server-name` differs) and LuckPerms' `luckperms` database, and LuckPerms
tells the others of a change through Redis, which `msg.js` uses to change a see level while everyone is online.

PremiumVanish is a paid plugin, so `pv-stub/` stands in for it: the same `de.myzelyam.api.vanish` API on the servers and the proxy, `pv.use.level<n>` for a vanished player
and `pv.see.level<n>` for a viewer (`pv.use` and `pv.see` count as level 1), a viewer seeing the player when their level is not lower, the `vanished` metadata,
`hidePlayer`, and the servers telling the proxy on `premiumvanish:sync`. It is not the real plugin's code, so what it checks is how XaliChat uses the API.
With the real jar (2.10.3) in `$XC_DIR/real-pv/` before `setup.sh`, that is installed instead: it does not run on Folia (no `folia-supported`), so the two servers are then Paper 26.2
(downloaded once), PremiumVanish keeps its state in its own `premiumvanish` database in the same MariaDB, which is how the proxy learns who is vanished, and `LayeredSeeAndUsePermissions` is on in the
servers' and the proxy's configuration. The real plugin reads a player's levels when they join (its configuration: "you have to rejoin for changes to take effect"), so `msg.js` has a player rejoin
after LuckPerms changes a level; the stand-in follows at once. Both pass all 53 checks. The check covers:

| Case | Expected |
|---|---|
| Nobody vanished: same server, across servers, `/reply`, a name given in part | Delivered, with the echo to the sender. |
| A vanished player of use level 3, written to from the same server and the other | Found only by a see level of 3 or more; levels 0, 1 and 2 get "offline", also with the name given in part. |
| A vanished player of use level 2 | Found from level 2 (equal) and 3, not from 0 or 1, on the same server and across. |
| A vanished player writing, and the player who got it replying | The message is delivered; the reply is "offline" for a player who cannot see them. |
| A see level granted or taken away by LuckPerms | Follows within seconds with the stand-in (the player online), after the player rejoins with the real PremiumVanish; on the proxy (across servers) and on the server (same server). |
| Social spy, priority 100 on the lobby and 50 on survival | A spy reads a message when its priority is at least the higher of the two players', on the server of each player; nobody reads a message that was not delivered. |
| The log | Each server logs its own messages in the shared database, with the priority of both players. |

The same network has XaliFriends and XaliStaff on it (the proxy parts too), so the plugins that read the vanish state are tested against the same levels, and against each other:

| Script | Case | Expected |
|---|---|---|
| `friends.js` | A vanished friend, in `/friend list` | Offline for a friend of a lower see level (on either server), online for one of an equal or higher level. |
| `friends.js` | `/friend jump` to a vanished friend | "not online" below the level, sent to the server at or above it. |
| `friends.js` | A vanished friend leaving, and joining vanished (`pv.joinvanished`) | Only friends who can see them are told; a shown friend is announced to all. |
| `staff.js` | The player picker, `/xalistaff focus` and its tab completion, for a viewer of each level | A player hidden from the viewer is listed offline (never online, never vanished), cannot be looked at and is not completed; a viewer of a high enough level gets them online and marked vanished. |

`friendmsg.js` checks the gate XaliFriends registers (`PrivateMessageGate`, see [Working with other plugins](#working-with-other-plugins)) with the real `/friend` commands, under every setting of the
cross-server switch: on; off in survival's `config.yml`, in the lobby's, in both; off in the proxy's; and the proxy listing only the lobby (`cross-server-messages.servers`). Each runs the same senders and receivers (friends only, no one, everyone; a sender
with `xalichat.bypass.message.ignore`):

| Setting | Same server | Across servers |
|---|---|---|
| On | The gate decides: a friend is delivered, a stranger is told "isn't accepting messages from you", bypass skips it, `/reply` goes through it. | The receiver's server asks its own gate, so the same answers (a refusal comes back as the sender's "isn't accepting"); a friendship, an unfriending or a changed setting counts at once, also on the other server. |
| Off, in any of the ways | The same: the gate still decides. | Nothing crosses, not even a friend's message or one that bypasses the gate; the sender is told the player is offline and never that they are declining (nobody learns who takes messages from whom). |

XaliFriends makes private messages friends-only for a new player, which refuses what `msg.js` sends, so `setup.sh` sets `defaults.private-messages: ENABLED` for it. XaliStaff runs with no password
(`security.password.required: false`) and every test player is a `helper` (`perms.sh`). XaliCrates (`hide-radius`, which hides players with its own `hidePlayer(plugin, ...)` and so leaves PremiumVanish's alone) and the
XaliMenu essentials extension (EssentialsX's own vanish) are not part of this network.

## See also

- [Public API Wiki](wiki/Public-API.md) — `PrivateMessageGate` and `NetworkPlayers` usage examples
- [XaliFriends](../friends/README.md) — friend system that limits private messages to friends through the gate API
- [XaliStaff](../staff/README.md) — client mod with a channel per kind of message; private messages and the spies go to its channels
- [XaliMenu](../menu/README.md) — inventory menus that use the same text formatting
- [Gradle plugin](../xali-gradle/README.md) — descriptors and library loading
- [Root README](../README.md) — the workspace

## External resources

- [Plan](https://github.com/plan-player-analytics/Plan) — player analytics
- [SignedVelocity](https://github.com/4drian3d/SignedVelocity) — keeps signed chat working behind Velocity
- [PlaceholderAPI](https://wiki.placeholderapi.com/) — the placeholders

## License

Copyright (C) 2026 Xalitoria. Licensed under the **GNU General Public License v3.0 or later** (`GPL-3.0-or-later`), see [`LICENSE`](LICENSE). The `api` module is licensed under the **GNU Lesser General Public License v3.0 or later** (`LGPL-3.0-or-later`), see [`api/LICENSE`](api/LICENSE).
