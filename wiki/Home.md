# XaliChat Wiki

**XaliChat** is a Folia-safe chat, private messaging, announcement, and logging plugin for **Paper** and **Folia** (`26.1+`), with an optional **Velocity** (`4.x`) relay plugin for multi-server networks.

## Features

- **Public chat and signs** — Legacy `&` codes, `&#RRGGBB` hex, CMI gradients, MiniMessage, clickable URLs (`<prefix>.link`), Vault prefixes, PlaceholderAPI (`%rel_...%`), and Nexo glyphs.
- **Interactive tokens** — `[item]`, `[inv]`, `[ender]`, `[ping]`, and custom tokens in chat and PMs, with read-only `/xview` previews and DiscordSRV-Ascension PNG embeds.
- **Private messaging** — Local and cross-server `/msg`, `/reply`, `/ignore`, `/silence`, and `/msgtoggle`, with vanish awareness and `PrivateMessageGate` hooks.
- **Nicknames** — Local SQLite or shared MariaDB/MySQL nicknames, or automatic delegation to EssentialsX or CMI.
- **Character filter** — Optional ASCII filter (`allow`, `alert`, `strip`, `block`) that preserves plugin-supplied private-use glyphs.
- **Command and social spy** — Live spying and database history with independent numeric priorities, plus XaliStaff client-mod tabs.
- **Announcements** — Scheduled or manual action trees (`message`, `command`, `delay`, `condition`) synced over Redis while keeping YAML comments intact.
- **Logging and Plan UI** — Batched SQLite/MariaDB/MySQL logs for chat, namespaced commands, and optional PMs, searchable via `/chatlog` and Plan's `/xalichat`.
- **Packet colors (`protocolor`)** — Optional PacketEvents or ProtocolLib formatting for tab lists, scoreboards, boss bars, titles, items, and entity names.

## Platform and Dependency Summary

| Component | Requirement | Role |
|---|---|---|
| Paper / Folia | **Required** (`26.1+`, Java 25) | Runs `xali-chat-<version>-paper.jar` (`api-version: 26.1`, `folia-supported: true`). |
| Velocity | Optional (`4.x`, Java 17+) | Runs `xali-chat-<version>-velocity.jar` for cross-server `/msg`, `/xgbroadcast`, `/xgannounce`, proxy command logging, and proxy-hosted Plan/XaliStaff logs. |
| PlaceholderAPI | **Required** (Paper) | Expands placeholders in `chat-format`, private messages, spy formats, interactive replacements, and announcements. |
| SignedVelocity | **Required** (Paper) | Keeps signed chat working behind Velocity. |
| PacketEvents / ProtocolLib | Optional (Paper) | Powers `protocolor` packet formatting. PacketEvents is preferred when both are present. |
| Vault / VaultUnlocked | Optional (Paper) | Provides `{vault_prefix}`, `{vault_suffix}`, and `{vault_group}`. |
| DiscordSRV-Ascension (3.0) | Optional (Paper) | Bridges chat to Discord with rendered PNG embeds, slot pickers, and book viewers. |
| Plan (Player Analytics) | Optional (Paper or Velocity) | Adds XaliChat stats to Plan pages and serves `/xalichat`. |
| Nexo | Optional (Paper) | Expands `<glyph:...>` / `<shift:...>`, preserves custom chat glyphs, and supplies live resource pack textures to Discord embeds. |
| SuperVanish / PremiumVanish | Optional (Paper / Velocity) | Hides vanished players from `/msg`, tab completion, and `NetworkPlayers`. |
| XaliStaff | Optional (Paper / Velocity) | Routes spy/PM lines to client-mod channels and exposes database logs to staff history search. |
| XaliFriends | Optional (Paper) | Uses `PrivateMessageGate` from `chat/api` for friends-only private messages. |
| EssentialsX / CMI | Optional (Paper) | `/nickname` delegates to EssentialsX (or CMI if EssentialsX is absent). Plain aliases can be kept or yielded via `command-overrides`. |

## Quick Start

1. Place `xali-chat-<version>-paper.jar`, **PlaceholderAPI**, and **SignedVelocity** in `plugins/` on each Paper or Folia server.
2. Start the server once with internet access to download runtime libraries and generate `plugins/XaliChat/config.yml`, `language/en-us.yml`, and `announcements.yml`.
3. Configure your chat format and interactive tokens, then run `/xalichat reload`:

**File:** `plugins/XaliChat/config.yml`
```yaml
chat-format: "{vault_prefix}{player}{vault_suffix}&7: &f{message}"
protocolor: true

interactive-chat:
  enable: true
  private-messages: true
  item:
    enable: true
    placeholders: ["[item]", "[i]"]
  inventory:
    enable: true
    placeholders: ["[inv]"]
```

4. For a Velocity network, add `xali-chat-<version>-velocity.jar` to Velocity's `plugins/`, match modern forwarding secrets, and configure shared MariaDB/MySQL and Redis. Restart after changing `database`, `command-overrides`, `plan`, or `nickname.enable`.

See [Installation](Installation) for full standalone and network setup steps.

## Documentation

| Page | Covers |
|---|---|
| [Installation](Installation) | Requirements, Paper/Folia and Velocity setup, forwarding secrets, databases, and building from source. |
| [Configuration](Configuration) | Copy-paste single-server and network configs, Paper `config.yml`, `language/<lang>.yml`, and Velocity `config.yml`. |
| [Channels and Formatting](Channels-and-Formatting) | Chat format, colors/MiniMessage, clickable links, risky tags, `protocolor`, interactive tokens, PMs, nicknames, and spy priorities. |
| [Announcements and Network](Announcements-and-Network) | Announcements, action trees, Redis sync, signed `xalichat:main` relay, `/chatlog`, Plan web UI, and XaliStaff history. |
| [Commands and Permissions](Commands-and-Permissions) | Command examples, LuckPerms setup, Paper/Velocity commands, `command-overrides`, and permissions. |
| [Placeholders](Placeholders) | Template examples, PlaceholderAPI and `%rel_...%` placeholders, built-in tokens, interactive tokens, and `SafeFiller`. |
| [Public API](Public-API) | Gradle/Maven setup (`net.xalitoria.chat:api`) and Kotlin/Java examples for `PrivateMessageGate` and `NetworkPlayers`. |
| [Troubleshooting](Troubleshooting) | Cause-and-fix recipes for proxy relay, Redis, DiscordSRV, interactive chat, databases, Plan, and permissions. |
