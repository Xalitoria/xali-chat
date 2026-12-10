# Placeholders

XaliChat uses **PlaceholderAPI** to fill placeholders in your templates, plus built-in tokens for public chat, interactive chat, announcements, and language files.

> [!NOTE]
> XaliChat only **reads** PlaceholderAPI placeholders. It does not register its own `%xchat_...%` placeholders, and it does not use MiniPlaceholders.

## Examples

### Public Chat Format

**File:** `plugins/XaliChat/config.yml`
```yaml
# Show rank prefix, hover info on the player's name, and the chat message
chat-format: "{vault_prefix}<hover:show_text:'&7World: &f%player_world%\n&7Ping: &a%player_ping%ms'>{player}</hover>{vault_suffix} &8» &f{message}"
```

**What players see when `[VIP] Steve` types `Hello everyone!`:**

```text
[VIP] Steve » Hello everyone!
```

Hovering over `Steve` displays `World: world` and `Ping: 24ms`. If you add a relational placeholder like `%rel_factionsuuid_relation_color%`, XaliChat automatically renders a custom line for each viewer.

### Custom Interactive Chat Tags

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
      permission: ""                                         # Empty allows everyone
```

**What players see:**

```text
Meet me at [142, 64, -88]               # From "Meet me at [coords]"
Check [Website] for rules               # From "Check [website] for rules" (clickable link)
```

### Announcement Template

**File:** `plugins/XaliChat/announcements.yml`
```yaml
"welcome-vip":
  actions:
  - message:
    - "&6★ &e{name} &7just unlocked &dVIP&7!"
    - "&7Current balance: &a%vault_eco_balance_formatted%"
```

**What players see when `/xannounce welcome-vip Steve` runs:**

```text
★ Steve just unlocked VIP!
Current balance: $1,250
```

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

**What players see:**

```text
[Me -> Alex] Hey there!                 # Shown to sender
[Steve -> Me] Hey there!                # Shown to recipient
BROADCAST » Event starts in 5 minutes!  # Shown to everyone
Page 1/3 (24 results)                   # Shown in /chatlog header
```

## Where PlaceholderAPI Works

XaliChat expands PlaceholderAPI on your raw **template** before inserting anything a player typed. Players can never type `%placeholder%` in chat to read server values.

| Location | Player (`%...%`) | Relational (`%rel_...%`) | Who It Resolves For |
|---|---|---|---|
| `chat-format` (`config.yml`) | Yes | Yes | Sender = player; Viewer = each recipient (renders per viewer if `%rel_` is used). |
| `commands.message.player.sender` / `.target` (`language/<lang>.yml`) | Yes | Yes | Same-server PMs only: other player = subject, reader = viewer. Cross-server PMs skip PlaceholderAPI on the remote end. |
| `commands.command-spy.format` (`language/<lang>.yml`) | Yes | Yes | Command runner = subject; spying staff = viewer. |
| `commands.social-spy.format` (`language/<lang>.yml`) | Yes | Yes | PM sender (when on this server) = subject; spying staff = viewer. |
| `interactive-chat.*.replacement` (`config.yml`) | Yes | No | Player who typed the tag (`inventory`, `ender-chest`, `custom.*`). |
| `announcements.yml` (`message`, `command`, `condition`) | Yes | No | With a target player (`/xannounce <key> <player>`), resolves for that player everywhere. Without a target (timers), resolves per viewer in `message` steps only. |

> [!TIP]
> `/xbroadcast` and `/xgbroadcast` message text never expands PlaceholderAPI placeholders.

## Built-In Template Placeholders

### Public Chat (`chat-format`)

| Placeholder | Meaning |
|---|---|
| `{player}` (legacy `{0}`) | Sender's username. |
| `{message}` (legacy `{1}`) | Sender's permission-filtered chat message. |
| `{vault_prefix}` | Sender's Vault / VaultUnlocked prefix (empty if Vault is not installed). |
| `{vault_suffix}` | Sender's Vault / VaultUnlocked suffix. |
| `{vault_group}` | Sender's Vault / VaultUnlocked primary group. |
| `<glyph:...>` / `<shift:...>` | Expanded automatically when **Nexo** is installed. |

### Interactive Chat `replacement` Templates

Works in `interactive-chat.inventory.replacement`, `interactive-chat.ender-chest.replacement`, and `interactive-chat.custom.<key>.replacement`:

| Placeholder | Meaning |
|---|---|
| `{player}` | Sender's username. |
| `{placeholder}` | Exact tag the player typed (for example `[inv]` or `[coords]`). |
| `{vault_prefix}` | Sender's Vault / VaultUnlocked prefix (empty if Vault is not installed). |
| `{vault_suffix}` | Sender's Vault / VaultUnlocked suffix. |
| `{vault_group}` | Sender's Vault / VaultUnlocked primary group. |
| `%...%` | Any PlaceholderAPI placeholder for the sender. |
| `<glyph:...>` / `<shift:...>` | Expanded automatically when **Nexo** is installed. |

### Announcements (`announcements.yml`)

| Placeholder | Meaning |
|---|---|
| `{name}` | Target player's username (or each viewer's name when no target is given). |
| `{uuid}` | Target player's dashed UUID (or each viewer's UUID when no target is given). |
| `%player_name%` / `%...%` | Any PlaceholderAPI placeholder. |

## Interactive Chat Tags

Default player-typed tags set under `interactive-chat` in `plugins/XaliChat/config.yml` (see [Channels and Formatting](Channels-and-Formatting#interactive-chat)):

| Type | Default Words | Default Output | Permission |
|---|---|---|---|
| `item` | `[item]`, `[i]`, `[hand]` | Held item display name with hover tooltip | `xalichat.interactive.item` |
| `inventory` | `[inv]`, `[inventory]` | `&b&n[Inventory]` (clickable `/xview`) | `xalichat.interactive.inventory` |
| `ender-chest` | `[ender]`, `[ec]`, `[enderchest]` | `&b&n[Ender Chest]` (clickable `/xview`) | `xalichat.interactive.ender` |
| `ping` | `[ping]` | `[<ms>ms]` | `xalichat.interactive.ping` |
| `custom.<key>` | Configured word list | Configured `replacement` template | Configured `permission` |

## Language File Placeholders

Messages in `plugins/XaliChat/language/<language>.yml` use safe named placeholders:

- Put placeholders in any order, repeat them, or leave them out.
- Player names and user input are escaped automatically so they cannot inject fake colors or click commands. Only `{message}` and `{nickname}` keep the formatting that player has permission to use.
- Number formatting (`{elements|number}`) and singular/plural words (`{elements|plural:result,results}`) work directly in templates.
- Older `{0}`, `{1}`, and `{2}` placeholders from older language files remain backward compatible.

### Help, Messaging, and Personal Moderation

| Section | Keys | Available Placeholders |
|---|---|---|
| `commands` | `help` | `{label}` |
| `commands.message` | `usage`, `reply-usage` | `{label}` |
| `commands.message` | `target-invalid`, `target-offline`, `declined` | `{player}` |
| `commands.message.player` / `.console` | `sender`, `target` | `{sender}`, `{target}`, `{message}` |
| `commands.ignore` | `usage` | `{label}` |
| `commands.ignore` | `added`, `removed`, `target-invalid`, `exempt` | `{player}` |
| `commands.mute` | `usage` | `{label}` |
| `commands.spam` | `usage` | `{label}` |

### Broadcasts, Announcements, and Character Filter

| Section | Keys | Available Placeholders |
|---|---|---|
| `commands.broadcast` | `usage` | `{label}` |
| `commands.broadcast` | `format` | `{message}` |
| `commands.announce` | `usage` | `{label}` |
| `commands.announce` | `unknown`, `disabled`, `played-for-all`, `nobody-online`, `nobody-to-carry`, `nobody-on-targets` | `{announcement}` |
| `commands.announce` | `played` | `{announcement}`, `{player}` |
| `commands.announce` | `target-invalid` | `{player}` |
| `commands.characters` | `blocked`, `stripped` | `{characters}` |
| `commands.characters` | `alert-chat`, `alert-message` | `{player}`, `{characters}` |

### Nicknames and Interactive Previews

| Section | Keys | Available Placeholders |
|---|---|---|
| `commands.nickname` | `usage` | `{label}` |
| `commands.nickname` | `set` | `{nickname}` |
| `commands.nickname` | `set-other` | `{player}`, `{nickname}` |
| `commands.nickname` | `reset-other`, `target-invalid` | `{player}` |
| `commands.nickname` | `too-long` | `{max}` |
| `commands.interactive` | `inventory-title`, `ender-title`, `hover` | `{player}` |

### Staff Spying and Chat Logs

| Section | Keys | Available Placeholders |
|---|---|---|
| `commands.command-spy` | `format` | `{player}`, `{command}` |
| `commands.social-spy` | `format` | `{sender}`, `{target}`, `{message}` |
| `commands.chat-log` | `usage`, `help`, `export-usage`, `import-usage` | `{label}` |
| `commands.chat-log` | `file-missing` | `{filename}` |
| `commands.chat-log` | `exported` | `{count}`, `{file}` |
| `commands.chat-log` | `header` | `{current_page}`, `{last_page}`, `{elements}` (supports `\|number` and `\|plural:one,many`) |
| `commands.chat-log` | `time` | `{time}` |
| `commands.chat-log` | `entry` | `{player}` |
