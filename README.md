# XaliChat

**XaliChat** is a chat plugin for Paper and Folia servers, with an optional Velocity relay for multi-server networks. It provides formatted chat, cross-server private messages, nicknames, ignore and silence controls, spy tools, interactive item and inventory hover tokens, scheduled announcements, chat logs, and optional DiscordSRV 3.0 (Ascension) support.

**AI assistance:** We use AI to help write code, tests, and docs. A human carefully reviews and tests everything before release.

## Documentation

Read the full guides on the **[Xalitoria Wiki](https://wiki.xalitoria.com/xali-chat/)**, or browse the Markdown sources in [`wiki/`](wiki/):

- [Home](wiki/Home.md) — overview and quick start
- [Installation](wiki/Installation.md) — Paper, Folia, and Velocity setup
- [Configuration](wiki/Configuration.md) — `config.yml`, character limits, logging, Discord, and Redis
- [Channels and Formatting](wiki/Channels-and-Formatting.md) — colors, MiniMessage, nicknames, and interactive chat tokens
- [Announcements and Network](wiki/Announcements-and-Network.md) — scheduled announcements, Velocity relay, and Redis sync
- [Commands and Permissions](wiki/Commands-and-Permissions.md) — commands, aliases, and permission nodes
- [Placeholders](wiki/Placeholders.md) — PlaceholderAPI and language placeholders
- [Public API](wiki/Public-API.md) — `net.xalitoria.chat:api` (`1.9.1`, `MPL-2.0`)
- [Troubleshooting](wiki/Troubleshooting.md) — common fixes and diagnostics

## Features

- **Formatting and colors:** legacy `&` codes, `&#RRGGBB` hex, gradients, and MiniMessage, all gated by permissions.
- **Private messaging and moderation:** cross-server `/msg`, `/reply`, `/msgtoggle`, `/ignore`, `/silence`, social/command spy, and nicknames.
- **Interactive chat tokens:** hover or click `[item]`, `[inv]`, `[ender]`, and `[shulker]` snapshots in chat.
- **Scheduled announcements:** multi-server sync over Velocity or Redis with action lists and layout-preserving `announcements.yml`.
- **Logging and integrations:** searchable `/chatlog`, Plan analytics pages, XaliStaff chat tabs, and DiscordSRV 3.0 (Ascension).

## Requirements

- **Server:** Paper or Folia `26.1+` on **Java 25** (Velocity `4.x` optional for network relay).
- **Required plugins:** [PlaceholderAPI](https://wiki.placeholderapi.com/), [SignedVelocity](https://github.com/4drian3d/SignedVelocity) (behind Velocity).
- **Optional integrations:** Vault / VaultUnlocked, PacketEvents or ProtocolLib, DiscordSRV-Ascension, XaliStaff, Plan, Nexo, Essentials, CMI, SuperVanish / PremiumVanish.

## Public API

Add `net.xalitoria.chat:api:1.9.1` as `compileOnly` (never shade it). See [Public API](wiki/Public-API.md) for `PrivateMessageGate` and `NetworkPlayers`.

## Building

From the workspace root (see [`../README.md`](../README.md)):

```console
user $ scripts/xali build chat --jar
```

Paper and Velocity jars are written to `build/libs/chat/`.

## License

Copyright (C) 2026 Xalitoria. Licensed under the **GNU General Public License v3.0 or later** (`GPL-3.0-or-later`), see [`LICENSE`](LICENSE). The `api` module is licensed under the **Mozilla Public License Version 2.0** (`MPL-2.0`), see [`api/LICENSE`](api/LICENSE).
