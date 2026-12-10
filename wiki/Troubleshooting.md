# Troubleshooting

> [!TIP]
> Enable `debug: true` in `plugins/XaliChat/config.yml` (Paper) or `plugins/xalichat/config.yml` (Velocity) and reload to log detailed diagnostics for chat rendering, permissions, proxy relay frames, Redis sync, Discord embeds, and nicknames.

## Proxy Relay, Global Commands, and Cross-Server `/msg`

### `/xgbroadcast` or `/xgannounce` runs locally only (or reports nobody online)

- **Cause**:
  1. Velocity modern forwarding is disabled or secrets mismatch between Velocity and Paper, or `xali-chat-<version>-velocity.jar` is missing.
  2. The sending or target server has no online players (`xalichat:main` requires at least one online player to carry plugin messages).
  3. Host clocks differ by more than 60 seconds, causing Velocity to log `Dropped a message from <server> with a missing or wrong signature`.
- **Fix**:
  - Match secrets in `velocity.toml` (`player-info-forwarding-mode = "modern"`, `forwarding-secret-file = "forwarding.secret"`, or `VELOCITY_FORWARDING_SECRET`) and `config/paper-global.yml` (`proxies.velocity.enabled: true`, `proxies.velocity.secret`), then restart.
  - Run global commands from a server with at least one online player. To sync announcements to empty servers, enable [Redis](Configuration#redis).
  - Synchronize host clocks with NTP (`chrony` or `systemd-timesyncd`).

### Cross-server `/msg` reports a player as offline

- **Cause**:
  1. `cross-server-messages` is `false` on either Paper server, or Velocity's `cross-server-messages.enable` / `cross-server-messages.servers` excludes either server.
  2. The target is vanished in SuperVanish or PremiumVanish and hidden from the sender.
- **Fix**:
  - Set `cross-server-messages: true` on both Paper servers and check Velocity's filter:

    **File:** `plugins/xalichat/config.yml`
    ```yaml
    cross-server-messages:
      enable: true
      servers: []
    ```
  - Reload with `/xalichat reload` and `/xalichatv reload`.
  - For vanished targets, grant the vanish-see permission (`pv.see.level<n>` for PremiumVanish; rejoin after changing levels).

## Redis and Announcements

### Announcements do not reach a server

- **Cause**:
  1. `redis.enable` is `false`, or `host`, `port`, credentials, or `prefix` differ between Paper and Velocity.
  2. The announcement's `servers` filter does not match `database.server-name` and `velocity.toml`.
  3. `announcements.yml` was saved without reloading (saving syncs over Redis; timers update only on reload).
  4. Invalid YAML (`Dropped an update from Redis: announcements.yml doesn't parse`).
- **Fix**:
  - Match `redis` blocks on Velocity and Paper, and match `database.server-name` to `velocity.toml`.
  - Repair broken YAML (last valid copy is kept in `announcements.yml.bak`).
  - Run `/xalichatv greload` on Velocity or `/xalichat reload` on Paper.

### Deleted announcements reappear after a Redis restart

- **Cause**: Redis restarted without persistence, allowing an offline server to re-upload its local file on reconnect, or `announcements.yml` was copied without `announcements.state.json`.
- **Fix**:
  - Enable AOF persistence (or RDB snapshots) on a persistent volume:

    **File:** `redis.conf`
    ```conf
    appendonly yes
    appendfsync everysec
    ```
  - Always keep `announcements.state.json` alongside `announcements.yml`.

## Interactive Chat and DiscordSRV-Ascension

### `[item]`, `[inv]`, `[ender]`, or `[ping]` stay as plain text

- **Cause**:
  1. Missing token permission (`xalichat.interactive.item`, `.inventory`, `.ender`, `.ping`, or custom `permission`).
  2. Main hand is empty (`[item]`), or the token is disabled / has an empty `placeholders` list.
  3. Sent in a cross-server `/msg`: `[inv]` and `[ender]` stay literal across servers because `/xview` snapshots live only on the sender's server (`[item]`, `[ping]`, and custom tokens expand normally).
  4. Duplicate literal across multiple enabled token types (built-in tokens win; check reload warnings).
- **Fix**:
  - Grant the required permission:
    ```text
    /lp group default permission set xalichat.interactive.item true
    ```
  - Verify `interactive-chat` in `plugins/XaliChat/config.yml` and run `/xalichat reload`.

### Clicking `[Inventory]` or `[Ender Chest]` shows `"That preview has expired."`

- **Cause**: Only the 200 newest snapshots remain in memory, and all snapshots clear on restart.
- **Fix**: Send `[inv]` or `[ender]` again to capture a fresh snapshot.

### DiscordSRV interactive PNG embeds do not appear

- **Cause**:
  1. Legacy DiscordSRV 1.x is installed instead of **DiscordSRV-Ascension (3.0)**.
  2. `discord.interactive-embeds` or `discord.download-assets` is `false`, or the server lacks outbound internet access to cache `plugins/XaliChat/assets/<version>-client.jar`.
  3. `discord.resource-pack` points to a missing file (`Configured discord.resource-pack not found`).
- **Fix**:
  - Verify DiscordSRV-Ascension 3.0 is installed and check `plugins/XaliChat/config.yml`:

    **File:** `plugins/XaliChat/config.yml`
    ```yaml
    discord:
      interactive-embeds: true
      download-assets: true
      resource-pack: ""
    ```
  - Run `/xalichat reload` with internet access once to cache vanilla assets.

## Database and Logging

### Schema initialization fails on MariaDB 11

- **Cause**: `database.type` is set to `"mysql"` instead of `"mariadb"`; MySQL Connector/J cannot read MariaDB 11 `INFORMATION_SCHEMA` metadata.
- **Fix**: Set `database.type: "mariadb"` on Paper and Velocity, then restart:

  **File:** `plugins/XaliChat/config.yml`
  ```yaml
  database:
    type: "mariadb"
  ```

### Logs appear in `latest.log` as `CHATLOG|...` / `CMDLOG|...` instead of the database

- **Cause**: `logging.chat.database` or `logging.commands.database` is `false`, or a database write failed and triggered the log-file fallback.
- **Fix**: Check console for database errors and confirm database logging is enabled:

  **File:** `plugins/XaliChat/config.yml`
  ```yaml
  logging:
    chat:
      database: true
    commands:
      database: true
  ```

### Velocity fails to read logs after an upgrade (`priority` column missing)

- **Cause**: Velocity queried the tables before any upgraded Paper server ran schema migrations. Velocity uses read-only access and never alters tables.
- **Fix**: Start at least one upgraded Paper server first so migrations add new columns (`priority`, `version`, `seen`), then start or reload Velocity.

## Plan Web UI (`/xalichat`)

### `/xalichat` returns 403 Forbidden or refuses access

- **Cause**: Plan web login is disabled, or the Plan web account lacks `xalichat.log` (or `xalichat.messages` for private messages).
- **Fix**: Enable Plan web login and grant `xalichat.log` (and `xalichat.messages` if desired) in **Plan's web permissions** (not LuckPerms).

### `/xalichat` returns 404 or server card shows all servers' logs

- **Cause**:
  1. On a Velocity network, Plan's web server runs on Velocity, so Paper's `/xalichat` route is inactive.
  2. `database.server-name` does not match Plan's server name, preventing per-server filtering and version reporting.
- **Fix**:
  - Install `xali-chat-<version>-velocity.jar` on Velocity, set `plan.page: true`, and point Velocity's `database` block at XaliChat's database (not Plan's database).
  - Match `database.server-name` in `plugins/XaliChat/config.yml` to Plan's server name and `velocity.toml`, then restart.

## Formatting, Permissions, and Spying

### `<click>`, `<hover>`, or `<newline>` tags are stripped even with `*` or `xalichat.*`

- **Cause**: Risky MiniMessage tags ignore all wildcards (`*`, `xalichat.*`, `<prefix>.tag.*`) by design.
- **Fix**: Grant each exact node individually (or be an operator without a `false` override), or grant `<prefix>.link` for automatic clickable URLs:
  ```text
  /lp group admin permission set xalichat.format.global.tag.hover true
  /lp group vip permission set xalichat.format.global.link true
  ```

### CMI gradients (`{#a0a>}text{#fff<}`) appear literally in `/broadcast` or announcements

- **Cause**: Broadcasts and announcements use `Colorizer`, which does not parse `{#a0a>}` CMI gradient syntax.
- **Fix**: Use MiniMessage gradients:
  ```text
  /xbroadcast <gradient:#a0a:#fff>Server event starting now!</gradient>
  ```

### Staff cannot see another player's commands or PMs in `/commandspy` or `/socialspy`

- **Cause**: The target (or either PM participant) has a higher spy priority (`xalichat.admin.spy.command.<n>`, `xalichat.admin.spy.social.<n>`, or operator/wildcard priority) than the spying staff member.
- **Fix**: Compare both players' effective priority nodes for that spy. Note that `xalichat.admin.spy.*` grants operator-level priority outranking all numbered nodes.

## Command Conflicts, Offline Proxy, and Packet Plugins

### Another plugin owns `/msg`, `/reply`, or `/nick` — or XaliChat claimed a label another plugin needs

- **Cause**: XaliChat claims plain aliases automatically at startup unless disabled in `command-overrides`.
- **Fix**:
  - To yield plain aliases to another plugin, set them to `false` and restart (`x`-prefixed labels and `/xalichat <subcommand>` stay active):

    **File:** `plugins/XaliChat/config.yml`
    ```yaml
    command-overrides:
      nickname: false
      message: false
    ```
  - If another plugin loads later and overrides a plain alias, use the `x`-prefixed form (`/xreply`, `/xnick`) or `/xalichat <subcommand>`, or adjust load order.

### Velocity plugin fails to start offline

- **Cause**: Velocity downloads runtime libraries into `plugins/xalichat/libraries/` on first start.
- **Fix**: Start Velocity once with internet access to populate and verify `plugins/xalichat/libraries/`; later starts work offline.

### Suspected packet plugin conflict (PacketEvents / ProtocolLib)

- **Cause**: `protocolor` packet listeners may conflict with another plugin modifying the same packets.
- **Fix**: Disable `protocolor` and run `/xalichat reload` (PacketEvents/ProtocolLib can stay installed):

  **File:** `plugins/XaliChat/config.yml`
  ```yaml
  protocolor: false
  ```
