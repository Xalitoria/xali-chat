# Channels and Formatting

XaliChat manages public chat, private messages, sign formatting, nicknames, interactive chat tokens, basic-character filtering, personal moderation (`/ignore`, `/silence`, `/msgtoggle`), and staff spying with optional XaliStaff channels.

> [!NOTE]
> XaliChat provides a single formatted public chat stream per server, private messages (`/msg` / `/reply`), and opt-in XaliStaff spy channels (`social-spy`, `command-spy`). It does not include player-switched chat rooms, `@mention` pings, or a word/phrase filter.

## Public Chat Formatting

Public chat renders from `chat-format` in `plugins/XaliChat/config.yml` (default `"<{player}> {message}"`).

**File:** `plugins/XaliChat/config.yml`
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

**File:** `plugins/XaliChat/config.yml`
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

When **DiscordSRV-Ascension (3.0)** is installed, formatting tags are stripped on outgoing Discord messages and interactive tokens render as Minecraft PNG embeds (`discord.interactive-embeds: true`):

| Token | Rendered in Discord | Interactive Controls |
|---|---|---|
| `[item]` | Item icon (2D textures, 3D Blockbench/vanilla models, dye/potion/trim tinting, enchantment glint) and tooltip PNG (custom `tooltip_style`, lore, durability, Nexo glyphs, shulker/bundle grids). | Books add a **Read Book** button with **Previous** / **Next** pages; shulker boxes and bundles add a slot-picker dropdown. |
| `[inv]` | Full player inventory GUI (armor, offhand, XP level, 3x9 storage, hotbar). | Slot-picker dropdown for ephemeral item tooltips. |
| `[ender]` | Full ender chest GUI. | Slot-picker dropdown for ephemeral item tooltips. |

- **Assets and resource packs**: With `discord.download-assets: true`, vanilla textures, models, bitmap fonts, and English translations cache in `plugins/XaliChat/assets/<version>-client.jar`. If `discord.resource-pack` is empty, XaliChat reads **Nexo**'s live in-memory pack (reloading on pack rebuilds) or auto-detects Nexo/Oraxen/ItemsAdder pack zips. Headless Linux servers fall back to a built-in bitmap font renderer.
- **Discord -> Game**: Formatting follows the linked player's `xalichat.format.discord.*` permissions (unlinked users get plain text), and players with `/silence players` are skipped.

## Limiting Characters

`characters` restricts player-typed text to basic printable ASCII (`U+0020`–`U+007E`) plus any extra characters in `characters.allow`. Emoji, accents, non-Latin scripts, tabs, line breaks, and `§` fall outside basic ASCII.

**File:** `plugins/XaliChat/config.yml`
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

| Command | Aliases | Purpose |
|---|---|---|
| `/msg <target> <message>` | `/xmessage`, `/message`, `/pm`, `/tell`, `/t`, `/whisper`, `/w` | Send a local or cross-server PM (exact name or unique prefix). Messaging `console` / `server` requires `xalichat.message.console` / `.server`. |
| `/reply <message>` | `/xreply`, `/r` | Reply to your last PM partner on any server (resets on disconnect). |
| `/ignore <player>` | `/xignore` | Toggle hiding a player's public chat and blocking their PMs. |
| `/silence <players\|broadcasts\|messages>` | `/xsilence` | Persist personal mute preferences in the database (cached on join). |
| `/msgtoggle` | `/xmsgtoggle`, `/pmtoggle`, `/togglemsg`, `/togglepm` | Shortcut for `/silence messages`. |

- **Vanish awareness**: Vanished players (SuperVanish / PremiumVanish) unseen by the sender appear offline locally and across Velocity.
- **`PrivateMessageGate`**: Consulted before every local or relayed PM (e.g., XaliFriends' friends-only gate).
- **Bypass permissions**: `xalichat.bypass.message.ignore` bypasses `/ignore`, `/msgtoggle`, and `PrivateMessageGate`; `xalichat.bypass.mute.players` and `xalichat.bypass.mute.broadcasts` bypass `/silence players` and `/silence broadcasts`.

## Nicknames

```text
/nickname &dAlex          # Set your own nickname
/nickname reset           # Clear your nickname (or /nickname off)
/nickname Steve &bStevie  # Set another player's nickname (supports offline players & UUIDs)
```

- **Backend priority**: Delegates to **EssentialsX** when enabled, else **CMI** when enabled, else XaliChat's `nickname` table (`plugins/XaliChat/nicknames.db` when `nickname.remote: false`, or shared MariaDB/MySQL when `nickname.remote: true`).
- **Validation**: Spaces are rejected; formatting follows `xalichat.format.nickname.*` (or `.others.*`); visible length must not exceed `nickname.max-length` (up to `64`); `nickname.unique: true` blocks collisions with existing nicknames or real usernames.

## Spying and XaliStaff Channels

- **`/commandspy`** (`xalichat.admin.spy.command`) and **`/socialspy`** (`xalichat.admin.spy.social`) toggle live spying on the current server (resets on server switch).
- **Independent priorities**: Rank staff separately via `xalichat.admin.spy.command.<n>` and `xalichat.admin.spy.social.<n>` (default `0`; ops and wildcards have maximum priority). A viewer sees an event only when their priority for **that spy** is `>=` every participant's priority. Database rows store the same priority for XaliStaff log history.

```text
# Example LuckPerms spy hierarchy (helper < mod < admin)
/lp group helper permission set xalichat.admin.spy.social true
/lp group helper permission set xalichat.admin.spy.social.10 true
/lp group mod    permission set xalichat.admin.spy.social.20 true
/lp group mod    permission set xalichat.admin.spy.command true
/lp group mod    permission set xalichat.admin.spy.command.20 true
/lp group admin  permission set xalichat.admin.spy.social.30 true
/lp group admin  permission set xalichat.admin.spy.command.30 true
```

- **XaliStaff client mod**: When XaliStaff is present on Paper, toggling `/commandspy` or `/socialspy` activates dedicated `command-spy` / `social-spy` tabs (named in `language/<language>.yml`). Without the mod, spy lines render in normal chat.
