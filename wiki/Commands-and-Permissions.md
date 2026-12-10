# Commands and Permissions

## Command Naming and Override Rules

Every XaliChat Paper command uses an `x`-prefixed primary label (such as `/xmessage` or `/xbroadcast`):
- Multi-letter aliases register **both bare and `x`-prefixed** (for example `/broadcast`, `/xbroadcast`, `/bc`, `/xbc`). Single-letter aliases (`t`, `w`, `r`) register bare only.
- Every command except `/xview` is also exposed under `/xalichat` without the leading `x` (for example `/xalichat broadcast`, `/xalichat message`, `/xalichat silence`).
- **Automatic claiming**: If another plugin (such as EssentialsX) already registered a plain label like `/reply` or `/nickname`, XaliChat claims it on startup and logs the takeover. `/xsilence` intentionally has **no** `/mute` alias so punishment plugins keep `/mute`.
- **Yielding plain labels**: Set a command's entry under `command-overrides` in `plugins/XaliChat/config.yml` to `false` and restart. XaliChat keeps `/x<command>`, `/x<alias>`, and `/xalichat <subcommand>` active while leaving bare aliases to vanilla or other plugins.

## Common Command Examples

**Players**

```text
/msg Alex Meet at spawn?
/r On my way!
/ignore Griefer123
/silence broadcasts
/msgtoggle
/nickname &bStarlight
/nickname reset
```

**Moderators**

```text
/commandspy
/socialspy
/chatlog player:Griefer123 since:1h
/chatlog text:discord server:* since:24h
/chatlog export report-01 player:Griefer123 since:1d
/chatlog import report-01
```

**Admins**

```text
/xbroadcast <gradient:#a0a:#fff>Server restart in 5 minutes!</gradient>
/xgbroadcast &eNetwork event starting in Lobby!
/xannounce discord
/xgannounce rank-titan Steve
/nickname Steve &6KingSteve
/xalichat reload
/xalichatv greload
```

## Paper Commands

The **Aliases** column lists bare aliases; multi-letter aliases also work with a leading `x` unless disabled in `command-overrides`.

| Command | Aliases | Description | Permission |
|---|---|---|---|
| `/xalichat` | `chat` | Show help (also hosts every command below as `/xalichat <name>`). | none |
| `/xalichat reload` | `chat reload` | Reload `config.yml`, `language/<language>.yml`, and `announcements.yml`. | `xalichat.reload` |
| `/xmessage <target> <message>` | `message`, `msg`, `pm`, `tell`, `t`, `whisper`, `w` | Send a private message locally or across Velocity. Messaging `console`/`server` also requires `xalichat.message.console` or `xalichat.message.server`. | `xalichat.message` |
| `/xreply <message>` | `reply`, `r` | Reply to the last player exchanged with on any server (resets on disconnect). | `xalichat.message` |
| `/xspam say <repeat> <message>` | `spam` | Have online non-vanished players say `<message>` across `<repeat>` ticks (one per tick). | `xalichat.spam` |
| `/xspam stop` | `spam stop` | Stop the sender's active `/xspam` task. | `xalichat.spam` |
| `/xignore <player>` | `ignore` | Toggle ignoring a player's public chat and private messages. | `xalichat.ignore` |
| `/xsilence players` | `silence players` | Toggle hiding public chat from other players. | `xalichat.setting.mute.players` |
| `/xsilence broadcasts` | `silence broadcasts` | Toggle hiding broadcasts and announcements. | `xalichat.setting.mute.broadcasts` |
| `/xsilence messages` | `silence messages` | Toggle blocking incoming private messages. | `xalichat.setting.mute.messages` |
| `/xmsgtoggle` | `msgtoggle`, `pmtoggle`, `togglemsg`, `togglepm` | Shortcut for `/xsilence messages`. | `xalichat.setting.mute.messages` |
| `/xcommandspy` | `commandspy` | Toggle seeing commands run by players at or below your command spy priority. | `xalichat.admin.spy.command` |
| `/xsocialspy` | `socialspy` | Toggle seeing private messages between players at or below your social spy priority. | `xalichat.admin.spy.social` |
| `/xchatlog [filters]` | `chatlog` | Search logs (`player:<name\|uuid>`, `since:<dur>`, `text:<word>`, `server:<name\|*>`, `page:<n>`), 9 entries/page. | `xalichat.admin.chatlog` |
| `/xchatlog help` | `chatlog help` | Show `/chatlog` filter and subcommand help. | `xalichat.admin.chatlog` |
| `/xchatlog export <filename> [filters]` | `chatlog export` | Export matching logs to `plugins/XaliChat/exports/<filename>.txt`. | `xalichat.admin.chatlog.export` |
| `/xchatlog import <filename>` | `chatlog import` | View an exported log file read-only in chat. | `xalichat.admin.chatlog.import` |
| `/xnickname <nickname\|reset\|off>` | `nickname`, `nick` | Set or reset your own nickname. Not registered if `nickname.enable: false`. | `xalichat.command.nickname` |
| `/xnickname <player\|uuid> <nickname\|reset\|off>` | `nickname`, `nick` | Set or reset another player's nickname (offline players included). | `xalichat.command.nickname.others` |
| `/xbroadcast <message>` | `broadcast`, `bcast`, `bc` | Broadcast a formatted message on this server. | `xalichat.admin.broadcast` |
| `/xgbroadcast <message>` | `gbroadcast`, `gbcast`, `gbc` | Broadcast a formatted message to every server behind Velocity. | `xalichat.admin.broadcast.global` |
| `/xannounce <announcement> [player]` | `announce`, `ann` | Play an announcement from `announcements.yml` on this server (optionally targeting `[player]`). | `xalichat.admin.announce` |
| `/xgannounce <announcement> [player]` | `gannounce`, `gann` | Play a master announcement on every server matching its `servers` filter. | `xalichat.admin.announce.global` |
| `/xview <id>` | *(none; not under `/xalichat`)* | Open a read-only interactive inventory or ender chest snapshot. | none |

> [!NOTE]
> Global commands (`/xgbroadcast`, `/xgannounce`) travel over `xalichat:main` and require Velocity modern forwarding plus at least one online player on the sending server. Without forwarding they fall back to local execution with a warning; with forwarding enabled on an empty server they report that nothing was sent.

## Velocity Commands

| Command | Description | Permission |
|---|---|---|
| `/xalichatv reload` | Reload Velocity's `plugins/xalichat/config.yml`, master `announcements.yml`, Redis connection, and Plan/XaliStaff log connection. | `xalichatv.reload` |
| `/xalichatv greload` | Run `/xalichatv reload` and tell every connected Paper server (with at least one online player) to run `/xalichat reload`. Reports empty servers that could not be reached. | `xalichatv.greload` |

The proxy console always has permission to run `/xalichatv`.

## Quick LuckPerms Setup

The commands below configure four typical LuckPerms groups.

### Default Players (`default`)

Private messaging, ignore, personal silence settings, and `[ping]`:

```text
/lp group default permission set xalichat.message true
/lp group default permission set xalichat.ignore true
/lp group default permission set xalichat.setting.mute.players true
/lp group default permission set xalichat.setting.mute.broadcasts true
/lp group default permission set xalichat.setting.mute.messages true
/lp group default permission set xalichat.interactive.ping true
```

### VIP / Donors (`vip`)

Chat, PM, and sign colors, gradients, clickable links, interactive items/inventories/ender chests, and nicknames:

```text
/lp group vip permission set xalichat.format.global.color true
/lp group vip permission set xalichat.format.global.gradient true
/lp group vip permission set xalichat.format.global.decor.bold true
/lp group vip permission set xalichat.format.global.decor.italic true
/lp group vip permission set xalichat.format.global.link true
/lp group vip permission set xalichat.format.message.color true
/lp group vip permission set xalichat.format.message.link true
/lp group vip permission set xalichat.format.sign.color true
/lp group vip permission set xalichat.interactive.item true
/lp group vip permission set xalichat.interactive.inventory true
/lp group vip permission set xalichat.interactive.ender true
/lp group vip permission set xalichat.command.nickname true
/lp group vip permission set xalichat.format.nickname.color true
/lp group vip permission set xalichat.format.nickname.gradient true
```

### Moderators (`mod`)

Command and social spy (priority `10`), chat logs, character alerts, local broadcasts/announcements, and ignore/mute bypass:

```text
/lp group mod permission set xalichat.admin.spy.command true
/lp group mod permission set xalichat.admin.spy.command.10 true
/lp group mod permission set xalichat.admin.spy.social true
/lp group mod permission set xalichat.admin.spy.social.10 true
/lp group mod permission set xalichat.admin.chatlog true
/lp group mod permission set xalichat.admin.chatlog.export true
/lp group mod permission set xalichat.admin.alert.characters true
/lp group mod permission set xalichat.admin.broadcast true
/lp group mod permission set xalichat.admin.announce true
/lp group mod permission set xalichat.bypass.message.ignore true
/lp group mod permission set xalichat.bypass.mute.players true
/lp group mod permission set xalichat.bypass.characters true
```

### Admins (`admin`)

Reloading, global broadcasts/announcements, higher spy priority (`50`), nickname editing for others, and Velocity reload commands:

```text
/lp group admin permission set xalichat.reload true
/lp group admin permission set xalichat.admin.broadcast.global true
/lp group admin permission set xalichat.admin.announce.global true
/lp group admin permission set xalichat.admin.spy.command.50 true
/lp group admin permission set xalichat.admin.spy.social.50 true
/lp group admin permission set xalichat.admin.chatlog.import true
/lp group admin permission set xalichat.command.nickname.others true
/lp group admin permission set xalichat.format.nickname.others.color true
/lp group admin permission set xalichat.format.broadcast.color true
/lp group admin permission set xalichat.format.broadcast.gradient true
/lp group admin permission set xalichat.bypass.mute.broadcasts true
/lp group admin permission set xalichat.message.console true
/lp group admin permission set xalichatv.reload true
/lp group admin permission set xalichatv.greload true
```

> [!TIP]
> Grant `xalichat.log` (and optionally `xalichat.messages`) in **Plan's web user permissions** for `/xalichat` web access, and on **Velocity** alongside `xalistaff.history` for XaliStaff proxy history.

## Permissions Reference

### General and Command Permissions

| Permission | Description |
|---|---|
| `xalichat.reload` | Run `/xalichat reload`. |
| `xalichat.message` | Use `/msg` and `/reply`. |
| `xalichat.message.console` | Send private messages to `console` (either this or `.server` suffices). |
| `xalichat.message.server` | Send private messages to `server` / console. |
| `xalichat.spam` | Use `/xspam say` and `/xspam stop`. |
| `xalichat.ignore` | Use `/xignore`. |
| `xalichat.setting.mute` | Parent node for personal silence settings. |
| `xalichat.setting.mute.players` | Use `/xsilence players`. |
| `xalichat.setting.mute.broadcasts` | Use `/xsilence broadcasts`. |
| `xalichat.setting.mute.messages` | Use `/xsilence messages` and `/xmsgtoggle`. |
| `xalichat.command.nickname` | Set or reset your own nickname. |
| `xalichat.command.nickname.others` | Set or reset another player's nickname. |
| `xalichat.admin.spy.command` | Toggle `/xcommandspy`. |
| `xalichat.admin.spy.social` | Toggle `/xsocialspy`. |
| `xalichat.admin.chatlog` | Search chat logs with `/chatlog`. |
| `xalichat.admin.chatlog.export` | Export chat logs with `/chatlog export`. |
| `xalichat.admin.chatlog.import` | View exported logs with `/chatlog import`. |
| `xalichat.admin.broadcast` | Run `/xbroadcast`. |
| `xalichat.admin.broadcast.global` | Run `/xgbroadcast`. |
| `xalichat.admin.announce` | Run `/xannounce`. |
| `xalichat.admin.announce.global` | Run `/xgannounce`. |
| `xalichat.admin.alert.characters` | Receive alerts when `characters.mode` is `alert`. |

### Interactive Chat Permissions

| Permission | Description |
|---|---|
| `xalichat.interactive.item` | Expand `[item]` / `[i]` / `[hand]`. |
| `xalichat.interactive.inventory` | Expand `[inv]` / `[inventory]`. |
| `xalichat.interactive.ender` | Expand `[ender]` / `[ec]` / `[enderchest]`. |
| `xalichat.interactive.ping` | Expand `[ping]`. |
| *(configured per custom token)* | `permission` string under `interactive-chat.custom.<key>` (`""` allows everyone). |

### Formatting Permissions

All seven prefixes accept the same sub-nodes:

| Prefix | Scope |
|---|---|
| `xalichat.format.global` | Public chat. |
| `xalichat.format.message` | Private messages (`/msg`, `/reply`). |
| `xalichat.format.discord` | Incoming DiscordSRV messages (checked against linked Minecraft player). |
| `xalichat.format.broadcast` | `/xbroadcast` and `/xgbroadcast`. |
| `xalichat.format.nickname` | Own nickname. |
| `xalichat.format.nickname.others` | Another player's nickname. |
| `xalichat.format.sign` | Sign lines. |

| Sub-node | Allows |
|---|---|
| `<prefix>.color` | Legacy `&0`–`&f`, `&#RRGGBB`, and MiniMessage color tags. |
| `<prefix>.gradient` | CMI gradients (`{#a0a>}...{#fff<}`), `<gradient>`, `<rainbow>`, `<transition>`, `<pride>`. |
| `<prefix>.shadow` | MiniMessage `<shadow>` tags. |
| `<prefix>.decor.*` | All text decorations. |
| `<prefix>.decor.<name>` | Specific decoration: `obfuscated`/`magic`/`k`, `bold`/`b`/`l`, `strikethrough`/`st`/`m`, `underline`/`u`/`n`, `italic`/`i`/`em`/`o`, `reset`/`r`. |
| `<prefix>.link` | Automatically converts plain-text `http://`, `https://`, and `www.` URLs into clickable links. |
| `<prefix>.tag.<name>` | Exact-node-only permission for risky MiniMessage tags (below). |

#### Risky Tag Nodes (Exact Match Required)

Wildcards (`*`, `xalichat.*`, `<prefix>.*`, `<prefix>.tag.*`) **never** grant these tags. Grant each exact node individually (operators hold them unless explicitly negated):

| Node under `<prefix>.tag.` | MiniMessage Tag(s) |
|---|---|
| `click` | `<click>` (run command, open URL, copy to clipboard) |
| `hover` | `<hover>` (text, item, or entity tooltip) |
| `insert` | `<insert>` (shift-click insertion) |
| `key` | `<key>` (client keybind) |
| `score` | `<score>` (scoreboard value) |
| `nbt`, `data` | `<nbt>` (server/entity/block NBT data) |
| `selector`, `sel` | `<selector>` (entity selector) |
| `head` | `<head>` (player head glyph) |
| `sprite` | `<sprite>` (atlas sprite) |
| `font` | `<font>` (custom font) |
| `newline` | `<newline>` (line break inside one message) |
| `lang`, `tr`, `translate`, `lang_or`, `tr_or`, `translate_or` | Translation keys |

### Bypass Permissions

| Permission | Effect |
|---|---|
| `xalichat.bypass.message.ignore` | Cannot be ignored; bypasses `/ignore`, `/msgtoggle` (`/silence messages`), and registered `PrivateMessageGate` checks. |
| `xalichat.bypass.mute.players` | Public chat reaches players with `/silence players`. |
| `xalichat.bypass.mute.broadcasts` | Broadcasts and announcements reach players with `/silence broadcasts`. |
| `xalichat.bypass.characters` | Exempts public chat and PMs from `characters` filtering. |

### Spy Priority Permissions

Command spy and social spy rank players independently. Priority is the highest non-negative integer `<n>` granted under that spy (`0` if none; `Int.MAX_VALUE` for operators and wildcards). A staff member sees a line only when their priority for that spy is **greater than or equal to** every participant's priority.

| Permission | Effect |
|---|---|
| `xalichat.admin.spy.command.<n>` | Sets command spy priority to `<n>` (highest number wins). |
| `xalichat.admin.spy.social.<n>` | Sets social spy priority to `<n>` (highest number wins). |
| `xalichat.admin.spy.command.*` | Operator-level priority for command spy only. |
| `xalichat.admin.spy.social.*` | Operator-level priority for social spy only. |
| `xalichat.admin.spy.*` | Operator-level priority for both command spy and social spy. |

> [!WARNING]
> Numbered priority nodes only set rank; they do **not** grant `/commandspy` or `/socialspy`. Wildcards such as `xalichat.admin.spy.*` or `xalichat.admin.spy.command.*` grant operator-level priority that outranks all numbered groups.

### Velocity, Plan Web, and XaliStaff Proxy Permissions

| Permission | Platform | Description |
|---|---|---|
| `xalichatv.reload` | Velocity | Run `/xalichatv reload`. |
| `xalichatv.greload` | Velocity | Run `/xalichatv greload`. |
| `xalichat.log` | Plan Web / Velocity (XaliStaff) | View `/xalichat` log console and Plan plugin cards (chat + commands); search chat and command history in XaliStaff (requires `xalistaff.history`). |
| `xalichat.messages` | Plan Web / Velocity (XaliStaff) | View logged private messages in Plan's `/xalichat` page and XaliStaff history (requires `logging.messages.enable: true`). |

> [!IMPORTANT]
> `xalichat.log` and `xalichat.messages` are **Plan web permissions** (not Bukkit permissions) for Plan's UI, and **Velocity permissions** for XaliStaff history. They are non-nested because Plan treats shorter prefixes as parent permissions.
