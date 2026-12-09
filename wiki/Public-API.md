# Public API

The `chat/api` artifact (`net.xalitoria.chat:api`) lets other Paper/Folia plugins integrate with XaliChat's private message delivery and network-wide player visibility through Bukkit's `ServicesManager`.

> [!NOTE]
> `chat/api` is shaded into `xali-chat-<version>-paper.jar` and uses **only JDK and Bukkit/Paper types**—never Kotlin stdlib or third-party types in its public signatures—so Java plugins and Kotlin plugins carrying their own Kotlin runtime can depend on it safely without classloader conflicts.

## Dependency Setup

Depend on `net.xalitoria.chat:api` as `compileOnly` (Gradle) or `provided` (Maven) so you never bundle it into your own plugin jar.

### Gradle (Kotlin DSL)

```kotlin
repositories {
    maven("https://maven.xali.host/releases")
}

dependencies {
    compileOnly("net.xalitoria.chat:api:1.8.0")
}
```

### Gradle (Groovy DSL)

```groovy
repositories {
    maven { url = uri("https://maven.xali.host/releases") }
}

dependencies {
    compileOnly "net.xalitoria.chat:api:1.8.0"
}
```

### Maven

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

### Plugin Descriptor (`paper-plugin.yml`)

Declare XaliChat as an optional (or required) server dependency with `join-classpath: true` so Paper exposes `net.xalitoria.chat.*` to your plugin's classloader:

```yaml
dependencies:
  server:
    XaliChat:
      load: BEFORE
      required: false
      join-classpath: true
```

Only reference `net.xalitoria.chat.*` classes inside a dedicated hook class loaded after confirming `server.pluginManager.isPluginEnabled("XaliChat")` if XaliChat is optional.

## `PrivateMessageGate`

```kotlin
package net.xalitoria.chat

import org.bukkit.entity.Player
import java.util.UUID

fun interface PrivateMessageGate {
    fun allows(sender: UUID?, receiver: Player): Boolean
}
```

Register an implementation in Bukkit's `ServicesManager` to control whether a sender may private-message a player on this server. XaliChat consults every registered `PrivateMessageGate` for both **local** and **proxy-relayed** `/msg` and `/reply` deliveries.

### Contract & Threading

- **Unanimous approval**: Delivery proceeds only if **every** registered gate returns `true`. If any gate returns `false`, delivery stops and the sender receives `commands.message.declined` (`"{player} isn't accepting messages from you."`).
- **`sender` parameter**: The sender's `UUID`, or `null` when the message originates from console or a non-player source.
- **Bypass**: Senders holding `xalichat.bypass.message.ignore` skip all registered gates.
- **Thread safety (Paper & Folia)**: `allows` is invoked synchronously on the server/owning thread for every private message. **Never perform database, network, or blocking I/O inside `allows`**—always answer from an in-memory cache (such as a `ConcurrentHashMap` loaded on player join).
- **Lifecycle**: Bukkit automatically unregisters your service when your plugin disables.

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

XaliChat registers a `NetworkPlayers` provider in Bukkit's `ServicesManager` on startup. Call `isOnline(name, viewer)` to check whether a player is currently online anywhere behind the Velocity proxy (as last published by the relay) and visible to `viewer` (respecting SuperVanish and PremiumVanish visibility levels).

- Passing `null` for `viewer` checks visibility for console / non-player callers.
- On a standalone server (or before Velocity sends its first player list), `NetworkPlayers` falls back to checking players on the local server.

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

- XaliChat itself never uses the Bukkit scheduler; all player-facing replies and mutations run on the owning entity/region scheduler, and global tasks run on the global region scheduler.
- `NetworkPlayers.isOnline` reads from a thread-safe snapshot of the proxy player list and local online players, making it safe to call from entity/region threads.
- Keep `PrivateMessageGate.allows` lock-free or backed by thread-safe in-memory collections so concurrent region threads on Folia never stall waiting on a shared lock or blocking I/O.
