# Channels and Formatting

This page covers XaliChat's four message streams — public server chat, private messages (PMs), broadcasts, and announcements — along with signs, nicknames, interactive item tags, character filtering, personal moderation, and staff spying.

> [!NOTE]
> XaliChat does **not** have player-switched chat rooms (like `/ch trade`), `@mention` pings, or a word filter. Every server gets one formatted public chat stream, plus private messages (`/msg`, `/reply`), broadcasts, announcements, and optional XaliStaff spy channels (`social-spy` and `command-spy`).

## Public Chat Formatting

Public chat uses the `chat-format` setting in `plugins/XaliChat/config.yml` (default `"<{player}> {message}"`).

**File:** `plugins/XaliChat/config.yml`
```yaml
# Show Vault rank prefix, player name, suffix, and message
chat-format: "{vault_prefix}{player}{vault_suffix}&7: &f{message}"
```

**What players see when `[VIP] Steve` types `Hello &aeveryone!`:**

```text
[VIP] Steve: Hello everyone!
```

When a player sends a public chat message, XaliChat processes it in this order:

1. Saves the raw message to the chat log first, so blocked or hidden messages are still recorded.
2. Runs the [character filter](#limiting-characters) on the text the player typed (ignoring custom icons added by plugins).
3. Expands `{vault_prefix}`, `{vault_suffix}`, `{vault_group}`, PlaceholderAPI placeholders, and Nexo icons **only in your config template** before inserting `{message}`. Players can never trigger `%placeholder%` tags themselves.
4. Strips any color codes or formatting tags the player does not have permission to use.
5. Turns plain web links into clickable links (if the sender has `xalichat.format.global.link`) and expands enabled interactive chat tags.
6. Builds one shared message for everyone — or builds a custom copy per viewer if `chat-format` uses relational placeholders (`%rel_...%`, which change depending on who is reading, like ally vs. enemy colors).
7. Hides the message from viewers who ignored the sender or enabled `/silence players` (unless the sender has a bypass permission).

## Formatting Syntax

Public chat, private messages, broadcasts, announcements, nicknames, and signs accept four formatting styles:

| Style | Example | Permission (under `<prefix>`) |
|---|---|---|
| Legacy `&` codes | `&aHello &lworld` | `<prefix>.color`, `<prefix>.decor.<name>` |
| Hex colors | `&#55ff55Hello` | `<prefix>.color` |
| CMI gradients | `{#a0a>}XaliChat{#fff<}` *(color-fade shorthand from CMI)* | `<prefix>.gradient` |
| MiniMessage tags | `<gradient:#a0a:#fff>XaliChat</gradient>`, `<rainbow>Hi</rainbow>` | `<prefix>.color`, `<prefix>.gradient`, `<prefix>.decor.<name>` |

> [!NOTE]
> Broadcasts (`/xbroadcast`, `/xgbroadcast`) and announcements **do** support `{#a0a>}...{#fff<}` CMI gradients alongside MiniMessage gradients (`<gradient:#a0a:#fff>...</gradient>`). Because broadcasts expand CMI gradients into hex color tags before checking permissions, broadcast senders need `xalichat.format.broadcast.color` (not `.gradient`) for CMI gradients to show. Announcements run without a sender permission check.

### Permission-Based Stripping and Tag Protection

Each area has its own permission prefix (see [Commands and Permissions](Commands-and-Permissions#formatting-permissions)):

| Context | Prefix |
|---|---|
| Public chat | `xalichat.format.global` |
| Private messages (`/msg`, `/reply`) | `xalichat.format.message` |
| Incoming DiscordSRV messages | `xalichat.format.discord` |
| Broadcasts (`/xbroadcast`, `/xgbroadcast`) | `xalichat.format.broadcast` |
| Own nickname | `xalichat.format.nickname` |
| Others' nicknames | `xalichat.format.nickname.others` |
| Sign lines | `xalichat.format.sign` |

XaliChat removes disallowed codes and tags repeatedly until nothing disallowed remains, then escapes any unclosed tags. This stops split-tag tricks like `<cl<red>ick:run_command:...>` from turning into a working click tag after `<red>` is removed.

### Clickable Links (`<prefix>.link`)

Granting `<prefix>.link` (for example `xalichat.format.global.link`, `xalichat.format.message.link`, or `xalichat.format.discord.link`) makes plain `http://`, `https://`, and `www.` links clickable:

- Trailing punctuation (`.`, `,`, `!`, or an extra `)`) stays outside the link.
- Other link types are ignored.
- Text that already has a click action is left untouched.
- In private messages, clickable links depend on the **sender's** `xalichat.format.message.link` permission for both people (even across Velocity). Console logs and SocialSpy copies stay plain text.
- This is separate from raw `<click>` tags (`<prefix>.tag.click`) and is off by default.

### Risky Tags (No Wildcards)

Interactive and special MiniMessage tags (`click`, `hover`, `insert`, `key`, `score`, `nbt`/`data`, `selector`/`sel`, `head`, `sprite`, `font`, `newline`, and translation tags like `lang`/`tr`/`translate`) are always stripped by default. Only operators (without a `false` override) or players with the **exact** `<prefix>.tag.<name>` permission can use them. Wildcards (`*`, `xalichat.*`, `xalichat.format.*`, `<prefix>.*`, `<prefix>.tag.*`) never grant these tags.

### Packet Colors (`protocolor`)

When `protocolor: true` (default) and **PacketEvents** (preferred) or **ProtocolLib** is installed, XaliChat formats color codes on tab lists, scoreboards, boss bars, titles, item names and lore, and entity names. Existing click events stay untouched. Set `protocolor: false` and run `/xalichat reload` to turn it off without removing PacketEvents or ProtocolLib.

## Interactive Chat

Players can type special tags in public chat — and in `/msg` and `/reply` when `interactive-chat.private-messages: true` — to display items, inventories, ping, or custom placeholders.

**File:** `plugins/XaliChat/config.yml`
```yaml
interactive-chat:
  enable: true                                   # Master switch for interactive tags
  private-messages: true                         # Also expand tags inside /msg and /reply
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
    replacement: "&b&n[Inventory]"               # Clickable text shown in chat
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
      permission: "xalichat.interactive.custom.coords"
```

| Tag Type | Default Words | Default Output | Permission |
|---|---|---|---|
| `item` | `[item]`, `[i]`, `[hand]` | Held item name with full hover tooltip | `xalichat.interactive.item` |
| `inventory` | `[inv]`, `[inventory]` | `&b&n[Inventory]` (clicks run `/xview <id>`) | `xalichat.interactive.inventory` |
| `ender-chest` | `[ender]`, `[ec]`, `[enderchest]` | `&b&n[Ender Chest]` (clicks run `/xview <id>`) | `xalichat.interactive.ender` |
| `ping` | `[ping]` | `[<ms>ms]` | `xalichat.interactive.ping` |
| `custom.<key>` | Your word list | Your `replacement` template | Your `permission` (`""` = everyone) |

**What players see when Steve types `Trading [item] at [coords] ([ping])`:**

```text
[VIP] Steve: Trading [Netherite Pickaxe] at [142, 64, -88] ([22ms])
```

### Inventory Previews (`/xview`) and Private Messages

- **Read-only `/xview <id>` snapshots**: Clicking `[Inventory]` or `[Ender Chest]` opens a frozen, read-only copy (a snapshot) of the player's items. Players cannot take, move, or drop items inside it. Snapshots expire after **15 minutes**, after **200** newer snapshots are created, or when the server restarts.
- **Same-server private messages (PMs)**: All enabled tags (`item`, `inventory`, `ender-chest`, `ping`, and `custom`) expand inside `/msg` and `/reply`. However, **PM `/xview` snapshots can only be opened by the sender and recipient** — SocialSpy staff see the chat line, not the inventory snapshot.
- **Cross-server private messages**: `item` (with its full hover tooltip), `ping`, and `custom` tags expand on the sender's server and display normally on the recipient's server. `inventory` and `ender-chest` stay as plain text across servers because `/xview` snapshots only exist on the sender's server.
- **`replacement` templates**: Support `&` codes, `&#RRGGBB`, CMI gradients, MiniMessage (`<hover>`, `<click>`), `{player}`, `{placeholder}`, `{vault_prefix}`, `{vault_suffix}`, `{vault_group}`, Nexo tags, and PlaceholderAPI placeholders resolved for the sender.
- **Matching order**: Longer tags match first. If two enabled tags share the same word, built-in tags (`item` > `inventory` > `ender-chest` > `ping`) beat `custom` tags, and XaliChat logs a warning on reload.

### DiscordSRV-Ascension Integration

With **DiscordSRV-Ascension (3.0)** installed, formatting codes are cleaned up for Discord and interactive tags appear as rendered Minecraft PNG images (`discord.interactive-embeds: true`):

| Tag | Shown in Discord | Interactive Controls |
|---|---|---|
| `[item]` | Item icon (2D/3D textures, armor trims, dyes, and glint) plus a tooltip image (custom styles, lore, durability, Nexo icons, and shulker/bundle grids). | Books add a **Read Book** button with **Previous** and **Next** page controls. Shulker boxes and bundles add a Discord dropdown menu so readers can pick a slot to inspect its item. |
| `[inv]` | Full inventory screen (armor, offhand, XP level, storage, hotbar). | Dropdown menu where readers can pick any slot to see a private item tooltip. |
| `[ender]` | Full ender chest screen. | Dropdown menu where readers can pick any slot to see a private item tooltip. |

- **Textures and resource packs**: With `discord.download-assets: true`, XaliChat caches vanilla textures, models, fonts, and item names in `plugins/XaliChat/assets/<version>-client.jar`. If `discord.resource-pack` is empty, it reads **Nexo**'s live pack (updating when Nexo reloads) or auto-detects Nexo, Oraxen, or ItemsAdder zip files.
- **Discord to game**: Formatting uses the linked online Minecraft player's `xalichat.format.discord.*` permissions (unlinked **and offline** linked Discord users send plain text). Players who enabled `/silence players` do not see Discord chat.

## Limiting Characters

The `characters` setting limits player-typed chat to standard printable English keyboard characters — letters, numbers, spaces, and basic symbols (Unicode range `U+0020`–`U+007E`) — plus any extra letters listed in `characters.allow`. Emoji, accents, non-Latin scripts, line breaks, and `§` count as disallowed unless added to `allow`.

**File:** `plugins/XaliChat/config.yml`
```yaml
characters:
  mode: "strip"      # allow | alert | strip | block
  messages: true     # Also filter /msg and /reply
  allow: "éñü"       # Extra characters players are allowed to type
```

| Mode | What Happens |
|---|---|
| `allow` | Filter is off (default). |
| `alert` | Message sends normally; console and staff with `xalichat.admin.alert.characters` get an alert showing the player and disallowed characters (never the full message). |
| `strip` | Removes disallowed characters while keeping colors intact and warns the sender. Cancels the message if nothing is left. |
| `block` | Cancels the message and tells the sender which characters were blocked. |

Who is exempt:
- **Operators** and players with `xalichat.bypass.characters`.
- **Console**.
- **Plugin icons**: Only text typed by the player is checked, so custom server font icons from Nexo, ItemsAdder, or emoji plugins always work.

## Private Messaging and Personal Moderation

| Command | Aliases | Purpose |
|---|---|---|
| `/msg <target> <message>` | `/xmessage`, `/message`, `/pm`, `/tell`, `/t`, `/whisper`, `/w` | Send a local or cross-server private message. You can type a full name or just the start of a name: on one server, the first matching name wins; across a Velocity network, the shortest matching name wins. Messaging `console` or `server` needs `xalichat.message.console` or `xalichat.message.server`. |
| `/reply <message>` | `/xreply`, `/r` | Reply to the last person you exchanged private messages with on any server (clears when you leave the server). |
| `/ignore <player>` | `/xignore` | Hide a player's public chat and block their private messages. |
| `/silence <players\|broadcasts\|messages>` | `/xsilence` | Save personal mute settings in the database. |
| `/msgtoggle` | `/xmsgtoggle`, `/pmtoggle`, `/togglemsg`, `/togglepm` | Quick toggle for `/silence messages`. |

- **Vanish support**: Vanished players (SuperVanish or PremiumVanish) look offline to anyone who cannot see them — both locally and across Velocity.
- **Friends-only and plugin gates**: Addon plugins like [XaliFriends](https://wiki.xalitoria.com/xali-friends/) can block private messages (for example, allowing messages from friends only).
- **Bypass permissions**: `xalichat.bypass.message.ignore` bypasses `/ignore`, `/msgtoggle`, and plugin message gates. `xalichat.bypass.mute.players` bypasses `/silence players`, and `xalichat.bypass.mute.broadcasts` bypasses `/silence broadcasts` for broadcasts (not announcements).

## Nicknames

Players and staff can set or clear nicknames with `/nickname`:

| Command | What It Does |
|---|---|
| `/nickname &dAlex` | Set your own nickname. |
| `/nickname reset` | Clear your nickname (`/nickname off` works too). |
| `/nickname Steve &bStevie` | Set another player's nickname (works for offline players and UUIDs). |

- **Where nicknames are stored**:
  - If **EssentialsX** is installed, XaliChat hands `/nickname` off to EssentialsX.
  - If EssentialsX is absent and **CMI** is installed, it hands `/nickname` off to CMI.
  - Otherwise, XaliChat stores nicknames itself: inside your main `plugins/XaliChat/xalichat.db` when `database.type` is `sqlite`, inside a separate `plugins/XaliChat/nicknames.db` when using MariaDB/MySQL with `nickname.remote: false`, or inside the shared MariaDB/MySQL database when `nickname.remote: true`.
- **Checks**: Spaces are blocked. Colors follow `xalichat.format.nickname.*` (or `.others.*`). Visible length cannot pass `nickname.max-length` (up to `64`). When `nickname.unique: true`, players cannot copy another player's nickname or real username.

## Spying and XaliStaff Tabs

- **`/commandspy`** (`xalichat.admin.spy.command`) and **`/socialspy`** (`xalichat.admin.spy.social`) toggle live spying on your current server (resets when you switch servers).
- **Separate priority levels**: Rank staff separately using `xalichat.admin.spy.command.<n>` and `xalichat.admin.spy.social.<n>` (default `0`; operators and wildcards have the highest priority). A staff member only sees a command or private message when their number for **that spy** is at least as high as every participant's number. Database logs save the same priority for XaliStaff history search.

Example LuckPerms spy setup (`mod` = priority `10`, `admin` = priority `50`, assuming both groups already exist):

```text
/lp group mod permission set xalichat.admin.spy.command true
/lp group mod permission set xalichat.admin.spy.command.10 true
/lp group mod permission set xalichat.admin.spy.social true
/lp group mod permission set xalichat.admin.spy.social.10 true
/lp group admin permission set xalichat.admin.spy.command true
/lp group admin permission set xalichat.admin.spy.command.50 true
/lp group admin permission set xalichat.admin.spy.social true
/lp group admin permission set xalichat.admin.spy.social.50 true
```

- **XaliStaff client mod**: When XaliStaff is installed on Paper, XaliChat sends live spy output to XaliStaff's `command-spy` and `social-spy` channels (requiring `xalistaff.channel.command-spy` and `xalistaff.channel.social-spy`). XaliStaff's client mod groups those channels into dedicated tabs named in `language/<language>.yml`. Without the mod, spy lines appear in normal chat.
