# Commands and Permissions

This page covers XaliChat's Paper and Velocity commands, alias overrides, ready-to-paste LuckPerms examples, and every permission node.

## Command Naming and Alias Rules

Every XaliChat Paper command has an `x`-prefixed primary name (like `/xmessage` or `/xbroadcast`):

- Multi-letter aliases work **both bare and with `x`** (for example `/broadcast`, `/xbroadcast`, `/bc`, and `/xbc`). Single-letter aliases (`t`, `w`, `r`) work bare only.
- Every command except `/xview` also works under `/xalichat` without the `x` (such as `/xalichat broadcast`, `/xalichat message`, or `/xalichat silence`).
- **Automatic claiming**: If another plugin (like EssentialsX) already uses a plain command like `/reply` or `/nickname`, XaliChat claims it on startup and logs a notice. `/xsilence` intentionally has **no** `/mute` alias so punishment plugins keep `/mute`.
- **Releasing plain commands**: Set any entry under `command-overrides` in `plugins/XaliChat/config.yml` to `false` and restart. XaliChat keeps `/x<command>`, `/x<alias>`, and `/xalichat <subcommand>` working while leaving plain aliases to vanilla or other plugins.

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

**What players see when Steve runs `/msg Alex Meet at spawn?`:**

Steve sees:

```text
To Alex: Meet at spawn?
```

Alex sees:

```text
From Steve: Meet at spawn?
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

The **Aliases** column lists bare aliases. Multi-letter aliases also work with a leading `x`. Setting an entry to `false` in `command-overrides` disables only the **bare** aliases while keeping the `x`-prefixed aliases active.

### Messaging and Personal Moderation

| Command | Aliases | Description | Permission |
|---|---|---|---|
| `/xmessage <target> <message>` | `message`, `msg`, `pm`, `tell`, `t`, `whisper`, `w` | Send a local or cross-server private message. Messaging `console` or `server` also requires `xalichat.message.console` or `xalichat.message.server`. | `xalichat.message` |
| `/xreply <message>` | `reply`, `r` | Reply to the last person you exchanged private messages with on any server (clears when you leave the server). | `xalichat.message` |
| `/xignore <player>` | `ignore` | Hide a player's public chat and block their private messages. | `xalichat.ignore` |
| `/xsilence players` | `silence players` | Toggle hiding public chat from other players. | `xalichat.setting.mute.players` |
| `/xsilence broadcasts` | `silence broadcasts` | Toggle hiding broadcasts and announcements. | `xalichat.setting.mute.broadcasts` |
| `/xsilence messages` | `silence messages` | Toggle blocking incoming private messages. | `xalichat.setting.mute.messages` |
| `/xmsgtoggle` | `msgtoggle`, `pmtoggle`, `togglemsg`, `togglepm` | Shortcut for `/xsilence messages`. | `xalichat.setting.mute.messages` |

### Nicknames and Interactive Previews

| Command | Aliases | Description | Permission |
|---|---|---|---|
| `/xnickname <nickname\|reset\|off>` | `nickname`, `nick` | Set or clear your own nickname. Disabled if `nickname.enable: false`. | `xalichat.command.nickname` |
| `/xnickname <player\|uuid> <nickname\|reset\|off>` | `nickname`, `nick` | Set or clear another player's nickname (works for offline players). | `xalichat.command.nickname.others` |
| `/xview <id>` | *(none; not under `/xalichat`)* | Open a read-only `[Inventory]` or `[Ender Chest]` preview. | none |

### Broadcasts and Announcements

| Command | Aliases | Description | Permission |
|---|---|---|---|
| `/xbroadcast <message>` | `broadcast`, `bcast`, `bc` | Send a formatted broadcast on this server. | `xalichat.admin.broadcast` |
| `/xgbroadcast <message>` | `gbroadcast`, `gbcast`, `gbc` | Send a formatted broadcast to every server behind Velocity. | `xalichat.admin.broadcast.global` |
| `/xannounce <announcement> [player]` | `announce`, `ann` | Play an announcement from `announcements.yml` on this server. Optional `[player]` sets the subject for placeholders and conditions, while `message` steps still go to everyone online who has not muted broadcasts. | `xalichat.admin.announce` |
| `/xgannounce <announcement> [player]` | `gannounce`, `gann` | Play a master announcement on every server matching its `servers` filter. Optional `[player]` sets the subject for placeholders and conditions, while `message` steps still go to everyone online who has not muted broadcasts. | `xalichat.admin.announce.global` |

> [!NOTE]
> Global commands (`/xgbroadcast`, `/xgannounce`) need Velocity modern forwarding and at least one online player on the sending server. Without forwarding, they fall back to local-only with a warning. On an empty server behind Velocity, they report that nothing was sent.

### Staff, Logging, and Admin Tools

| Command | Aliases | Description | Permission |
|---|---|---|---|
| `/xalichat` | `chat` | Show command help (also runs every Paper command above except `/xview` as `/xalichat <name>`). | none |
| `/xalichat reload` | `chat reload` | Reload `config.yml`, `language/<language>.yml`, and `announcements.yml`. | `xalichat.reload` |
| `/xcommandspy` | `commandspy` | Toggle live command spy for players at or below your command spy priority. | `xalichat.admin.spy.command` |
| `/xsocialspy` | `socialspy` | Toggle live social spy for private messages at or below your social spy priority. | `xalichat.admin.spy.social` |
| `/xchatlog [filters]` | `chatlog` | Search public chat logs (`player:<name\|uuid>`, `since:<dur>`, `text:<word>`, `server:<name\|*>`, `page:<n>`). Returns up to **500** newest matches, shown 9 per page. | `xalichat.admin.chatlog` |
| `/xchatlog help` | `chatlog help` | Show `/chatlog` filter help. | `xalichat.admin.chatlog` |
| `/xchatlog export <filename> [filters]` | `chatlog export` | Save up to **500** matching entries into `plugins/XaliChat/exports/` (up to 64 chars, no leading `.`; adds `.txt` only when the name has no dot). | `xalichat.admin.chatlog` + `xalichat.admin.chatlog.export` |
| `/xchatlog import <filename>` | `chatlog import` | View an exported log file read-only in chat. | `xalichat.admin.chatlog` + `xalichat.admin.chatlog.import` |
| `/xspam say <repeat> <message>` | `spam` | Makes online, non-vanished players say `<message>` once per game tick, repeated `1` to `200` times. Blocks text starting with `/`. | `xalichat.spam` |
| `/xspam stop` | `spam stop` | Stop your active `/xspam` task. | `xalichat.spam` |

## Velocity Commands

| Command | Description | Permission |
|---|---|---|
| `/xalichatv reload` | Reload Velocity's `plugins/xalichat/config.yml`, master `announcements.yml`, Redis connection, and Plan/XaliStaff log connection. | `xalichatv.reload` |
| `/xalichatv greload` | Run `/xalichatv reload` and tell every Paper server with at least one online player to run `/xalichat reload`. Lists empty servers that could not be reached. | `xalichatv.greload` |

The Velocity console always has permission to run `/xalichatv`.

## Quick LuckPerms Setup

Use these commands to configure four common LuckPerms groups.

### Default Players (`default`)

Private messaging, ignore, personal silence toggles, and `[ping]`:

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

Reloading, global broadcasts/announcements, full `/chatlog` access, higher spy priority (`50`), and nickname editing for others (if `admin` inherits from `mod` in LuckPerms, you can skip repeating the base spy and `chatlog` nodes):

**On Paper:**

```text
/lp group admin permission set xalichat.reload true
/lp group admin permission set xalichat.admin.broadcast.global true
/lp group admin permission set xalichat.admin.announce.global true
/lp group admin permission set xalichat.admin.spy.command true
/lp group admin permission set xalichat.admin.spy.command.50 true
/lp group admin permission set xalichat.admin.spy.social true
/lp group admin permission set xalichat.admin.spy.social.50 true
/lp group admin permission set xalichat.admin.chatlog true
/lp group admin permission set xalichat.admin.chatlog.export true
/lp group admin permission set xalichat.admin.chatlog.import true
/lp group admin permission set xalichat.command.nickname.others true
/lp group admin permission set xalichat.format.nickname.others.color true
/lp group admin permission set xalichat.format.broadcast.color true
/lp group admin permission set xalichat.format.broadcast.gradient true
/lp group admin permission set xalichat.bypass.mute.broadcasts true
/lp group admin permission set xalichat.message.console true
```

**On Velocity (run with `/lpv`):**

```text
/lpv group admin permission set xalichatv.reload true
/lpv group admin permission set xalichatv.greload true
```

> [!TIP]
> Grant `xalichat.log` (and optionally `xalichat.messages`) in **Plan's web permissions** for `/xalichat` web access, and on **Velocity** (`/lpv`) alongside `xalistaff.history` for XaliStaff proxy history.

## Permissions Reference

### General and Command Permissions

#### Player Messaging and Silence

| Permission | Description |
|---|---|
| `xalichat.message` | Use `/msg` and `/reply`. |
| `xalichat.message.console` | Let players send private messages to the server console (`/msg console ...` or `/msg server ...`). Granting either `.console` or `.server` works. |
| `xalichat.message.server` | Alternate node for sending private messages to the server console (works the same as `xalichat.message.console`). |
| `xalichat.ignore` | Use `/xignore`. |
| `xalichat.setting.mute.players` | Use `/xsilence players`. (Grant the three specific `.players`, `.broadcasts`, and `.messages` nodes — bare `xalichat.setting.mute` alone does not unlock `/xsilence`.) |
| `xalichat.setting.mute.broadcasts` | Use `/xsilence broadcasts`. |
| `xalichat.setting.mute.messages` | Use `/xsilence messages` and `/xmsgtoggle`. |

#### Nicknames

| Permission | Description |
|---|---|
| `xalichat.command.nickname` | Set or clear your own nickname. |
| `xalichat.command.nickname.others` | Set or clear another player's nickname. |

#### Staff Spying, Chat Logs, and Alerts

| Permission | Description |
|---|---|
| `xalichat.admin.spy.command` | Toggle `/xcommandspy`. |
| `xalichat.admin.spy.social` | Toggle `/xsocialspy`. |
| `xalichat.admin.chatlog` | Search public chat logs with `/chatlog` (also required to use `export` and `import`). |
| `xalichat.admin.chatlog.export` | Export chat logs with `/chatlog export` (also requires `xalichat.admin.chatlog`). |
| `xalichat.admin.chatlog.import` | View exported logs with `/chatlog import` (also requires `xalichat.admin.chatlog`). |
| `xalichat.admin.alert.characters` | Receive alerts when `characters.mode` is `alert`. |

#### Broadcasts, Announcements, and Admin Tools

| Permission | Description |
|---|---|
| `xalichat.admin.broadcast` | Run `/xbroadcast`. |
| `xalichat.admin.broadcast.global` | Run `/xgbroadcast`. |
| `xalichat.admin.announce` | Run `/xannounce`. |
| `xalichat.admin.announce.global` | Run `/xgannounce`. |
| `xalichat.reload` | Run `/xalichat reload`. |
| `xalichat.spam` | Use `/xspam say` and `/xspam stop`. |

### Interactive Chat Permissions

| Permission | Description |
|---|---|
| `xalichat.interactive.item` | Expand `[item]`, `[i]`, and `[hand]`. |
| `xalichat.interactive.inventory` | Expand `[inv]` and `[inventory]`. |
| `xalichat.interactive.ender` | Expand `[ender]`, `[ec]`, and `[enderchest]`. |
| `xalichat.interactive.ping` | Expand `[ping]`. |
| *(custom per tag)* | The `permission` node set under `interactive-chat.custom.<key>` (`""` allows everyone). |

### Formatting Permissions

All seven prefixes share the core formatting sub-nodes below, except `.link` (which only applies to `global`, `message`, and `discord`):

| Prefix | Scope |
|---|---|
| `xalichat.format.global` | Public chat. |
| `xalichat.format.message` | Private messages (`/msg`, `/reply`). |
| `xalichat.format.discord` | Incoming DiscordSRV messages (checked on the **online** linked Minecraft player; offline linked players send plain text). |
| `xalichat.format.broadcast` | `/xbroadcast` and `/xgbroadcast`. |
| `xalichat.format.nickname` | Own nickname. |
| `xalichat.format.nickname.others` | Another player's nickname. |
| `xalichat.format.sign` | Sign lines. |

| Sub-Node | Allows |
|---|---|
| `<prefix>.color` | Legacy `&0`–`&f`, `&#RRGGBB`, and MiniMessage color tags. Also required for CMI gradients in broadcasts (`xalichat.format.broadcast.color`). |
| `<prefix>.gradient` | CMI gradients (`{#a0a>}...{#fff<}` — except broadcasts, which expand them to hex colors and check `.color` instead), `<gradient>`, `<rainbow>`, `<transition>`, `<pride>`. |
| `<prefix>.shadow` | MiniMessage `<shadow>` tags. |
| `<prefix>.decor.*` | All text styles. |
| `<prefix>.decor.<name>` | One specific style: `obfuscated`/`magic`/`k`, `bold`/`b`/`l`, `strikethrough`/`st`/`m`, `underline`/`u`/`n`, `italic`/`i`/`em`/`o`, `reset`/`r`. |
| `<prefix>.link` | Automatically turns plain `http://`, `https://`, and `www.` links into clickable URLs. Supported on `global`, `message`, and `discord` only (not `broadcast`, `nickname`, or `sign`). |
| `<prefix>.tag.<name>` | Exact-match permission for risky MiniMessage tags (listed below). |

#### Risky Tag Nodes (Exact Match Required)

Wildcards (`*`, `xalichat.*`, `<prefix>.*`, `<prefix>.tag.*`) **never** grant these tags. Grant each exact node on its own (operators hold them unless set to `false`):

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
| `xalichat.bypass.message.ignore` | Cannot be ignored; bypasses `/ignore`, `/msgtoggle` (`/silence messages`), and plugin private-message gates. |
| `xalichat.bypass.mute.players` | Public chat still reaches players with `/silence players`. |
| `xalichat.bypass.mute.broadcasts` | `/xbroadcast` and `/xgbroadcast` still reach players who turned on `/silence broadcasts` (announcement messages still respect `/silence broadcasts`). |
| `xalichat.bypass.characters` | Skips `characters` filtering in public chat and private messages. |

### Spy Priority Permissions

Command spy and social spy rank staff separately using whole numbers (`0`, `10`, `50`, and so on). If a player has multiple numbers, their highest number wins (no number means `0`, while operators and wildcards sit at the top). A staff member sees a command or private message only when their number for that spy is **at least as high** as every player involved.

| Permission | Effect |
|---|---|
| `xalichat.admin.spy.command.<n>` | Sets command spy priority to `<n>` (highest number wins). |
| `xalichat.admin.spy.social.<n>` | Sets social spy priority to `<n>` (highest number wins). |
| `xalichat.admin.spy.command.*` | Operator-level priority for command spy only. |
| `xalichat.admin.spy.social.*` | Operator-level priority for social spy only. |
| `xalichat.admin.spy.*` | Operator-level priority for both command spy and social spy. |

> [!WARNING]
> Numbered priority permissions only set rank — they do **not** grant `/commandspy` or `/socialspy`. Wildcards like `xalichat.admin.spy.*` or `xalichat.admin.spy.command.*` grant operator-level priority that outranks all numbered groups.

### Velocity, Plan Web, and XaliStaff Proxy Permissions

| Permission | Platform | Description |
|---|---|---|
| `xalichatv.reload` | Velocity | Run `/xalichatv reload`. |
| `xalichatv.greload` | Velocity | Run `/xalichatv greload`. |
| `xalichat.log` | Plan Web / Velocity (XaliStaff) | View `/xalichat` log console and Plan cards (chat + commands); search chat and command history in XaliStaff (requires `xalistaff.history`). |
| `xalichat.messages` | Plan Web / Velocity (XaliStaff) | View logged private messages in Plan's `/xalichat` page and XaliStaff history (requires `logging.messages.enable: true`). |

> [!IMPORTANT]
> Set `xalichat.log` and `xalichat.messages` inside **Plan's web permissions** for Plan's website, and on **Velocity** (`/lpv`) for XaliStaff history. They have separate names on purpose: in Plan, a shorter permission automatically unlocks longer permissions under it, so keeping `xalichat.log` and `xalichat.messages` separate prevents chat-log viewers from seeing private messages by mistake.
