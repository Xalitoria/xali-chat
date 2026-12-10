# XaliChat Wiki

**XaliChat** is a Folia-safe chat, private messaging, announcement, and logging plugin for **Paper** and **Folia** (`26.1+`), with an optional **Velocity** (`4.x`) relay plugin for multi-server networks.

## Features

- **Public chat and signs** — Legacy `&` codes, `&#RRGGBB` hex colors, CMI gradients (`{#a0a>}text{#fff<}`), MiniMessage tags, clickable URLs (`<prefix>.link`), Vault prefixes/suffixes/groups, PlaceholderAPI (including `%rel_...%`), and Nexo `<glyph:...>` / `<shift:...>` expansion.
- **Interactive chat tokens** — `[item]`, `[inv]`, `[ender]`, `[ping]`, and administrator-defined `custom` tokens in public chat and private messages, with read-only `/xview` previews and rendered PNG embeds (items, tooltips, shulker boxes, books, inventories, ender chests) for DiscordSRV-Ascension.
- **Private messaging** — Local and cross-server `/msg`, `/reply`, `/ignore`, `/silence` (`players`, `broadcasts`, `messages`), and `/msgtoggle`, with vanish awareness, cross-server tab completion, and `PrivateMessageGate` support.
- **Nicknames** — Local or shared-database nicknames with formatting and uniqueness checks, or automatic delegation to EssentialsX or CMI.
- **Character filter** — Optional basic ASCII filter (`allow`, `alert`, `strip`, `block`) that preserves plugin-supplied private-use glyphs.
- **Command and social spy** — Live spying and database history with independent numeric priorities (`xalichat.admin.spy.command.<n>`, `xalichat.admin.spy.social.<n>`), plus opt-in `command-spy` and `social-spy` channels for XaliStaff's client mod.
- **Announcements** — Scheduled or manual action lists (`message`, `command`, `delay`, `condition`) synced across servers and Velocity over Redis while preserving YAML comments and layout.
- **Logging and Plan web UI** — Batched SQLite, MariaDB, or MySQL logs for chat, namespaced commands (including Velocity commands), and optional private messages, searchable via `/chatlog` and Plan's `/xalichat` web page.
- **Packet-level colors (`protocolor`)** — Optional PacketEvents (preferred) or ProtocolLib listeners for colored tab lists, scoreboards, boss bars, titles, items, and entity names.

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
2. Start the server once with internet access so Paper downloads runtime libraries and generates `plugins/XaliChat/config.yml`, `language/en-us.yml`, and `announcements.yml`.
3. Configure `chat-format`, `interactive-chat`, and `database` in `plugins/XaliChat/config.yml`, then run `/xalichat reload`. Restart after changing `database`, `command-overrides`, `plan`, or `nickname.enable`.
4. For a Velocity network, place `xali-chat-<version>-velocity.jar` in Velocity's `plugins/`, match modern forwarding secrets between Velocity and Paper, and optionally configure shared MariaDB/MySQL and Redis.

See [Installation](Installation) for full standalone and network setup steps.

## Wiki Pages

- **[Home](Home)** — Overview, platform matrix, and quick start.
- **[Installation](Installation)** — Requirements, Paper/Folia and Velocity setup, forwarding secrets, database config, and building from source.
- **[Configuration](Configuration)** — Example configs and reference for Paper `config.yml`, `language/<language>.yml`, and Velocity `config.yml`.
- **[Channels and Formatting](Channels-and-Formatting)** — Chat format, color/MiniMessage syntax, clickable links, risky tags, `protocolor`, interactive tokens, character limits, PMs, `/ignore`/`/silence`, nicknames, and spy priorities.
- **[Announcements and Network](Announcements-and-Network)** — Announcements, action trees, Redis sync, signed `xalichat:main` relay, `/chatlog`, Plan web UI, and XaliStaff history.
- **[Commands and Permissions](Commands-and-Permissions)** — Command examples, LuckPerms setup, Paper and Velocity commands, `command-overrides`, and permissions.
- **[Placeholders](Placeholders)** — Template examples, PlaceholderAPI and relational placeholders, built-in tokens, interactive tokens, and `SafeFiller` language placeholders.
- **[Public API](Public-API)** — Gradle/Maven setup (`net.xalitoria.chat:api`) and Kotlin/Java examples for `PrivateMessageGate` and `NetworkPlayers`.
- **[Troubleshooting](Troubleshooting)** — Common problems and fixes for proxy relay, Redis, DiscordSRV, interactive chat, databases, Plan, permissions, and command conflicts.
