# XaliChat

**XaliChat** is a chat plugin for **Paper** and **Folia** (`26.1+`), with an optional **Velocity** (`4.x`) proxy plugin. It styles each server's public chat and adds private messages, nicknames, item previews, announcements, staff spying, and searchable chat logs.

## What XaliChat Does

- **Custom chat and signs** — Add rank prefixes, `&` color codes, hex colors (`&#RRGGBB`), smooth color gradients, MiniMessage tags, clickable links, placeholders, and custom Nexo icons.
- **Share items in chat** — Players can type `[item]`, `[inv]`, `[ender]`, `[ping]`, or custom tags in chat and private messages. Hovering shows the item, clicking `[Inventory]` or `[Ender Chest]` opens a safe read-only preview, and DiscordSRV turns them into images.
- **Private messages and mute toggles** — Message friends on your server or across a Velocity network with `/msg` and `/reply`. Players can block spam with `/ignore`, `/silence`, and `/msgtoggle`.
- **Nicknames** — Save nicknames in XaliChat's database, or automatically let EssentialsX or CMI handle `/nickname`.
- **Character filter** — Optionally warn, clean, or block special characters outside a standard English keyboard while keeping custom server icons working.
- **Staff spying** — Moderators can watch live commands (`/commandspy`) and private messages (`/socialspy`) with rank-based privacy levels and optional XaliStaff client tabs.
- **Scheduled and manual announcements** — Send timed reminders or run console commands with conditions and delays. Sync `announcements.yml` across servers with Redis while keeping your comments untouched.
- **Searchable chat logs** — Save public chat, commands, and optional private messages to SQLite, MariaDB, or MySQL. Search chat in game with `/chatlog`, or browse logs on the web with Plan.
- **Extra packet colors (`protocolor`)** — Optionally color tab lists, scoreboards, boss bars, titles, item text, and entity names using PacketEvents or ProtocolLib.

## Requirements

| Component | Requirement | Role |
|---|---|---|
| [Paper](https://papermc.io/downloads/paper) or [Folia](https://papermc.io/software/folia) | **Required** (`26.1+`, Java 25) | Runs `xali-chat-<version>-paper.jar`. |
| [PlaceholderAPI](https://hangar.papermc.io/HelpChat/PlaceholderAPI) | **Required** (Paper) | Fills placeholders in chat formats, private messages, spy formats, interactive tags, and announcements. |
| [SignedVelocity](https://modrinth.com/plugin/signedvelocity) | **Required** (Paper) | Keeps Minecraft's signed chat working smoothly behind Velocity. |
| [Velocity](https://papermc.io/downloads/velocity) | Optional (`4.x`, Java 25) | Runs `xali-chat-<version>-velocity.jar` for cross-server `/msg`, global broadcasts, global announcements, and proxy-hosted logs. |
| [PacketEvents](https://modrinth.com/plugin/packetevents) or [ProtocolLib](https://github.com/dmulloy2/ProtocolLib/releases) | Optional (Paper) | Powers `protocolor` formatting. PacketEvents is used first if both are installed. |
| [Vault](https://www.spigotmc.org/resources/vault.34315/) or [VaultUnlocked](https://modrinth.com/plugin/vaultunlocked) | Optional (Paper) | Adds `{vault_prefix}`, `{vault_suffix}`, and `{vault_group}` rank placeholders. |
| [DiscordSRV-Ascension](https://github.com/DiscordSRV/Ascension) (3.0) | Optional (Paper) | Bridges chat to Discord and creates PNG images for `[item]`, `[inv]`, and `[ender]`. |
| [Plan (Player Analytics)](https://github.com/plan-player-analytics/Plan) | Optional (Paper or Velocity) | Adds XaliChat stats to Plan and hosts the `/xalichat` web log viewer. |
| [Nexo](https://polymart.org/product/6901/nexo) | Optional (Paper) | Expands `<glyph:...>` and `<shift:...>` icons and supplies custom textures for Discord item images. |
| [SuperVanish](https://www.spigotmc.org/resources/supervanish-be-invisible.1331/) or [PremiumVanish](https://www.spigotmc.org/resources/premiumvanish-stay-hidden-bungee-velocity-support.14404/) | Optional (Paper / Velocity) | Hides vanished staff from `/msg` and tab completion. |
| XaliStaff | Optional (Paper / Velocity) | Sends spy lines to dedicated client tabs and connects chat logs to staff history search. |
| [XaliFriends](https://wiki.xalitoria.com/xali-friends/) | Optional (Paper) | Lets players restrict private messages to friends only. |
| [EssentialsX](https://essentialsx.net/downloads.html) or [CMI](https://www.spigotmc.org/resources/cmi-298-commands-insane-kits-portals-essentials-economy-mysql-sqlite-much-more.3742/) | Optional (Paper) | Handles `/nickname` automatically when installed. You can keep or release plain command aliases in `command-overrides`. |

## Quick Start

1. Drop `xali-chat-<version>-paper.jar`, **PlaceholderAPI**, and **SignedVelocity** into `plugins/` on each Paper or Folia server.
2. Start the server once with internet access. Paper downloads XaliChat's libraries and creates `plugins/XaliChat/config.yml`, `language/en-us.yml`, and `announcements.yml`.
3. Out of the box, public chat looks like `<Steve> Hello!`. To add rank prefixes and item sharing, edit `config.yml` and run `/xalichat reload`:

   **File:** `plugins/XaliChat/config.yml`
   ```yaml
   # Public chat layout shown to everyone on this server
   chat-format: "{vault_prefix}{player}{vault_suffix}&7: &f{message}"
   # Color tab lists, scoreboards, and items when PacketEvents or ProtocolLib is installed
   protocolor: true

   interactive-chat:
     enable: true                  # Turn interactive chat tags on or off
     private-messages: true        # Also expand tags inside /msg and /reply
     item:
       enable: true
       placeholders: ["[item]", "[i]"]
     inventory:
       enable: true
       placeholders: ["[inv]"]
   ```

   To see the full example below, install **Vault** (plus a rank plugin like LuckPerms for the `[VIP]` prefix), hold an item in your main hand, and grant `xalichat.interactive.item` and `xalichat.interactive.inventory`.

   **What players see when `[VIP] Steve` types `Check out my [item] and [inv]!`:**

   ```text
   [VIP] Steve: Check out my [Diamond Sword] and [Inventory]!
   ```

   Hovering over `[Diamond Sword]` shows the item tooltip. Clicking `[Inventory]` opens a safe read-only copy of Steve's inventory.

4. Running a Velocity network? Put `xali-chat-<version>-velocity.jar` into Velocity's `plugins/` folder, match your Velocity forwarding secrets, and set up shared MariaDB/MySQL and Redis. Restart after changing `database`, `command-overrides`, `plan`, or `nickname.enable`.

See [Installation](Installation) for full single-server and multi-server setup steps.

## Documentation

| Page | Covers |
|---|---|
| [Installation](Installation) | Requirements, Paper/Folia and Velocity setup, forwarding secrets, databases, and building from source. |
| [Configuration](Configuration) | Starter configs, Paper `config.yml`, `language/<lang>.yml`, and Velocity `config.yml`. |
| [Channels and Formatting](Channels-and-Formatting) | Chat format, colors and MiniMessage, clickable links, safe tags, `protocolor`, interactive tags, PMs, nicknames, and spying. |
| [Announcements and Network](Announcements-and-Network) | Announcements, action steps, Redis sync, Velocity relay, `/chatlog`, Plan web viewer, and XaliStaff history. |
| [Commands and Permissions](Commands-and-Permissions) | Command examples, LuckPerms setup, Paper and Velocity commands, `command-overrides`, and permissions. |
| [Placeholders](Placeholders) | Format examples, PlaceholderAPI and relational placeholders, built-in tokens, and language file placeholders. |
| [Public API](Public-API) | Gradle/Maven setup (`net.xalitoria.chat:api`) and Kotlin/Java examples for filtering private messages and checking cross-server online players. |
| [Troubleshooting](Troubleshooting) | Clear fixes for proxy relay, Redis, DiscordSRV, interactive chat, databases, Plan, and permissions. |

## External Resources

- **GitHub**: [Xalitoria/xali-chat](https://github.com/Xalitoria/xali-chat) ([Releases](https://github.com/Xalitoria/xali-chat/releases), [Issues](https://github.com/Xalitoria/xali-chat/issues), [License](https://github.com/Xalitoria/xali-chat/blob/main/LICENSE))
- **Maven Repository**: [maven.xali.host/releases](https://maven.xali.host/releases) (`net.xalitoria.chat:api`)
- **Documentation**: [PaperMC Docs](https://docs.papermc.io/paper/), [Velocity Docs](https://docs.papermc.io/velocity/), [Adventure MiniMessage](https://docs.advntr.dev/minimessage/format.html), [PlaceholderAPI Wiki](https://wiki.placeholderapi.com/), [DiscordSRV Ascension](https://github.com/DiscordSRV/Ascension), [Plan Wiki](https://github.com/plan-player-analytics/Plan/wiki)
