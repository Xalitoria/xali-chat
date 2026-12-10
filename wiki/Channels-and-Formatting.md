# Channels and Formatting

XaliChat manages public chat, private messages, sign formatting, nicknames, interactive chat tokens, basic-character filtering, personal moderation (`/ignore`, `/silence`, `/msgtoggle`), and staff spying with optional XaliStaff channels.

> [!NOTE]
> XaliChat provides a single formatted public chat stream per server, private messages (`/msg` / `/reply`), and opt-in XaliStaff spy channels (`social-spy`, `command-spy`). It does not include player-switched chat rooms, `@mention` pings, or a word/phrase filter.

## Public Chat Formatting

Public chat renders from `chat-format` in `plugins/XaliChat/config.yml` (default `"<{player}> {message}"`).

**File** `plugins/XaliChat/config.yml`

```yaml
chat-format: "{vault_prefix}{player}{vault_suffix}&7: &f{message}"
```

Processing order on `AsyncChatEvent`:
1. The raw message is queued to the chat log first, so blocked, stripped, or hidden messages are still recorded.
2. The [basic character limit](#limiting-characters) checks `event.originalMessage()` (player-typed text only, ignoring plugin-supplied glyphs).
3. `{vault_prefix}`, `{vault_suffix}`, `{vault_group}`, PlaceholderAPI placeholders, and Nexo `<glyph:...>` / `<shift:...>` tags expand **only on the template** before `{message}` is inserted. Player-typed `%placeholder%` text is never evaluated.
4. Formatting codes and tags are stripped based on the sender's `xalichat.format.global.*` permissions.
5. Plain-text URLs become clickable if the sender holds `xalichat.format.global.link`, and enabled interactive tokens expand in a single pass.
6. If `chat-format` contains relational PlaceholderAPI placeholders (`%rel_...%`), rendering runs per viewer; otherwise one shared component is built.
7. Viewers who ignored the sender or enabled `/silence players` are excluded unless the sender holds the corresponding bypass permission.

## Formatting Syntax

Public chat, private messages, nicknames, and signs accept four formatting styles:

| Style | Example | Permission (under `<prefix>`) |
|---|---|---|
| Legacy `&` codes | `&aHello &lworld` | `<prefix>.color`, `<prefix>.decor.<name>` |
| Hex colors | `&#55ff55Hello` | `<prefix>.color` |
| CMI gradients | `{#a0a>}XaliChat{#fff<}` | `<prefix>.gradient` |
| MiniMessage tags | `<gradient:#a0a:#fff>XaliChat</gradient>`, `<rainbow>Hi</rainbow>` | `<prefix>.color`, `<prefix>.gradient`, `<prefix>.decor.<name>` |

> [!NOTE]
> Broadcasts (`/xbroadcast`, `/xgbroadcast`) and announcements use XaliChat's `Colorizer` parser, which does not parse `{#a0a>}` CMI gradients. Use `<gradient:#a0a:#fff>...</gradient>` in broadcasts and announcements.

### Permission-Gated Stripping and Tag-Splitting Protection

Each context uses its own permission prefix (see [Commands and Permissions](Commands-and-Permissions#formatting-permissions)):

| Context | Prefix |
|---|---|
| Public chat | `xalichat.format.global` |
| Private messages (`/msg`, `/reply`) | `xalichat.format.message` |
| Incoming DiscordSRV messages | `xalichat.format.discord` |
| Broadcasts (`/xbroadcast`, `/xgbroadcast`) | `xalichat.format.broadcast` |
| Own nickname | `xalichat.format.nickname` |
| Others' nicknames | `xalichat.format.nickname.others` |
| Sign lines | `xalichat.format.sign` |

Unauthorized codes and tags are stripped repeatedly (up to 32 passes) until the text stabilizes, and unclosed tags are escaped. This blocks split-tag attacks such as `<cl<red>ick:run_command:...>` from forming a working tag after `<red>` is removed.

### Clickable URLs (`<prefix>.link`)

Granting `<prefix>.link` (for example `xalichat.format.global.link`, `xalichat.format.message.link`, or `xalichat.format.discord.link`) converts plain-text `http://`, `https://`, and bare `www.` URLs into clickable `open_url` components:
- Trailing punctuation (`.`, `,`, `!`, or an unmatched `)`) stays outside the link.
- Other URI schemes are ignored.
- Components that already have a click event are left untouched.
- In private messages, link conversion follows the **sender's** `xalichat.format.message.link` permission for both sender and recipient (including across Velocity); console logs and SocialSpy copies remain plain text.
- Separate from `<prefix>.tag.click` (raw `<click>` tags). Not granted by default.

### Risky Tags (No Wildcards)

Interactive and structural MiniMessage tags (`click`, `hover`, `insert`, `key`, `score`, `nbt`/`data`, `selector`/`sel`, `head`, `sprite`, `font`, `newline`, `lang`/`tr`/`translate`/`lang_or`/`tr_or`/`translate_or`) are stripped under every prefix unless the player is an operator (without an explicit `false` override) or holds the **exact** `<prefix>.tag.<name>` node. Wildcards (`*`, `xalichat.*`, `xalichat.format.*`, `<prefix>.*`, `<prefix>.tag.*`) never grant risky tags.

### Packet-Level Formatting (`protocolor`)

When `protocolor: true` (default) and **PacketEvents** (preferred) or **ProtocolLib** is installed, outgoing packets are formatted for tab lists, scoreboards, boss bars, titles, item names/lore, and entity display names (plus chat-signing diagnostics when `debug: true`). Existing click-event values are preserved verbatim. Set `protocolor: false` and run `/xalichat reload` to disable without removing the packet plugin.

## Interactive Chat

Configured tokens in public chat — and in `/msg` and `/reply` when `interactive-chat.private-messages: true` — expand in one longest-match-first pass.

**File** `plugins/XaliChat/config.yml`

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

| Token Type | Default Placeholders | Default Display | Permission |
|---|---|---|---|
| `item` | `[item]`, `[i]`, `[hand]` | Main-hand item display name + hover tooltip | `xalichat.interactive.item` |
| `inventory` | `[inv]`, `[inventory]` | `&b&n[Inventory]` (clicks run `/xview <id>`) | `xalichat.interactive.inventory` |
| `ender-chest` | `[ender]`, `[ec]`, `[enderchest]` | `&b&n[Ender Chest]` (clicks run `/xview <id>`) | `xalichat.interactive.ender` |
| `ping` | `[ping]` | `[<ms>ms]` | `xalichat.interactive.ping` |
| `custom.<key>` | Configured list | Configured `replacement` template | Configured `permission` (`""` = everyone) |

### Snapshot Viewing (`/xview`) and Private Messages

- **`/xview <id>`**: Clicking `[Inventory]` or `[Ender Chest]` opens a read-only snapshot taken on the player's owning region thread. Up to **200** recent snapshots stay in memory; older IDs return `commands.interactive.expired`. All clicks, drags, creative grabs, and item moves are canceled and resynchronized.
- **Same-server PMs**: All enabled tokens (`item`, `inventory`, `ender-chest`, `ping`, `custom`) expand for sender, recipient, and SocialSpy staff.
- **Cross-server PMs**: `item` (with full hover tooltip), `ping`, and `custom` expand on the sender's server and travel in a `WHISPER_RICH` frame. `inventory` and `ender-chest` stay literal because `/xview` snapshots exist only on the sender's server.
- **`replacement` templates**: Support `&` codes, `&#RRGGBB`, CMI gradients, MiniMessage (`<hover>`, `<click>`), `{player}`, `{placeholder}`, Nexo tags, and PlaceholderAPI placeholders resolved for the sender.
- **Precedence**: Longer literals win first. When two enabled entries share a literal, built-in tokens (`item` > `inventory` > `ender-chest` > `ping`) beat `custom` entries, and a warning is logged on reload.

### DiscordSRV-Ascension Integration

When **DiscordSRV-Ascension (3.0)** is installed:
- **Game -> Discord**: Formatting tags are stripped and interactive tokens become plain-text labels. With `discord.interactive-embeds: true`, XaliChat attaches rendered Minecraft PNG embeds to the Discord message:
  - **`[item]`**: Renders the item icon (2D layered textures, 3D Blockbench/vanilla `elements` models with GUI lighting and Z-buffering, `composite`/`select`/`condition`/`range_dispatch` models, legacy `overrides`, dye/potion/firework/custom-model-data tinting, enchantment glint) and a tooltip PNG (custom `tooltip_style` frames, enchantments, armor trims, potion effects, lore, durability, Nexo bitmap glyphs, and shulker box/bundle grids). Books add a **Read Book** button with ephemeral **Previous**/**Next** pagination; shulker boxes and bundles add a slot-picker dropdown.
  - **`[inv]`**: Renders the player inventory GUI (armor, offhand, XP level, 3x9 storage, hotbar) with a slot-picker dropdown for ephemeral item tooltips.
  - **`[ender]`**: Renders the ender chest GUI with a slot-picker dropdown.
- **Assets and resource packs**: With `discord.download-assets: true`, vanilla textures, models, bitmap/space fonts, and English translations cache in `plugins/XaliChat/assets/<version>-client.jar`. If `discord.resource-pack` is empty and **Nexo** is installed, XaliChat reads Nexo's live in-memory `ResourcePack` (including obfuscated ZIPs) and reloads on `NexoPackFinishedEvent` and `NexoItemsLoadedEvent`. Otherwise it auto-detects `Nexo`, `Oraxen`, or `ItemsAdder` pack zips. A bitmap fallback renderer supports headless Linux servers without system fonts or `fontconfig`.
- **Discord -> Game**: Formatting is filtered by the linked player's `xalichat.format.discord.*` permissions (unlinked Discord users get no formatting), and players with `/silence players` are skipped.

## Limiting Characters

`characters` restricts player-typed text to basic printable ASCII (`U+0020`–`U+007E`) plus any extra characters in `characters.allow`. Emoji, accents, non-Latin scripts, tabs, line breaks, and `§` fall outside basic ASCII.

**File** `plugins/XaliChat/config.yml`

```yaml
characters:
  mode: "strip"
  messages: true
  allow: "éñü"
```

| Mode | Behavior |
|---|---|
| `allow` | Disabled (default). |
| `alert` | Delivers unchanged; alerts console and players with `xalichat.admin.alert.characters` with the player name and disallowed characters (never the message text). |
| `strip` | Removes disallowed characters while preserving colors and events; warns sender. Cancels if nothing remains. |
| `block` | Cancels message and reports disallowed characters to the sender. |

Exemptions:
- **Operators** and players with `xalichat.bypass.characters`.
- **Console**.
- **Plugin-supplied characters**: Checked against `originalMessage`; Unicode private-use glyphs (Nexo, ItemsAdder, emoji plugins) are always allowed.

## Private Messaging and Personal Moderation

- **`/msg <target> <message>`** (aliases `/xmessage`, `/message`, `/pm`, `/tell`, `/t`, `/whisper`, `/w`): Sends a private message locally or across Velocity (exact name or unique prefix). Messaging `console` or `server` requires `xalichat.message.console` or `xalichat.message.server`.
- **`/reply <message>`** (aliases `/xreply`, `/r`): Replies to the last player exchanged with on any server. Resets on disconnect.
- **Vanish awareness**: Vanished players (SuperVanish / PremiumVanish) unseen by the sender appear offline locally and across Velocity.
- **`PrivateMessageGate`**: Consulted before every local or proxy-relayed PM (for example, XaliFriends' friends-only gate). Senders with `xalichat.bypass.message.ignore` skip gates, ignore lists, and `/msgtoggle`.
- **`/ignore <player>`**: Toggles hiding a player's public chat and blocking their PMs. Players with `xalichat.bypass.message.ignore` cannot be ignored and still reach players who ignored them earlier.
- **`/silence <players|broadcasts|messages>`**: Personal settings saved in the database and cached on join:
  - `players`: Hides public chat from other players (bypassed by `xalichat.bypass.mute.players`).
  - `broadcasts`: Hides `/broadcast`, `/gbroadcast`, and announcements (bypassed by `xalichat.bypass.mute.broadcasts`).
  - `messages`: Blocks incoming private messages (bypassed by `xalichat.bypass.message.ignore`).
- **`/msgtoggle`** (aliases `/xmsgtoggle`, `/pmtoggle`, `/togglemsg`, `/togglepm`): Shortcut for `/silence messages`.

## Nicknames

`/nickname <nickname|reset|off>` (and `/nickname <player|uuid> <nickname|reset|off>` for others, including offline players) sets or clears nicknames:
- **Backend**: Delegates to **EssentialsX** (`§` legacy hex) when enabled, else **CMI** (`&`/`&#rrggbb`) when enabled, else XaliChat's `nickname` table (`plugins/XaliChat/nicknames.db` when `nickname.remote: false`, or shared MariaDB/MySQL when `nickname.remote: true`).
- **Validation**: Spaces are rejected; formatting is stripped via `xalichat.format.nickname.*` (or `.others.*`); visible length is checked against `nickname.max-length` (up to `64`); `nickname.unique: true` rejects collisions with existing nicknames or real usernames.

## Spying and XaliStaff Channels

- **`/commandspy`** (`xalichat.admin.spy.command`) and **`/socialspy`** (`xalichat.admin.spy.social`) toggle live visibility of other players' commands and PMs on the current server. Toggles reset on server switch.
- **Independent spy priorities**: Each spy ranks players separately via `xalichat.admin.spy.command.<n>` and `xalichat.admin.spy.social.<n>` (default `0`; operators and wildcards have maximum priority). A staff member sees a line only when their priority for **that spy** is greater than or equal to every participant's priority (command sender, or both PM sender and receiver). Example: with helper `10`, moderator `20`, and admin `30`, moderators see players (`0`), helpers (`10`), and moderators (`20`), but not admins (`30`). Database rows store the same priority so XaliStaff log history enforces identical rules.
- **XaliStaff client mod**: When XaliStaff is installed on Paper, XaliChat registers opt-in `command-spy` and `social-spy` tabs (named by `staff.command-spy` and `staff.social-spy` in `language/<language>.yml`). Toggling `/commandspy` or `/socialspy` activates that tab and routes live spy lines (and the player's own PMs while social spy is active) into it. Without XaliStaff or the mod, lines render in normal chat.
