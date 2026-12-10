# Public API

The `chat/api` artifact (`net.xalitoria.chat:api`) exposes XaliChat's private message gate (`PrivateMessageGate`) and cross-server player visibility (`NetworkPlayers`) through Bukkit's `ServicesManager`.

> [!NOTE]
> `chat/api` is bundled inside `xali-chat-<version>-paper.jar` and uses **only JDK and Bukkit/Paper types** in its public signatures — never Kotlin stdlib or third-party types — preventing classloader conflicts for both Java and Kotlin plugins.

## Dependency Setup

Declare `net.xalitoria.chat:api` as `compileOnly` (Gradle) or `provided` (Maven) so it is never shaded into your plugin jar.

### Gradle (Kotlin DSL)

**File:** `build.gradle.kts`
```kotlin
repositories {
    maven("https://maven.xali.host/releases")
}

dependencies {
    compileOnly("net.xalitoria.chat:api:1.8.0")
}
```

### Gradle (Groovy DSL)

**File:** `build.gradle`
```groovy
repositories {
    maven { url = uri("https://maven.xali.host/releases") }
}

dependencies {
    compileOnly "net.xalitoria.chat:api:1.8.0"
}
```

### Maven

**File:** `pom.xml`
```xml
<repositories>
    <repository>
        <id>xalitoria-releases</id>
        <url>https://maven.xali.host/releases</url>
    </repository>
</repositories>

<dependencies>
    <dependency>
        <groupId>net.xalitoria.chat</groupId>
        <artifactId>api</artifactId>
        <version>1.8.0</version>
        <scope>provided</scope>
    </dependency>
</dependencies>
```

### Plugin Descriptor

Declare XaliChat with `join-classpath: true` so Paper exposes `net.xalitoria.chat.*` to your plugin:

**File:** `paper-plugin.yml`
```yaml
dependencies:
  server:
    XaliChat:
      load: BEFORE
      required: false
      join-classpath: true
```

When XaliChat is optional, isolate `net.xalitoria.chat.*` references inside a hook class loaded only after `server.pluginManager.isPluginEnabled("XaliChat")` returns `true`.

## `PrivateMessageGate`

```kotlin
package net.xalitoria.chat

import org.bukkit.entity.Player
import java.util.UUID

fun interface PrivateMessageGate {
    fun allows(sender: UUID?, receiver: Player): Boolean
}
```

Register an implementation in `ServicesManager` to permit or deny local and proxy-relayed `/msg` and `/reply` deliveries to players on this server.

### Contract and Threading

- **Unanimous approval**: Delivery proceeds only if every registered gate returns `true`. Any `false` cancels delivery and sends `commands.message.declined` (`"{player} isn't accepting messages from you."`) to the sender.
- **`sender`**: Sender's `UUID`, or `null` for console/non-player senders.
- **Bypass**: Senders holding `xalichat.bypass.message.ignore` bypass all gates.
- **Thread safety**: `allows` runs synchronously on the server/owning thread for every PM. Never perform database, network, or blocking I/O inside `allows`; read from an in-memory cache (such as a `ConcurrentHashMap` populated on join).
- **Lifecycle**: Bukkit unregisters the service automatically when your plugin disables.

### Kotlin Example

```kotlin
import net.xalitoria.chat.PrivateMessageGate
import org.bukkit.plugin.Plugin
import org.bukkit.plugin.ServicePriority

class XaliChatHook(private val plugin: Plugin, private val friends: FriendCache) {
    fun register() {
        plugin.server.servicesManager.register(
            PrivateMessageGate::class.java,
            PrivateMessageGate { sender, receiver ->
                sender == null || friends.canMessage(sender, receiver.uniqueId)
            },
            plugin,
            ServicePriority.Normal,
        )
    }
}
```

### Java Example

```java
import net.xalitoria.chat.PrivateMessageGate;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.ServicePriority;

public final class XaliChatHook {
    public static void register(Plugin plugin, FriendCache friends) {
        PrivateMessageGate gate = (sender, receiver) ->
            sender == null || friends.canMessage(sender, receiver.getUniqueId());
        plugin.getServer().getServicesManager().register(
            PrivateMessageGate.class,
            gate,
            plugin,
            ServicePriority.Normal
        );
    }
}
```

## `NetworkPlayers`

```kotlin
package net.xalitoria.chat

import org.bukkit.entity.Player

fun interface NetworkPlayers {
    fun isOnline(name: String, viewer: Player?): Boolean
}
```

XaliChat registers a `NetworkPlayers` service on startup. `isOnline(name, viewer)` checks whether a player is online anywhere behind Velocity (from the latest relay snapshot) and visible to `viewer` (respecting SuperVanish and PremiumVanish).

- Pass `null` for `viewer` for console or non-player callers.
- On standalone servers (or before Velocity's first update), `NetworkPlayers` falls back to local online players.

### Kotlin Example

```kotlin
import net.xalitoria.chat.NetworkPlayers
import org.bukkit.Bukkit
import org.bukkit.entity.Player

fun isPlayerOnlineOnNetwork(targetName: String, viewer: Player?): Boolean {
    val provider = Bukkit.getServicesManager().load(NetworkPlayers::class.java)
    return if (provider != null) {
        provider.isOnline(targetName, viewer)
    } else {
        Bukkit.getPlayerExact(targetName)?.let { viewer == null || viewer.canSee(it) } ?: false
    }
}
```

### Java Example

```java
import net.xalitoria.chat.NetworkPlayers;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

public final class NetworkLookup {
    public static boolean isOnline(String targetName, Player viewer) {
        NetworkPlayers provider = Bukkit.getServicesManager().load(NetworkPlayers.class);
        if (provider != null) {
            return provider.isOnline(targetName, viewer);
        }
        Player local = Bukkit.getPlayerExact(targetName);
        return local != null && (viewer == null || viewer.canSee(local));
    }
}
```

## Folia Compatibility Notes

- XaliChat never uses the Bukkit scheduler; player operations run on the owning entity/region scheduler and global tasks run on the global region scheduler.
- `NetworkPlayers.isOnline` reads a thread-safe snapshot of proxy and local players and is safe to call from entity/region threads.
- Keep `PrivateMessageGate.allows` lock-free or backed by thread-safe in-memory collections so concurrent Folia region threads never stall.
