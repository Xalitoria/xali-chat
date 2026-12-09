# XaliChat Wiki

**XaliChat** is a Folia-safe chat, private messaging, announcement, and logging plugin for **Paper** and **Folia** (`26.x`), paired with a lightweight **Velocity** (`4.x`) relay plugin for multi-server networks.

## Feature Highlights

- **Formatted public chat & signs** — Legacy `&` codes, `&#RRGGBB` hex colors, CMI gradients (`{#a0a>}text{#fff<}`), MiniMessage tags, clickable URLs (`<prefix>.link`), Vault prefixes/suffixes/groups, PlaceholderAPI (including relational `%rel_...%`), and Nexo `<glyph:...>` / `<shift:...>` expansion.
- **Interactive chat tokens** — `[item]`, `[inv]`, `[ender]`, `[ping]`, and administrator-defined `custom` tokens work in public chat and private messages, complete with read-only `/xview` snapshots and rendered Minecraft PNG embeds (items, tooltips, shulker boxes, books, inventories, ender chests) for DiscordSRV-Ascension.
- **Local & cross-server private messaging** — `/msg`, `/reply`, `/ignore`, `/silence` (`players`, `broadcasts`, `messages`), and `/msgtoggle`, with vanish awareness, cross-server tab completion, and `PrivateMessageGate` support for friend plugins.
- **Nicknames** — Built-in local or shared-database nicknames with formatting and uniqueness checks, or automatic delegation to EssentialsX or CMI when installed.
- **Character limits** — Optional ASCII basic-character enforcement (`allow`, `alert`, `strip`, `block`) that preserves plugin-supplied private-use glyphs.
- **Command & social spy** — Live spying and database history with independent numeric spy priorities (`xalichat.admin.spy.command.<n>` and `xalichat.admin.spy.social.<n>`) plus opt-in `command-spy` and `social-spy` channels for XaliStaff's client mod.
- **Scheduled & synced announcements** — Action-based announcements (`message`, `command`, `delay`, `condition`) synced across servers and the Velocity proxy through Redis while preserving comments and formatting.
- **Logging & Plan web UI** — Batched SQLite, MariaDB, or MySQL logging for chat, namespaced commands (including Velocity proxy commands), and optional private messages, searchable in-game via `/chatlog` and on Plan's `/xalichat` web console.
- **Packet-level color formatting (`protocolor`)** — Optional PacketEvents (preferred) or ProtocolLib listeners for colored tab lists, scoreboards, boss bars, titles, items, and entity names.

## Platform & Dependency Summary

| Component | Requirement | Notes |
|---|---|---|
| Paper / Folia | **Required** (`26.1+`, Java 25) | Runs `xali-chat-<version>-paper.jar` (`api-version: 26.1`, `folia-supported: true`). |
| Velocity | Optional (`4.x`, Java 17+) | Runs `xali-chat-<version>-velocity.jar` for cross-server `/msg`, `/xgbroadcast`, `/xgannounce`, proxy command logging, and proxy-hosted Plan/XaliStaff logs. |
| PlaceholderAPI | **Required** (Paper) | Expands placeholders in `chat-format`, private messages, spy lines, interactive replacements, and announcements. |
| SignedVelocity | **Required** (Paper) | Keeps signed chat working behind Velocity. |
| PacketEvents / ProtocolLib | Optional (Paper) | Powers `protocolor` packet re-coloring. PacketEvents is preferred when both are present. |
| Vault / VaultUnlocked | Optional (Paper) | Provides `{vault_prefix}`, `{vault_suffix}`, and `{vault_group}`. |
| DiscordSRV-Ascension (3.0) | Optional (Paper) | Bridges chat to Discord with rendered PNG embeds, slot-picker dropdowns, and book viewers. |
| Plan (Player Analytics) | Optional (Paper or Velocity) | Adds XaliChat player/server/network extensions and the searchable `/xalichat` log console. |
| Nexo | Optional (Paper) | Expands `<glyph:...>` / `<shift:...>`, preserves decorated chat glyphs, and supplies live resource pack textures to Discord PNG embeds. |
| SuperVanish / PremiumVanish | Optional (Paper / Velocity) | Hides vanished players from `/msg`, tab completion, and `NetworkPlayers`. |
| XaliStaff | Optional (Paper / Velocity) | Routes spy/PM lines to client-mod channels and exposes database logs to staff chat history search. |
| XaliFriends | Optional (Paper) | Uses `PrivateMessageGate` from `chat/api` to restrict private messages to friends. |
| EssentialsX / CMI | Optional (Paper) | `/nickname` delegates to EssentialsX (or CMI if EssentialsX is absent); plain command aliases can be claimed or left alone via `command-overrides`. |

## Quick Start

1. Place `xali-chat-<version>-paper.jar` alongside **PlaceholderAPI** and **SignedVelocity** in your Paper/Folia server's `plugins/` directory.
2. Start the server once (with internet access so Paper's library loader downloads runtime dependencies) to generate `plugins/XaliChat/config.yml`, `language/en-us.yml`, and `announcements.yml`.
3. Customize `chat-format`, `interactive-chat`, and `database` in `config.yml`, then run `/xalichat reload` (restart if you changed `database`, `command-overrides`, `plan`, or `nickname.enable`).
4. For a Velocity network, place `xali-chat-<version>-velocity.jar` in Velocity's `plugins/` directory, ensure modern forwarding is configured identically on Velocity and Paper, and optionally configure shared MariaDB/MySQL and Redis settings on all nodes.

See [Installation](Installation) for step-by-step standalone and network setup instructions.

## Wiki Pages

- **[Home](Home)** — Project overview, platform matrix, and quick start.
- **[Installation](Installation)** — Requirements, Paper/Folia and Velocity installation, forwarding secret setup, database configuration, and building from source.
- **[Configuration](Configuration)** — Complete reference for `plugins/XaliChat/config.yml`, `language/<language>.yml`, and Velocity's `plugins/xalichat/config.yml`, including automatic schema migration.
- **[Channels and Formatting](Channels-and-Formatting)** — Chat formatting, color/MiniMessage syntax, clickable links, risky tags, `protocolor`, interactive chat tokens, character filtering, private messages, `/ignore`/`/silence`/`/msgtoggle`, nicknames, and spy priorities.
- **[Announcements and Network](Announcements-and-Network)** — Scheduled announcements, action trees, layout-preserving Redis sync, Velocity `xalichat:main` signed frames, chat/command/PM logging, Plan web UI, and XaliStaff history.
- **[Commands and Permissions](Commands-and-Permissions)** — Every Paper and Velocity command, alias rules, `command-overrides`, and every permission node (including Plan web permissions).
- **[Placeholders](Placeholders)** — PlaceholderAPI and relational placeholder expansion, built-in format tokens, interactive tokens, and `SafeFiller` named language placeholders.
- **[Public API](Public-API)** — Maven/Gradle setup (`net.xalitoria.chat:api`) and Kotlin/Java examples for `PrivateMessageGate` and `NetworkPlayers`.
- **[Troubleshooting](Troubleshooting)** — Concrete diagnostics and fixes for proxy relay, Redis sync, DiscordSRV embeds, interactive chat, databases, Plan, permissions, and command conflicts.
