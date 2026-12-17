# Troubleshooting

Common problems and clear fixes for XaliChat proxy relays, Redis sync, interactive chat, DiscordSRV previews, databases, Plan logs, formatting, and command conflicts.

> [!TIP]
> Set `debug: true` in `plugins/XaliChat/config.yml` (Paper) or `plugins/xalichat/config.yml` (Velocity) and reload to see detailed logs for chat formatting, permissions, proxy relay messages, Redis sync, Discord embeds, and nicknames.

## Startup and Required Dependencies

### XaliChat Does Not Enable on Paper or Folia

**Why this happens:**
XaliChat requires **PlaceholderAPI** and **SignedVelocity** on every Paper/Folia server (plus Java 25 and Paper/Folia `26.1+`). If either plugin is missing or failed to load, Paper refuses to enable XaliChat.

**How to fix it:**
- Put both [PlaceholderAPI](https://hangar.papermc.io/HelpChat/PlaceholderAPI) and [SignedVelocity](https://modrinth.com/plugin/signedvelocity) into `plugins/` alongside `xali-chat-<version>-paper.jar`, then restart.
- Check the startup console log for missing-dependency or Java-version errors.

## Proxy Relay, Global Commands, and Cross-Server `/msg`

### `/xgbroadcast` or `/xgannounce` Only Runs Locally (or Says Nobody Is Online)

**Why this happens:**
- **Runs locally with a warning**: Velocity modern forwarding is off in `config/paper-global.yml`, so XaliChat treats the server as standalone and falls back to local-only.
- **Reports nobody is online to carry the message**: Modern forwarding is on, but the sending server has zero online players. Minecraft plugin messages need at least one online player to carry them to Velocity.
- **Nothing arrives on other servers**: `xali-chat-<version>-velocity.jar` is not installed on Velocity, the forwarding secrets do not match, target servers have no online players, or host clocks are more than 60 seconds apart (causing Velocity to drop signed packets).

**How to fix it:**
- Install `xali-chat-<version>-velocity.jar` into Velocity's `plugins/` folder and restart Velocity.
- Match your forwarding secret in `velocity.toml` (`player-info-forwarding-mode = "modern"`, `forwarding-secret-file = "forwarding.secret"`, or `VELOCITY_FORWARDING_SECRET`) and `config/paper-global.yml` (`proxies.velocity.enabled: true`, `proxies.velocity.secret`), then restart both.
- Run global commands from a server with at least one online player. To sync `announcements.yml` to empty servers, turn on [Redis](Configuration#redis).
- Sync system clocks on Velocity and every Paper host using NTP (automatic network clock sync, such as Linux's `chrony` or `systemd-timesyncd` service).

### Cross-Server `/msg` Says a Player Is Offline

**Why this happens:**
1. `cross-server-messages` is `false` on one of the Paper servers, or Velocity's `cross-server-messages` settings exclude one of the servers.
2. The target player is vanished in SuperVanish or PremiumVanish and hidden from the sender.

**How to fix it:**
- Set `cross-server-messages: true` on both Paper servers and check Velocity's server filter:

  **File:** `plugins/xalichat/config.yml`
  ```yaml
  cross-server-messages:
    enable: true
    servers: []
  ```

- Run `/xalichat reload` on Paper and `/xalichatv reload` on Velocity.
- For vanished targets, grant the vanish-see permission (`pv.see.level<n>` for PremiumVanish, then rejoin after changing vanish levels).

## Redis and Announcements

### Announcements Do Not Reach a Server

**Why this happens:**
1. `redis.enable` is `false`, or `host`, `port`, login details, or `prefix` do not match between Paper and Velocity.
2. The announcement's `servers` filter does not match `database.server-name` and `velocity.toml`.
3. `announcements.yml` was saved, but the server was never reloaded (saving syncs over Redis, while running timers update only on reload).
4. The file has a YAML syntax mistake (the console logs `announcements.yml doesn't parse`).

**How to fix it:**
- Match your `redis` blocks across Velocity and all Paper servers, and match `database.server-name` to `velocity.toml`.
- Fix any YAML syntax errors (the last working copy is saved in `announcements.yml.bak`).
- Run `/xalichatv greload` on Velocity or `/xalichat reload` on Paper.

### Deleted Announcements Come Back After a Redis Restart

**Why this happens:**
Redis restarted without disk persistence, so an offline server re-uploaded its old file when it reconnected — or `announcements.yml` was copied without `announcements.state.json`.

**How to fix it:**
- Enable AOF persistence (append-only file logging, where `appendfsync everysec` writes changes to disk every second) or RDB snapshots (periodic full backups) on a persistent disk in Redis:

  **File:** `redis.conf`
  ```conf
  appendonly yes
  appendfsync everysec
  ```

- Always keep `announcements.state.json` beside `announcements.yml`.

## Interactive Chat and DiscordSRV-Ascension

### `[item]`, `[inv]`, `[ender]`, or `[ping]` Stay as Plain Text

**Why this happens:**
1. The player is missing the tag permission (`xalichat.interactive.item`, `.inventory`, `.ender`, `.ping`, or your custom `permission`).
2. The player's main hand is empty (`[item]`), or the tag is disabled or has an empty `placeholders` list.
3. The player sent `[inv]` or `[ender]` in a cross-server `/msg`. Inventory snapshots only live on the sender's server, so `[inv]` and `[ender]` stay plain text across servers (`[item]`, `[ping]`, and custom tags still expand).
4. Two enabled tags share the same trigger word (built-in tags beat custom ones; check reload warnings).

**How to fix it:**
- Grant the needed permission:

  ```text
  /lp group default permission set xalichat.interactive.item true
  ```

- Check `interactive-chat` in `plugins/XaliChat/config.yml` and run `/xalichat reload`.

### Clicking `[Inventory]` or `[Ender Chest]` Says `"That preview has expired."` or Will Not Open

**Why this happens:**
1. Snapshots automatically expire after **15 minutes**, after **200** newer snapshots are created, or when the server restarts.
2. Private message `/xview` snapshots can only be opened by the **sender and recipient**. Staff watching through SocialSpy see the chat line, not the inventory snapshot.

**How to fix it:**
Ask the player to send `[inv]` or `[ender]` again to create a fresh snapshot. If you are viewing a private message through SocialSpy, this block is intentional.

### DiscordSRV PNG Item Previews Do Not Appear

**Why this happens:**
1. Legacy DiscordSRV 1.x is installed instead of **DiscordSRV-Ascension (3.0)**.
2. `discord.interactive-embeds` or `discord.download-assets` is `false`, or the server cannot reach the internet to cache `plugins/XaliChat/assets/<version>-client.jar`.
3. `discord.resource-pack` points to a missing zip file.

**How to fix it:**
- Make sure **DiscordSRV-Ascension 3.0** is installed and verify `plugins/XaliChat/config.yml`:

  **File:** `plugins/XaliChat/config.yml`
  ```yaml
  discord:
    interactive-embeds: true
    download-assets: true
    resource-pack: ""
  ```

- Run `/xalichat reload` while connected to the internet once so vanilla textures can download.

## Database and Logging

### Database Setup Fails on MariaDB 11

**Why this happens:**
`database.type` is set to `"mysql"` instead of `"mariadb"`. The MySQL driver cannot read MariaDB 11 table metadata and fails on startup.

**How to fix it:**
Set `database.type: "mariadb"` on both Paper and Velocity, then restart:

**File:** `plugins/XaliChat/config.yml`
```yaml
database:
  type: "mariadb"
```

### Logs Appear in `latest.log` as `CHATLOG|...` or `CMDLOG|...`

**Why this happens:**
`logging.chat.database` or `logging.commands.database` is `false`, or a database error triggered the server-log fallback. (Note: `/chatlog` only reads `CHATLOG|...` text lines when `logging.chat.database` is `false`, not during a database outage.)

**How to fix it:**
Check the console for database connection errors and confirm database logging is turned on:

**File:** `plugins/XaliChat/config.yml`
```yaml
logging:
  chat:
    database: true
  commands:
    database: true
```

### Velocity Fails to Read Logs After an Upgrade (Missing Column Error)

**Why this happens:**
Velocity tried to read the log tables before any upgraded Paper server updated the schema (the database's table layout and columns). Velocity only has read-only access and never alters tables.

**How to fix it:**
Start at least one upgraded Paper server first so it updates the database tables, then start or reload Velocity.

## Plan Web UI (`/xalichat`)

### `/xalichat` Returns 403 Forbidden or Refuses Access

**Why this happens:**
A `403 Forbidden` error means Plan blocked your request. Plan web login is turned off, or your Plan web account is missing `xalichat.log` (or `xalichat.messages` for private messages).

**How to fix it:**
Enable Plan web login and grant `xalichat.log` (and `xalichat.messages` if needed) in **Plan's web permissions**, not LuckPerms.

### `/xalichat` Returns 404 or Shows Logs From Every Server

**Why this happens:**
1. A `404` error means the web page was not found. On a standalone Paper server, `plan.enable` or `plan.page` may be `false`. Behind Velocity, if Plan's web server runs on Velocity, Paper's `/xalichat` page is inactive and Velocity must serve it instead.
2. `database.server-name` does not match Plan's server name, so per-server filtering cannot match the server.

**How to fix it:**
- **Standalone Paper (Plan web server on Paper)**: Set `plan.enable: true` and `plan.page: true` in `plugins/XaliChat/config.yml`, then restart Paper.
- **Velocity network (Plan web server on Velocity)**: Install `xali-chat-<version>-velocity.jar` on Velocity, set `plan.page: true`, and point Velocity's `database` block at XaliChat's database (not Plan's database).
- Match `database.server-name` in `plugins/XaliChat/config.yml` to Plan's server name and `velocity.toml`, then restart.

## Formatting, Permissions, and Spying

### `<click>`, `<hover>`, or `<newline>` Tags Are Stripped Even With `*` or `xalichat.*`

**Why this happens:**
Risky MiniMessage tags ignore all wildcards (`*`, `xalichat.*`, `<prefix>.tag.*`) on purpose to keep chat safe.

**How to fix it:**
Grant each exact permission node individually (or be an operator without a `false` override), or grant `<prefix>.link` for automatic clickable links:

```text
/lp group admin permission set xalichat.format.global.tag.hover true
/lp group vip permission set xalichat.format.global.link true
```

### CMI Gradients (`{#a0a>}text{#fff<}`) Lose Their Color in `/broadcast`

**Why this happens:**
Broadcasts and announcements both support CMI gradients. However, `/xbroadcast` and `/xgbroadcast` expand `{#a0a>}...{#fff<}` into per-character hex color tags before checking permissions, so a sender with only `xalichat.format.broadcast.gradient` (and not `.color`) has those colors stripped. Announcements run without a sender permission check and always keep CMI gradients.

**How to fix it:**
Grant `xalichat.format.broadcast.color` to broadcast senders (and keep `.gradient` if you also want them to use MiniMessage `<gradient:...>` tags):

```text
/lp group admin permission set xalichat.format.broadcast.color true
```

### Staff Cannot See Another Player's Commands or Private Messages in Spy

**Why this happens:**
The target player (or either person in a private message) has a higher spy priority (`xalichat.admin.spy.command.<n>`, `xalichat.admin.spy.social.<n>`, or operator/wildcard priority) than the staff member.

**How to fix it:**
Compare both players' priority permissions for that spy. Remember that `xalichat.admin.spy.*` gives operator-level priority that outranks all numbered groups.

## Command Conflicts, Offline Proxy, and Packet Plugins

### Another Plugin Owns `/msg`, `/reply`, or `/nick` — or XaliChat Took a Command Another Plugin Needs

**Why this happens:**
XaliChat claims plain aliases automatically on startup unless you disable them in `command-overrides`.

**How to fix it:**
- To leave plain aliases to another plugin, set them to `false` and restart (`x`-prefixed commands and `/xalichat <subcommand>` keep working):

  **File:** `plugins/XaliChat/config.yml`
  ```yaml
  command-overrides:
    nickname: false
    message: false
  ```

- If another plugin loads later and overrides a plain command, use the `x`-prefixed version (`/xreply`, `/xnick`) or `/xalichat <subcommand>`, or adjust plugin load order.

### Velocity Plugin Fails to Start Offline

**Why this happens:**
Velocity downloads its runtime libraries into `plugins/xalichat/libraries/` on its first startup.

**How to fix it:**
Start Velocity once with internet access so Velocity can download and verify the required libraries into `plugins/xalichat/libraries/`. Later starts work completely offline.

### Packet Plugin Conflict (PacketEvents or ProtocolLib)

**Why this happens:**
`protocolor` modifies outgoing chat, scoreboard, title, and item packets, which can occasionally clash with another plugin editing the same packets.

**How to fix it:**
Turn off `protocolor` and run `/xalichat reload` (PacketEvents or ProtocolLib can stay installed):

**File:** `plugins/XaliChat/config.yml`
```yaml
protocolor: false
```
