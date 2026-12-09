# Commands and Permissions

## Command Naming & Override Rules

Every XaliChat Paper command has a primary label starting with `x` (such as `/xmessage` or `/xbroadcast`):
- Every multi-letter alias is registered **both bare and `x`-prefixed** (for example `/broadcast`, `/xbroadcast`, `/bc`, `/xbc`). One-letter aliases (`t`, `w`, `r`) are registered bare only.
- Every user-facing command (everything except `/xview`) is also exposed as a subcommand of `/xalichat` under its canonical name without the leading `x` (for example `/xalichat broadcast`, `/xalichat message`, `/xalichat silence`).
- **Automatic label claiming**: When another plugin (such as EssentialsX) already registered a plain label like `/reply` or `/nickname`, XaliChat claims it at startup and logs which labels it took over. `/xsilence` intentionally has **no** `/mute` alias so punishment plugins keep `/mute`.
- **Leaving plain labels to another plugin**: Set any command's toggle under `command-overrides` in `plugins/XaliChat/config.yml` to `false` and restart. XaliChat then registers only `x`-prefixed labels and `/xalichat <subcommand>`, leaving the bare aliases to vanilla or other plugins.

## Paper Commands

The **Aliases** column lists the bare aliases (each multi-letter alias also works with a leading `x` unless disabled via `command-overrides`).

| Command | Aliases | Description | Permission |
|---|---|---|---|
| `/xalichat` | `chat` | Show XaliChat help (also hosts every command below as `/xalichat <name>`). | none |
| `/xalichat reload` | `chat reload` | Reload `config.yml`, `language/<language>.yml`, and `announcements.yml`. | `xalichat.reload` |
| `/xmessage <target> <message>` | `message`, `msg`, `pm`, `tell`, `t`, `whisper`, `w` | Send a private message locally or across Velocity. Messaging `console` or `server` also requires `xalichat.message.console` or `xalichat.message.server`. | `xalichat.message` |
| `/xreply <message>` | `reply`, `r` | Reply to the last player exchanged with on any server (clears on disconnect). | `xalichat.message` |
| `/xspam say <repeat> <message>` | `spam` | Have online non-vanished players say `<message>` across `<repeat>` ticks (one per tick). | `xalichat.spam` |
| `/xspam stop` | `spam stop` | Stop the sender's active `/xspam` task. | `xalichat.spam` |
| `/xignore <player>` | `ignore` | Toggle ignoring a player's public chat and private messages. | `xalichat.ignore` |
| `/xsilence players` | `silence players` | Toggle hiding public chat from other players (personal setting). | `xalichat.setting.mute.players` |
| `/xsilence broadcasts` | `silence broadcasts` | Toggle hiding broadcasts and announcements (personal setting). | `xalichat.setting.mute.broadcasts` |
| `/xsilence messages` | `silence messages` | Toggle blocking incoming private messages (personal setting). | `xalichat.setting.mute.messages` |
| `/xmsgtoggle` | `msgtoggle`, `pmtoggle`, `togglemsg`, `togglepm` | Shortcut for `/xsilence messages`. | `xalichat.setting.mute.messages` |
| `/xcommandspy` | `commandspy` | Toggle seeing commands run by players at or below your command spy priority. | `xalichat.admin.spy.command` |
| `/xsocialspy` | `socialspy` | Toggle seeing private messages between players at or below your social spy priority. | `xalichat.admin.spy.social` |
| `/xchatlog [filters]` | `chatlog` | Search chat logs (`player:<name\|uuid>`, `since:<dur>`, `text:<word>`, `server:<name\|*>`, `page:<n>`), 9 entries per page. | `xalichat.admin.chatlog` |
| `/xchatlog help` | `chatlog help` | Show `/chatlog` filter and subcommand help. | `xalichat.admin.chatlog` |
| `/xchatlog export <filename> [filters]` | `chatlog export` | Export matching chat logs to `plugins/XaliChat/exports/<filename>.txt`. | `xalichat.admin.chatlog.export` |
| `/xchatlog import <filename>` | `chatlog import` | View an exported log file read-only in chat. | `xalichat.admin.chatlog.import` |
| `/xnickname <nickname\|reset\|off>` | `nickname`, `nick` | Set or reset your own nickname. Not registered if `nickname.enable: false`. | `xalichat.command.nickname` |
| `/xnickname <player\|uuid> <nickname\|reset\|off>` | `nickname`, `nick` | Set or reset another player's nickname (offline players included). | `xalichat.command.nickname.others` |
| `/xbroadcast <message>` | `broadcast`, `bcast`, `bc` | Broadcast a formatted message to online players on this server. | `xalichat.admin.broadcast` |
| `/xgbroadcast <message>` | `gbroadcast`, `gbcast`, `gbc` | Broadcast a formatted message to every server behind Velocity. | `xalichat.admin.broadcast.global` |
| `/xannounce <announcement> [player]` | `announce`, `ann` | Play an announcement from `announcements.yml` on this server (optionally targeting `[player]`). | `xalichat.admin.announce` |
| `/xgannounce <announcement> [player]` | `gannounce`, `gann` | Play a master announcement on every server matching its `servers` filter. | `xalichat.admin.announce.global` |
| `/xview <id>` | *(none; not under `/xalichat`)* | Open a read-only interactive inventory or ender chest snapshot from chat. | none |

> [!NOTE]
> Global commands (`/xgbroadcast`, `/xgannounce`) travel over the `xalichat:main` plugin channel and require Velocity modern forwarding plus at least one online player on the sending server to carry the packet. Without Velocity forwarding they fall back to local execution with a warning; with forwarding enabled on an empty server they report that nothing was sent.

## Velocity Commands

| Command | Description | Permission |
|---|---|---|
| `/xalichatv reload` | Reload Velocity's `plugins/xalichat/config.yml`, master `announcements.yml`, Redis connection, and Plan/XaliStaff log connection. | `xalichatv.reload` |
| `/xalichatv greload` | Run `/xalichatv reload` and instruct every connected Paper server (that has at least one online player) to run `/xalichat reload`. Reports any empty servers that could not be reached. | `xalichatv.greload` |

The proxy console always has permission to run `/xalichatv`.

## Permissions Reference

### General & Command Permissions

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
| `xalichat.admin.chatlog` | Search and view chat logs with `/chatlog`. |
| `xalichat.admin.chatlog.export` | Export chat logs with `/chatlog export`. |
| `xalichat.admin.chatlog.import` | View exported chat logs with `/chatlog import`. |
| `xalichat.admin.broadcast` | Run `/xbroadcast`. |
| `xalichat.admin.broadcast.global` | Run `/xgbroadcast`. |
| `xalichat.admin.announce` | Run `/xannounce`. |
| `xalichat.admin.announce.global` | Run `/xgannounce`. |
| `xalichat.admin.alert.characters` | Receive staff alerts when `characters.mode` is `alert`. |

### Interactive Chat Permissions

| Permission | Description |
|---|---|
| `xalichat.interactive.item` | Expand `[item]` / `[i]` / `[hand]` tokens. |
| `xalichat.interactive.inventory` | Expand `[inv]` / `[inventory]` tokens. |
| `xalichat.interactive.ender` | Expand `[ender]` / `[ec]` / `[enderchest]` tokens. |
| `xalichat.interactive.ping` | Expand `[ping]` tokens. |
| *(configured per custom token)* | Whatever `permission` string is set under `interactive-chat.custom.<key>` (empty allows everyone). |

### Formatting Permissions

Each of the seven formatting prefixes supports the same sub-nodes:

| Prefix | Scope |
|---|---|
| `xalichat.format.global` | Public chat. |
| `xalichat.format.message` | Private messages (`/msg`, `/reply`). |
| `xalichat.format.discord` | Incoming DiscordSRV messages (checked against linked Minecraft player). |
| `xalichat.format.broadcast` | `/xbroadcast` and `/xgbroadcast`. |
| `xalichat.format.nickname` | Setting your own nickname. |
| `xalichat.format.nickname.others` | Setting another player's nickname. |
| `xalichat.format.sign` | Text written on signs. |

| Sub-node | Allows |
|---|---|
| `<prefix>.color` | Legacy color codes (`&0`–`&f`), `&#RRGGBB`, and MiniMessage color tags. |
| `<prefix>.gradient` | CMI gradients (`{#a0a>}...{#fff<}`), `<gradient>`, `<rainbow>`, `<transition>`, and `<pride>`. |
| `<prefix>.shadow` | MiniMessage `<shadow>` color tags. |
| `<prefix>.decor.*` | All text decorations. |
| `<prefix>.decor.<name>` | Specific decoration: `obfuscated`/`magic`/`k`, `bold`/`b`/`l`, `strikethrough`/`st`/`m`, `underline`/`u`/`n`, `italic`/`i`/`em`/`o`, `reset`/`r`. |
| `<prefix>.link` | Automatically turns plain-text `http://`, `https://`, and `www.` URLs into clickable links. |
| `<prefix>.tag.<name>` | Exact-node-only permission for risky MiniMessage tags (see below). |

#### Risky Tag Nodes (Exact Match Required)

Wildcards (`*`, `xalichat.*`, `<prefix>.*`, `<prefix>.tag.*`) **never** grant the tags below. Grant each exact node individually (operators hold them unless explicitly negated):

| Node under `<prefix>.tag.` | MiniMessage Tag(s) |
|---|---|
| `click` | `<click>` (run command, open URL, copy to clipboard) |
| `hover` | `<hover>` (text, item, or entity tooltip) |
| `insert` | `<insert>` (shift-click chat insertion) |
| `key` | `<key>` (client keybind) |
| `score` | `<score>` (scoreboard value) |
| `nbt`, `data` | `<nbt>` (server/entity/block NBT data) |
| `selector`, `sel` | `<selector>` (entity selector) |
| `head` | `<head>` (player head glyph) |
| `sprite` | `<sprite>` (atlas sprite) |
| `font` | `<font>` (custom font) |
| `newline` | `<newline>` (line break inside a single message) |
| `lang`, `tr`, `translate`, `lang_or`, `tr_or`, `translate_or` | Translation keys |

### Bypass Permissions

| Permission | Effect |
|---|---|
| `xalichat.bypass.message.ignore` | Cannot be ignored; bypasses others' `/ignore` lists, `/msgtoggle` (`/silence messages`), and registered `PrivateMessageGate` checks. |
| `xalichat.bypass.mute.players` | Public chat still reaches players who enabled `/silence players`. |
| `xalichat.bypass.mute.broadcasts` | Broadcasts and announcements still reach players who enabled `/silence broadcasts`. |
| `xalichat.bypass.characters` | Exempts public chat and private messages from `characters` filtering. |

### Spy Priority Permissions

Command spy and social spy rank players independently. A player's priority for a spy is the highest non-negative integer `<n>` they hold under that spy's node (`0` if none; `Int.MAX_VALUE` for operators and wildcards). A staff member reads a line only when their priority for that spy is **greater than or equal to** every participant's priority.

| Permission | Effect |
|---|---|
| `xalichat.admin.spy.command.<n>` | Sets command spy priority to `<n>` (highest granted number wins). |
| `xalichat.admin.spy.social.<n>` | Sets social spy priority to `<n>` (highest granted number wins). |
| `xalichat.admin.spy.command.*` | Operator-level priority for command spy only. |
| `xalichat.admin.spy.social.*` | Operator-level priority for social spy only. |
| `xalichat.admin.spy.*` | Operator-level priority for both command spy and social spy. |

> [!WARNING]
> Numbered priority nodes only set rank—they do **not** grant `/commandspy` or `/socialspy` on their own. Conversely, granting a wildcard such as `xalichat.admin.spy.*` or `xalichat.admin.spy.command.*` gives the player operator-level spy priority that outranks all numbered groups.

### Velocity, Plan Web, & XaliStaff Proxy Permissions

| Permission | Platform | Description |
|---|---|---|
| `xalichatv.reload` | Velocity | Run `/xalichatv reload`. |
| `xalichatv.greload` | Velocity | Run `/xalichatv greload`. |
| `xalichat.log` | Plan Web / Velocity (XaliStaff) | View the `/xalichat` log page and Plan plugin cards (chat + commands); search chat and command history in XaliStaff (requires `xalistaff.history`). |
| `xalichat.messages` | Plan Web / Velocity (XaliStaff) | View logged private messages in Plan's `/xalichat` page and XaliStaff history (requires `logging.messages.enable: true`). |

> [!IMPORTANT]
> `xalichat.log` and `xalichat.messages` are registered as **Plan web permissions** (not Bukkit permissions) for the web UI, and checked as **Velocity permissions** for XaliStaff's proxy history. They are deliberately non-nested because Plan treats any shorter prefix as granting all child permissions.
