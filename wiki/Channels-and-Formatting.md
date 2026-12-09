# Channels and Formatting

XaliChat handles public server chat, private messaging, sign formatting, nicknames, interactive chat tokens, basic-character filtering, personal moderation (`/ignore`, `/silence`, `/msgtoggle`), and staff spying with optional XaliStaff channel routing.

> [!NOTE]
> XaliChat provides a single formatted global chat stream per server, private messages (`/msg` / `/reply`), and opt-in XaliStaff staff channels (`social-spy` and `command-spy`). It does not include player-switched chat rooms, `@mention` ping systems, or a word/phrase filter.

## Public Chat Formatting

Public chat is rendered from `chat-format` in `plugins/XaliChat/config.yml` (default `"<{player}> {message}"`).

**File** `plugins/XaliChat/config.yml`

```yaml
chat-format: "{vault_prefix}{player}{vault_suffix}&7: &f{message}"
```

When a player chats (`AsyncChatEvent`):
1. The raw typed message is queued to the chat log first, so messages later blocked, stripped, or hidden from individual viewers are still recorded.
2. The [basic character limit](#limiting-characters) runs against `event.originalMessage()` (what the player actually typed, ignoring glyphs added by other plugins).
3. `{vault_prefix}`, `{vault_suffix}`, `{vault_group}`, PlaceholderAPI placeholders, and Nexo `<glyph:...>` / `<shift:...>` tags are expanded **only on the template** before `{message}` is inserted, so player-typed `%placeholder%` text is never evaluated.
4. Player formatting is stripped according to the sender's `xalichat.format.global.*` permissions.
5. Plain-text URLs become clickable if the sender holds `xalichat.format.global.link`, and configured interactive tokens expand in a single pass.
6. If `chat-format` contains relational PlaceholderAPI placeholders (`%rel_...%`), the component renders per viewer; otherwise one shared component is built for all viewers.
7. Viewers who ignore the sender or have muted global chat (`/silence players`) are removed unless the sender holds the corresponding bypass permission.

## Formatting Syntax

Player chat, private messages, nicknames, and signs accept:
- **Legacy `&` codes** (`&a`, `&l`, `&r`, etc.)
- **Hex colors** (`&#RRGGBB`)
- **CMI gradients** (`{#a0a>}text{#fff<}`)
- **MiniMessage tags** (`<red>`, `<gradient:#a0a:#fff>`, `<rainbow>`, `<bold>`, `<hover:...>`, `<click:...>`, etc.)

> [!NOTE]
> Broadcasts (`/xbroadcast`, `/xgbroadcast`) and announcements use XaliChat's dedicated `Colorizer` parser rather than the shared CMI-gradient preprocessor. Use MiniMessage `<gradient:#a0a:#fff>...</gradient>` instead of `{#a0a>}` in broadcasts and announcements.

### Permission-Gated Stripping & Tag-Splitting Protection

Each formatting context uses its own permission prefix (see [Commands and Permissions](Commands-and-Permissions#formatting-permissions)):

| Context | Prefix |
|---|---|
| Public chat | `xalichat.format.global` |
| Private messages (`/msg`, `/reply`) | `xalichat.format.message` |
| Incoming DiscordSRV messages | `xalichat.format.discord` |
| Broadcasts (`/xbroadcast`, `/xgbroadcast`) | `xalichat.format.broadcast` |
| Own nickname | `xalichat.format.nickname` |
| Others' nicknames | `xalichat.format.nickname.others` |
| Sign lines | `xalichat.format.sign` |

Unauthorized codes and tags are stripped **repeatedly** (up to 32 passes) until the text stabilizes, then any unclosed tags are escaped. This prevents split-tag attacks such as `<cl<red>ick:run_command:...>` from reconstructing a working tag after `<red>` is removed.

### Clickable URLs (`<prefix>.link`)

Granting `<prefix>.link` (for example `xalichat.format.global.link`, `xalichat.format.message.link`, or `xalichat.format.discord.link`) automatically turns plain-text `http://`, `https://`, and bare `www.` URLs into clickable `open_url` components:
- Trailing sentence punctuation (`.`, `,`, `!`, or an unmatched `)`) stays outside the link.
- Other URI schemes are ignored.
- Text that already has a click event is left untouched.
- For private messages, link conversion follows the **sender's** `xalichat.format.message.link` permission for both the sender's echo and the recipient (including across servers via Velocity), while console logs and SocialSpy copies remain plain text.
- Separate from `<prefix>.tag.click` (which allows writing raw `<click>` MiniMessage tags). Granted to nobody by default.

### Risky Tags (No Wildcards)

Interactive and structural MiniMessage tags (`click`, `hover`, `insert`, `key`, `score`, `nbt`/`data`, `selector`/`sel`, `head`, `sprite`, `font`, `newline`, `lang`/`tr`/`translate`/`lang_or`/`tr_or`/`translate_or`) are stripped under **every** prefix unless the player is an operator (without an explicit `false` override) or holds the **exact** `<prefix>.tag.<name>` permission node. Wildcards (`*`, `xalichat.*`, `xalichat.format.*`, `<prefix>.*`, `<prefix>.tag.*`) never grant risky tags.

### Packet-Level Formatting (`protocolor`)

When `protocolor: true` (the default) and either **PacketEvents** (preferred) or **ProtocolLib** is installed, XaliChat listens to outgoing packets to render legacy/hex/MiniMessage formatting in tab lists, scoreboards, boss bars, titles, item names/lore, and entity display names, plus chat-signing diagnostics when `debug: true`. Existing click-event values are preserved verbatim. Set `protocolor: false` and run `/xalichat reload` to toggle it off without removing the packet plugin.

## Interactive Chat

Configured tokens typed in public chat—and in `/msg` and `/reply` while `interactive-chat.private-messages` is `true`—expand in a single longest-match-first pass into hoverable, clickable, or formatted components.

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
| `item` | `[item]`, `[i]`, `[hand]` | Main-hand item display name + full hover tooltip | `xalichat.interactive.item` |
| `inventory` | `[inv]`, `[inventory]` | `&b&n[Inventory]` (clicks run `/xview <id>`) | `xalichat.interactive.inventory` |
| `ender-chest` | `[ender]`, `[ec]`, `[enderchest]` | `&b&n[Ender Chest]` (clicks run `/xview <id>`) | `xalichat.interactive.ender` |
| `ping` | `[ping]` | `[<ms>ms]` | `xalichat.interactive.ping` |
| `custom.<key>` | Configured list | Configured `replacement` template | `permission` field (empty = everyone) |

### Snapshot Viewing (`/xview`) & Private Message Behavior

- **`/xview <id>`**: Clicking an `[inv]` or `[ender]` component opens a read-only inventory snapshot taken on the player's owning region thread. Up to **200** recent snapshots are kept in memory; older IDs report `commands.interactive.expired`. All clicks, drags, creative grabs, and item moves inside the preview are canceled and resynchronized to prevent item duplication.
- **Same-server private messages**: All enabled tokens (`item`, `inventory`, `ender-chest`, `ping`, `custom`) expand and are visible to the sender, recipient, and SocialSpy staff.
- **Cross-server private messages**: `item` (with full hover tooltip), `ping`, and `custom` tokens expand on the sender's server and travel in a `WHISPER_RICH` frame. `inventory` and `ender-chest` stay literal because `/xview` snapshots live only in the sender server's memory.
- **Custom & snapshot `replacement` templates**: Support `&` codes, `&#RRGGBB`, CMI gradients, MiniMessage (`<hover>`, `<click>`), `{player}`, `{placeholder}`, Nexo tags, and PlaceholderAPI placeholders resolved for the sender.
- **Precedence**: Longer literals win first. If two enabled entries share the exact same literal, built-in tokens (`item` > `inventory` > `ender-chest` > `ping`) take precedence over `custom` entries, and a warning is logged on reload.

### DiscordSRV-Ascension Integration

When **DiscordSRV-Ascension (3.0)** is installed:
- **Game -> Discord**: Formatting tags are stripped and interactive tokens are replaced with clean plain-text stand-ins. With `discord.interactive-embeds: true`, XaliChat also attaches rendered Minecraft PNG embeds directly onto the Discord message:
  - **`[item]`**: Renders the item icon (2D layered textures, 3D Blockbench/vanilla `elements` models with GUI lighting and Z-buffering, `composite`/`select`/`condition`/`range_dispatch` models, legacy `overrides`, dye/potion/firework/custom-model-data tinting, enchantment glint) and a Minecraft-styled tooltip PNG (custom `tooltip_style` frames, enchantments, armor trims, potion effects, lore, durability, Nexo bitmap glyphs, and nested grids for shulker boxes and bundles). Books include a **Read Book** button with ephemeral **Previous**/**Next** pagination; shulker boxes and bundles include a slot-picker dropdown.
  - **`[inv]`**: Renders the full player inventory GUI (armor, offhand, XP level, 3x9 storage, hotbar) with a slot-picker dropdown for ephemeral item tooltips.
  - **`[ender]`**: Renders the ender chest GUI with a slot-picker dropdown.
- **Assets & Resource Packs**: With `discord.download-assets: true`, vanilla textures, models, bitmap/space fonts, and English translations are cached once in `plugins/XaliChat/assets/<version>-client.jar`. If `discord.resource-pack` is empty and **Nexo** is installed, XaliChat reads Nexo's live in-memory `ResourcePack` (working even with ZIP obfuscation enabled) and reloads automatically on `NexoPackFinishedEvent` and `NexoItemsLoadedEvent`. Otherwise it auto-detects `Nexo`, `Oraxen`, or `ItemsAdder` pack zips. A pure-bitmap fallback renderer handles headless Linux servers without system fonts or `fontconfig`.
- **Discord -> Game**: Formatting is filtered by the linked player's `xalichat.format.discord.*` permissions (unlinked Discord users get no formatting), and players who muted global chat (`/silence players`) are skipped.

## Limiting Characters

`characters` in `config.yml` restricts player-typed messages to basic ASCII printable characters (`U+0020`–`U+007E`) plus any extra characters listed in `characters.allow` (such as `"éñü"`). Emoji, accents, non-Latin scripts, tabs, line breaks, and `§` fall outside the basic set.

| Mode | Behavior |
|---|---|
| `allow` | Limit disabled (default). |
| `alert` | Message delivers unchanged; console and players with `xalichat.admin.alert.characters` receive an alert listing the player and disallowed characters (never the message text itself). |
| `strip` | Disallowed characters are removed while preserving colors and events; sender is warned. If nothing remains, the message is blocked. |
| `block` | Message is canceled and the sender is told which characters are disallowed. |

Exemptions:
- **Operators** and players with `xalichat.bypass.characters` are never limited.
- **Console** is never limited.
- **Plugin-supplied characters**: Checked against `originalMessage`, and Unicode private-use glyphs (used by Nexo, ItemsAdder, and emoji plugins) are always allowed.

## Private Messaging & Personal Moderation

- **`/msg <target> <message>`** (aliases `/xmessage`, `/message`, `/pm`, `/tell`, `/t`, `/whisper`, `/w`) sends a private message to a player on the local server or on another server behind Velocity (by exact name or unique prefix). Messaging `console` or `server` requires `xalichat.message.console` or `xalichat.message.server`.
- **`/reply <message>`** (aliases `/xreply`, `/r`) replies to the last player exchanged with on any server. The reply partner resets when the sender leaves the server.
- **Vanish awareness**: Vanished players (SuperVanish / PremiumVanish) whom the sender cannot see appear offline locally and across Velocity.
- **`PrivateMessageGate`**: Before delivering a PM (local or proxy-relayed), XaliChat consults every registered `PrivateMessageGate` (such as XaliFriends' friends-only gate). Senders with `xalichat.bypass.message.ignore` skip gates, ignore lists, and `/msgtoggle`.
- **`/ignore <player>`**: Toggles hiding a player's public chat and blocking their private messages. Players with `xalichat.bypass.message.ignore` cannot be added to an ignore list and still reach players who previously ignored them.
- **`/silence <players|broadcasts|messages>`**: Personal settings stored in the database and cached in memory on join:
  - `players`: hides public chat from other players (bypassed by `xalichat.bypass.mute.players`).
  - `broadcasts`: hides `/broadcast`, `/gbroadcast`, and announcements (bypassed by `xalichat.bypass.mute.broadcasts`).
  - `messages`: turns off incoming private messages (bypassed by `xalichat.bypass.message.ignore`).
- **`/msgtoggle`** (aliases `/xmsgtoggle`, `/pmtoggle`, `/togglemsg`, `/togglepm`): Shortcut equivalent to `/silence messages`.

## Nicknames

`/nickname <nickname|reset|off>` (and `/nickname <player|uuid> <nickname|reset|off>` for others, including offline players) changes or clears a player's nickname:
- **Backend selection**: When **EssentialsX** is enabled, XaliChat delegates directly to EssentialsX's nickname storage (`§` legacy hex format). Otherwise, if **CMI** is enabled, it delegates to CMI (`&`/`&#rrggbb` format). When neither is enabled, XaliChat uses its own `nickname` table (local `nicknames.db` when `nickname.remote: false`, or the shared MariaDB/MySQL database when `nickname.remote: true`).
- **Validation**: Spaces are rejected; formatting is stripped via `xalichat.format.nickname.*` (or `.others.*`); visible length is checked against `nickname.max-length` (up to 64); when `nickname.unique: true`, collisions against other players' nicknames or real usernames are rejected.

## Spying & XaliStaff Channels

- **`/commandspy`** (`xalichat.admin.spy.command`) and **`/socialspy`** (`xalichat.admin.spy.social`) toggle live visibility of other players' commands and private messages on the current server. Toggles reset when switching servers.
- **Independent Spy Priorities**: Each spy ranks players separately using `xalichat.admin.spy.command.<n>` and `xalichat.admin.spy.social.<n>` (default `0`; operators and `*` wildcards have maximum priority). A staff member sees a command or PM only if their priority for **that spy** is greater than or equal to every player involved (command sender; both PM sender and receiver). The same priority is stored with every command and PM row in the database so XaliStaff's log history enforces identical rules retroactively.
- **XaliStaff Client Mod Integration**: When XaliStaff is installed on Paper, XaliChat declares `command-spy` and `social-spy` as opt-in channels (display names from `staff.command-spy` and `staff.social-spy` in `language/<language>.yml`). Toggling `/commandspy` or `/socialspy` activates the matching tab in the player's XaliStaff mod and routes live spy lines (and the player's own PMs while social spy is enabled) into that tab. Without XaliStaff or without the mod, lines render in normal chat as configured in the language file.
