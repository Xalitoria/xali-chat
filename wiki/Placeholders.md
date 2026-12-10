# Placeholders

XaliChat requires **PlaceholderAPI** to expand placeholders in templates, and provides built-in format tokens, interactive chat tokens, and named `SafeFiller` placeholders for language files.

> [!NOTE]
> XaliChat only **consumes** PlaceholderAPI placeholders. It does not register its own expansion (there is no `%xchat_...%`), and it does not use MiniPlaceholders.

## Examples

### Public Chat Format

**File:** `plugins/XaliChat/config.yml`
```yaml
chat-format: "{vault_prefix}<hover:show_text:'&7World: &f%player_world%\n&7Ping: &a%player_ping%ms'>{player}</hover>{vault_suffix} &8» &f{message}"
```

Rendered output when `[VIP] Steve` sends `Hello everyone!`:

```text
[VIP] Steve » Hello everyone!
```

Hovering over `Steve` shows `World: world` and `Ping: 24ms`. Adding a relational placeholder such as `%rel_factionsuuid_relation_color%` switches rendering to per-viewer mode automatically.

### Custom Interactive Chat Tokens

**File:** `plugins/XaliChat/config.yml`
```yaml
interactive-chat:
  custom:
    coords:
      enable: true
      placeholders:
      - "[coords]"
      - "[pos]"
      replacement: "&a[%player_x%, %player_y%, %player_z%]"
      permission: "xalichat.interactive.custom.coords"
    website:
      enable: true
      placeholders:
      - "[website]"
      - "[store]"
      replacement: "<click:open_url:'https://example.com'><hover:show_text:'&7Click to open our site'>&b&n[Website]</hover></click>"
      permission: ""
```

Rendered output:
- `Meet me at [coords]` -> `Meet me at [142, 64, -88]` (green)
- `Check [website] for rules` -> `Check [Website] for rules` (clickable aqua link; `permission: ""` allows everyone)

### Language File Templates

**File:** `plugins/XaliChat/language/en-us.yml`
```yaml
commands:
  message:
    player:
      sender: "&7[&dMe &7-> &f{target}&7] &f{message}"
      target: "&7[&f{sender} &7-> &dMe&7] &f{message}"
  broadcast:
    format: "&d&lBROADCAST &7» &f{message}"
  chat-log:
    header: "&7Page &f{current_page}&7/&f{last_page} &8(&f{elements|number} {elements|plural:result,results}&8)"
```

Rendered output:
- PM sender: `[Me -> Alex] Hey there!`
- PM recipient: `[Steve -> Me] Hey there!`
- Broadcast: `BROADCAST » Server event starts in 5 minutes!`
- Chat log header: `Page 1/3 (24 results)` or `Page 1/1 (1 result)`

## Where PlaceholderAPI Expands

Placeholders expand on the raw **template** before player-typed text is inserted, so player-typed `%placeholder%` values are never evaluated.

| Location | Player (`%...%`) | Relational (`%rel_...%`) | Subject and Viewer |
|---|---|---|---|
| `chat-format` (`config.yml`) | Yes | Yes | Subject = chat sender; Viewer = each online recipient (per-viewer when `%rel_` is present). |
| `commands.message.player.sender` / `.target` (`language/<lang>.yml`) | Yes | Yes | Same-server PMs only: subject = other party, viewer = reader. Cross-server PMs skip PAPI on the remote end. |
| `commands.command-spy.format` (`language/<lang>.yml`) | Yes | Yes | Subject = command executor; Viewer = spying staff member. |
| `commands.social-spy.format` (`language/<lang>.yml`) | Yes | Yes | Subject = PM sender (when on this server); Viewer = spying staff member. |
| `interactive-chat.*.replacement` (`config.yml`) | Yes | No | Subject = player who typed the token (`inventory`, `ender-chest`, `custom.*`). |
| `announcements.yml` (`message`, `command`, `condition`) | Yes | No | With target player (`/xannounce <key> <player>`), resolves for that player everywhere. Without target (timers), resolves per viewer in `message` actions only. |

> [!TIP]
> `/xbroadcast` and `/xgbroadcast` message text is never expanded through PlaceholderAPI.

## Built-In Template Placeholders

### Public Chat (`chat-format`)

| Placeholder | Meaning |
|---|---|
| `{player}` (legacy `{0}`) | Sender's username. |
| `{message}` (legacy `{1}`) | Sender's permission-filtered chat message. |
| `{vault_prefix}` | Sender's Vault / VaultUnlocked prefix (empty when Vault is absent). |
| `{vault_suffix}` | Sender's Vault / VaultUnlocked suffix. |
| `{vault_group}` | Sender's Vault / VaultUnlocked primary group. |
| `<glyph:...>` / `<shift:...>` | Expanded automatically when **Nexo** is installed. |

### Interactive Chat `replacement` Templates

Available in `interactive-chat.inventory.replacement`, `interactive-chat.ender-chest.replacement`, and `interactive-chat.custom.<key>.replacement`:

| Placeholder | Meaning |
|---|---|
| `{player}` | Sender's username. |
| `{placeholder}` | Exact literal token typed by the player (e.g. `[inv]`, `[coords]`). |
| `%...%` | Any PlaceholderAPI placeholder resolved for the sender. |
| `<glyph:...>` / `<shift:...>` | Expanded automatically when **Nexo** is installed. |

### Announcements (`announcements.yml`)

| Placeholder | Meaning |
|---|---|
| `{name}` | Target player's username (or each viewer's name in viewer-resolved messages). |
| `{uuid}` | Target player's dashed UUID. |
| `%player_name%` / `%...%` | Any PlaceholderAPI placeholder. |

## Interactive Chat Tokens

Default player-typed tokens configured under `interactive-chat` in `plugins/XaliChat/config.yml` (see [Channels and Formatting](Channels-and-Formatting#interactive-chat)):

| Type | Default Tokens | Default Output | Permission |
|---|---|---|---|
| `item` | `[item]`, `[i]`, `[hand]` | Held item display name + hover tooltip | `xalichat.interactive.item` |
| `inventory` | `[inv]`, `[inventory]` | `&b&n[Inventory]` (clickable `/xview`) | `xalichat.interactive.inventory` |
| `ender-chest` | `[ender]`, `[ec]`, `[enderchest]` | `&b&n[Ender Chest]` (clickable `/xview`) | `xalichat.interactive.ender` |
| `ping` | `[ping]` | `[<ms>ms]` | `xalichat.interactive.ping` |
| `custom.<key>` | Configured per entry | Configured `replacement` template | Configured `permission` |

## Language File Placeholders (`SafeFiller`)

Messages in `plugins/XaliChat/language/<language>.yml` use `SafeFiller`:
- Placeholders can appear in any order, repeat, or be omitted.
- Player-supplied and external values are escaped verbatim automatically; only pre-filtered `{message}` and `{nickname}` keep allowed formatting.
- Filters `{elements|number}` (localized number formatting) and `{elements|plural:one,many}` (singular/plural selection) work directly in templates.
- Legacy positional `{0}`, `{1}`, `{2}` placeholders from pre-1.6 language files remain supported.

| Section (`commands.*`) | Keys | Available Placeholders |
|---|---|---|
| `commands.help` | `help` | `{label}` |
| `commands.message` | `usage`, `reply-usage` | `{label}` |
| `commands.message` | `target-invalid`, `target-offline`, `declined` | `{player}` |
| `commands.message.player` / `.console` | `sender`, `target` | `{sender}`, `{target}`, `{message}` |
| `commands.spam` | `usage` | `{label}` |
| `commands.ignore` | `usage` | `{label}` |
| `commands.ignore` | `added`, `removed`, `target-invalid`, `exempt` | `{player}` |
| `commands.mute` | `usage` | `{label}` |
| `commands.command-spy` | `format` | `{player}`, `{command}` |
| `commands.social-spy` | `format` | `{sender}`, `{target}`, `{message}` |
| `commands.nickname` | `usage` | `{label}` |
| `commands.nickname` | `set` | `{nickname}` |
| `commands.nickname` | `set-other` | `{player}`, `{nickname}` |
| `commands.nickname` | `reset-other`, `target-invalid` | `{player}` |
| `commands.nickname` | `too-long` | `{max}` |
| `commands.broadcast` | `usage` | `{label}` |
| `commands.broadcast` | `format` | `{message}` |
| `commands.announce` | `usage` | `{label}` |
| `commands.announce` | `unknown`, `disabled`, `played-for-all`, `nobody-online`, `nobody-to-carry`, `nobody-on-targets` | `{announcement}` |
| `commands.announce` | `played` | `{announcement}`, `{player}` |
| `commands.announce` | `target-invalid` | `{player}` |
| `commands.characters` | `blocked`, `stripped` | `{characters}` |
| `commands.characters` | `alert-chat`, `alert-message` | `{player}`, `{characters}` |
| `commands.interactive` | `inventory-title`, `ender-title`, `hover` | `{player}` |
| `commands.chat-log` | `usage`, `help`, `export-usage`, `import-usage` | `{label}` |
| `commands.chat-log` | `file-missing` | `{filename}` |
| `commands.chat-log` | `exported` | `{count}`, `{file}` |
| `commands.chat-log` | `header` | `{current_page}`, `{last_page}`, `{elements}` (supports `\|number` and `\|plural:one,many`) |
| `commands.chat-log` | `time` | `{time}` |
| `commands.chat-log` | `entry` | `{player}` |
