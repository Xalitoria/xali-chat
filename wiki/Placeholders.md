# Placeholders

XaliChat relies on **PlaceholderAPI** as a required dependency to expand placeholders inside templates, and provides built-in format variables, interactive chat tokens, and named `SafeFiller` placeholders in its language files.

> [!NOTE]
> XaliChat **consumes** PlaceholderAPI placeholders—it does **not** register its own PlaceholderAPI expansion (there is no `%xchat_...%` expansion), and it does not depend on or integrate with MiniPlaceholders.

## Where PlaceholderAPI Expands

XaliChat expands placeholders on the raw **template** before inserting player-typed text, so a player typing `%player_name%` into chat or `/msg` can never trigger placeholder resolution.

| Location | Player Placeholders (`%...%`) | Relational (`%rel_...%`) | Subject & Viewer |
|---|---|---|---|
| `chat-format` (`config.yml`) | Yes | Yes | Subject = chat sender; Viewer = each online recipient (when `%rel_` is present, rendered per viewer). |
| `commands.message.player.sender` / `.target` (`language/<lang>.yml`) | Yes | Yes | Same-server PMs only: subject = the other party, viewer = the reader. Cross-server PMs skip PAPI expansion on the remote end. |
| `commands.command-spy.format` (`language/<lang>.yml`) | Yes | Yes | Subject = command executor; Viewer = each spying staff member. |
| `commands.social-spy.format` (`language/<lang>.yml`) | Yes | Yes | Subject = PM sender (when on this server); Viewer = each spying staff member. |
| `interactive-chat.*.replacement` (`config.yml`) | Yes | No | Subject = player who typed the interactive token (`inventory`, `ender-chest`, `custom.*`). |
| `announcements.yml` (`message`, `command`, `condition`) | Yes | No | When triggered for a target player (`/xannounce <key> <player>`), resolves for that player in messages, commands, and conditions. Without a target player (timers), resolves per viewer in `message` actions only. |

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
| `{placeholder}` | The exact literal token the player typed (for example `[inv]` or `[coords]`). |
| `%...%` | Any PlaceholderAPI placeholder resolved for the sender. |
| `<glyph:...>` / `<shift:...>` | Expanded automatically when **Nexo** is installed. |

### Announcements (`announcements.yml`)

| Placeholder | Meaning |
|---|---|
| `{name}` | Target player's username (or each viewer's name in viewer-resolved messages). |
| `{uuid}` | Target player's dashed UUID. |
| `%player_name%` / `%...%` | Any PlaceholderAPI placeholder. |

## Interactive Chat Tokens

Default player-typed chat tokens configured under `interactive-chat` in `plugins/XaliChat/config.yml` (see [Channels and Formatting](Channels-and-Formatting#interactive-chat)):

| Type | Default Tokens | Default Output | Permission |
|---|---|---|---|
| `item` | `[item]`, `[i]`, `[hand]` | Held item display name + hover tooltip | `xalichat.interactive.item` |
| `inventory` | `[inv]`, `[inventory]` | `&b&n[Inventory]` (clickable `/xview`) | `xalichat.interactive.inventory` |
| `ender-chest` | `[ender]`, `[ec]`, `[enderchest]` | `&b&n[Ender Chest]` (clickable `/xview`) | `xalichat.interactive.ender` |
| `ping` | `[ping]` | `[<ms>ms]` | `xalichat.interactive.ping` |
| `custom.<key>` | Configured per entry | Configured `replacement` template | Configured `permission` |

## Language File Placeholders (`SafeFiller`)

All messages in `plugins/XaliChat/language/<language>.yml` use XaliChat's `SafeFiller` named placeholder engine:
- Values can appear in any order, multiple times, or be omitted entirely.
- Every player-supplied or external value is wrapped verbatim automatically so it cannot inject color codes or MiniMessage tags—only pre-filtered fields (`{message}` and `{nickname}`) keep allowed formatting.
- Filters such as `{elements|number}` (localized number formatting) and `{elements|plural:result,results}` (singular/plural selection) are supported directly in the template.
- **Legacy compatibility**: Language files written before 1.6 that use positional `{0}`, `{1}`, `{2}` (matching the order listed in the comment above each key) continue to work.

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
