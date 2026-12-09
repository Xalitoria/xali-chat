# Troubleshooting

Turn on `debug: true` in `plugins/XaliChat/config.yml` (Paper) or `plugins/xalichat/config.yml` (Velocity) and reload to see detailed diagnostics for chat rendering, permissions, proxy relay frames, Redis sync, interactive embeds, and nickname backends.

## Proxy Relay, Global Commands, and Cross-Server `/msg`

### `/xgbroadcast` or `/xgannounce` runs on this server only (or says nobody is online)

- **Cause 1 — Missing forwarding secret or proxy plugin**: Paper could not read `proxies.velocity.secret` (or `proxies.velocity.enabled` is `false` in `config/paper-global.yml`), or Velocity is missing `xali-chat-<version>-velocity.jar` / `forwarding.secret`.
  - **Fix**: Verify `player-info-forwarding-mode = "modern"` and `forwarding-secret-file` in `velocity.toml` (or `VELOCITY_FORWARDING_SECRET`), confirm `proxies.velocity.enabled: true` and the identical secret in `config/paper-global.yml`, and restart.
- **Cause 2 — Empty server**: Plugin messages on `xalichat:main` require at least one online player on the sending server (and on each target server) to carry the packet.
  - **Fix**: Run global commands from a server with at least one online player. For announcements that must sync to empty servers, enable [Redis](Configuration#redis).
- **Cause 3 — Clock skew > 60 seconds**: Every `SIGNED` frame includes a UTC timestamp rejected if more than 60 seconds off (`MAX_SKEW_MILLIS`). Velocity logs `Dropped a message from <server> with a missing or wrong signature`.
  - **Fix**: Synchronize system clocks across Velocity and all Paper hosts using NTP (`chrony` or `systemd-timesyncd`).

### Cross-server `/msg` reports a player as offline

- **Cause 1 — Cross-server messaging disabled or server filtered**: `cross-server-messages` is `false` in either server's `config.yml`, or `cross-server-messages.enable` / `cross-server-messages.servers` in Velocity's `plugins/xalichat/config.yml` excludes either the sender's or receiver's server.
  - **Fix**: Enable `cross-server-messages` on both Paper servers and verify both server names match `cross-server-messages.servers` (or leave it `[]` for all servers).
- **Cause 2 — Target is vanished**: SuperVanish or PremiumVanish hides vanished targets from viewers who lack permission or sufficient see-level.
  - **Fix**: Grant the appropriate vanish see permission (`pv.see.level<n>` for PremiumVanish; note real PremiumVanish requires a rejoin after level changes).

## Redis & Announcements

### Announcements do not reach a server

1. Verify `redis.enable: true` with identical `host`, `port`, credentials, and `prefix` in **both** the server's `plugins/XaliChat/config.yml` and Velocity's `plugins/xalichat/config.yml`.
2. Confirm the announcement's `servers` list matches the server's name in `velocity.toml` **and** that `database.server-name` in the server's `config.yml` uses the exact same name.
3. Remember that saving `announcements.yml` syncs the file, but **timers only update after `/xalichat reload` or `/xalichatv greload`**.
4. Check the server console for `Redis is off (redis.enable in config.yml)` or `Dropped an update from Redis: announcements.yml doesn't parse` (fix invalid YAML; the last valid file is backed up in `announcements.yml.bak`).

### Deleted announcements reappear after a Redis restart

- **Cause**: Redis restarted without persistence, so an offline server re-uploaded its local copy upon reconnecting, or `announcements.yml` was copied without `announcements.state.json`.
- **Fix**: Enable AOF persistence (`appendonly yes`, `appendfsync everysec`) or RDB snapshots on a persistent volume in Redis/Valkey, and always keep `announcements.state.json` alongside `announcements.yml`.

## Interactive Chat & DiscordSRV-Ascension

### `[item]`, `[inv]`, `[ender]`, or `[ping]` stay as plain text

- **Cause 1 — Missing permission**: Players need `xalichat.interactive.item`, `.inventory`, `.ender`, `.ping`, or the `permission` configured on a `custom` entry.
- **Cause 2 — Empty hand or disabled config**: `[item]` does not expand when the player's main hand is empty; an empty `placeholders` list or `enable: false` disables that token type.
- **Cause 3 — Cross-server private message**: `inventory` and `ender-chest` snapshots stay literal in cross-server `/msg` because `/xview` snapshots exist only on the sender's server. (`item`, `ping`, and `custom` do expand across servers.)
- **Cause 4 — Duplicate placeholder**: If the same literal is listed under multiple types, the first enabled built-in type wins (check startup/reload warnings).

### Clicking `[Inventory]` or `[Ender Chest]` says `"That preview has expired."`

- **Cause**: XaliChat retains the 200 most recent snapshots in memory; older snapshots or snapshots from before a server restart are evicted.

### DiscordSRV interactive PNG embeds do not appear

- **Cause 1 — Wrong DiscordSRV version**: XaliChat integrates with **DiscordSRV-Ascension (3.0)**, not legacy DiscordSRV 1.x.
- **Cause 2 — Config or asset download**: Check `discord.interactive-embeds: true` and `discord.download-assets: true` in `plugins/XaliChat/config.yml`. The server needs outbound internet access once to cache `plugins/XaliChat/assets/<version>-client.jar`.
- **Cause 3 — Custom resource pack not found**: If `discord.resource-pack` is set, verify the file exists (check console for `Configured discord.resource-pack not found`). Leave it empty to use Nexo's live pack or auto-detect Nexo/Oraxen/ItemsAdder zips.

## Database & Logging

### Schema initialization fails on MariaDB 11

- **Symptom**: Errors mentioning `INFORMATION_SCHEMA` metadata when connecting to MariaDB.
- **Cause**: `database.type` is set to `"mysql"` instead of `"mariadb"`.
- **Fix**: Set `database.type: "mariadb"` in `config.yml` and restart.

### Logs appear in `latest.log` as `CHATLOG|...` / `CMDLOG|...` instead of the database

- **Cause**: `logging.chat.database` or `logging.commands.database` is `false`, or a database write failed/timed out and triggered the console fallback.
- **Fix**: Confirm both keys are `true` and inspect the server log for database connection errors.

### Velocity fails to read logs after an upgrade (`priority` column missing)

- **Cause**: Velocity was upgraded and queried the log tables before any Paper server started to run schema migrations.
- **Fix**: Upgrade and start at least one Paper server first so `MigrationUtils` adds new columns (such as `priority`, `version`, and `seen`), then start or reload Velocity.

## Plan Web UI (`/xalichat`)

### `/xalichat` returns 403 Forbidden or refuses access

- **Cause**: Plan web login is disabled, or the Plan web account lacks `xalichat.log` (or `xalichat.messages` for private messages).
- **Fix**: Enable Plan's web authentication and assign the Plan web permission `xalichat.log` (and `xalichat.messages` if desired) to staff web accounts. Remember these are **Plan web permissions**, not Bukkit/LuckPerms permissions.

### `/xalichat` returns 404 or server card shows all servers' logs

- **Cause 1 — Plan web server runs on Velocity**: On a proxy network, Plan on Paper disables its web server, so Paper's `/xalichat` route is unreachable.
  - **Fix**: Install `xali-chat-<version>-velocity.jar` on Velocity, set `plan.page: true`, and configure Velocity's `database` section to point at XaliChat's shared database (not Plan's database).
- **Cause 2 — Server name mismatch**: A server's `database.server-name` does not match the name Plan knows that server by (case-insensitive), preventing per-server filtering and version reporting.
  - **Fix**: Set `database.server-name` in `plugins/XaliChat/config.yml` to match Plan's server name and `velocity.toml`.

## Formatting, Permissions, & Spying

### `<click>`, `<hover>`, or `<newline>` tags are stripped even with `*` or `xalichat.*`

- **Cause**: Risky MiniMessage tags ignore all wildcards (`*`, `xalichat.*`, `<prefix>.tag.*`) by design.
- **Fix**: Grant each exact node individually (for example `xalichat.format.global.tag.hover`) or be an operator without an explicit `false` override. For automatic clickable URLs without raw `<click>` tags, grant `<prefix>.link` instead.

### CMI gradients (`{#a0a>}text{#fff<}`) appear literally in `/broadcast` or announcements

- **Cause**: Broadcasts and announcements use `Colorizer`, which does not parse CMI gradient syntax.
- **Fix**: Use MiniMessage gradients (`<gradient:#a0a:#fff>text</gradient>`).

### Staff cannot see another player's commands or PMs in `/commandspy` or `/socialspy`

- **Cause**: The target (or either party in a PM) has a higher spy priority (`xalichat.admin.spy.command.<n>` / `xalichat.admin.spy.social.<n>`, or operator/wildcard priority) than the spying staff member.
- **Fix**: Check each player's effective priority nodes for that specific spy. Note that `xalichat.admin.spy.*` grants operator-level priority.

## Command Conflicts, Offline Proxy, & Packet Plugins

### Another plugin (EssentialsX, CMI, vanilla) owns `/msg`, `/reply`, or `/nick`—or XaliChat took over a label you wanted another plugin to keep

- **Keeping XaliChat in charge**: XaliChat automatically claims plain aliases at startup. If another plugin registers later, use the `x`-prefixed form (`/xreply`, `/xnick`) or `/xalichat <subcommand>`, or adjust plugin load order.
- **Yielding plain aliases to another plugin**: Set the command's entry under `command-overrides` in `plugins/XaliChat/config.yml` (for example `command-overrides.nickname: false` or `command-overrides.message: false`) and restart.

### Velocity plugin fails to start offline

- **Cause**: Velocity downloads its runtime libraries into `plugins/xalichat/libraries/` on its first start.
- **Fix**: Start the proxy once with internet access so the libraries download and verify; subsequent restarts work offline.

### Suspected packet plugin conflict (PacketEvents / ProtocolLib)

- **Fix**: Set `protocolor: false` in `plugins/XaliChat/config.yml` and run `/xalichat reload` to unregister XaliChat's packet listeners without uninstalling PacketEvents or ProtocolLib.
