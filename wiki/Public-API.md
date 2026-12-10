# Public API

The `chat/api` library (`net.xalitoria.chat:api`) lets other Paper and Folia plugins control private message delivery (`PrivateMessageGate`) and check cross-server player status (`NetworkPlayers`) through Bukkit's `ServicesManager`.

> [!NOTE]
> `chat/api` is included inside `xali-chat-<version>-paper.jar` and uses **only JDK and Bukkit/Paper types** in its public methods — never Kotlin stdlib or third-party types. Both Java and Kotlin plugins can call it safely without classloader conflicts.

## Dependency Setup

Add `net.xalitoria.chat:api` as `compileOnly` (Gradle) or `provided` (Maven) so it is never shaded into your plugin jar.

### Gradle (Kotlin DSL)

**File:** `build.gradle.kts`
```kotlin
repositories {
    maven("https://maven.xali.host/releases")
}

dependencies {
    compileOnly("net.xalitoria.chat:api:1.9.1")
}
```

### Gradle (Groovy DSL)

**File:** `build.gradle`
```groovy
repositories {
    maven { url = uri("https://maven.xali.host/releases") }
}

dependencies {
    compileOnly "net.xalitoria.chat:api:1.9.1"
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
        <version>1.9.1</version>
        <scope>provided</scope>
    </dependency>
</dependencies>
```

### Plugin Descriptor

Add `XaliChat` with `join-classpath: true` in `paper-plugin.yml` so Paper shares `net.xalitoria.chat.*` with your plugin:

**File:** `paper-plugin.yml`
```yaml
dependencies:
  server:
    XaliChat:
      load: BEFORE
      required: false
      join-classpath: true
```

### Optional Dependency Guard

When `XaliChat` is optional (`required: false`), check whether it is enabled before touching any class that imports `net.xalitoria.chat.*`:

**Kotlin:**

```kotlin
override fun onEnable() {
    if (server.pluginManager.isPluginEnabled("XaliChat")) {
        XaliChatHook(this, friendCache).register()
    }
}
```

**Java:**

```java
@Override
public void onEnable() {
    if (getServer().getPluginManager().isPluginEnabled("XaliChat")) {
        XaliChatHook.register(this, friendCache);
    }
}
```

## `PrivateMessageGate`

```kotlin
package net.xalitoria.chat

import org.bukkit.entity.Player
import java.util.UUID

fun interface PrivateMessageGate {
    fun allows(sender: UUID?, receiver: Player): Boolean
}
```

Register a `PrivateMessageGate` in `ServicesManager` to allow or deny local and cross-server `/msg` and `/reply` deliveries to players on this server.

### Rules and Thread Safety

- **All gates must approve**: Delivery succeeds only if every registered gate returns `true`. If any gate returns `false`, XaliChat cancels the message and sends `commands.message.declined` (`"{player} isn't accepting messages from you."`) to the sender.
- **`sender`**: The sender's `UUID`, or `null` for console and non-player senders.
- **Bypass**: Senders with `xalichat.bypass.message.ignore` skip all gates.
- **Keep it fast**: `allows` runs on the server or player thread for every private message. Never run database queries, network requests, or blocking code inside `allows` — read from an in-memory cache (like a `ConcurrentHashMap` loaded on join).
- **Cleanup**: Bukkit automatically unregisters your service when your plugin disables.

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

XaliChat registers `NetworkPlayers` on startup. Call `isOnline(name, viewer)` to check if a player is online anywhere on the Velocity network and visible to `viewer` (respecting SuperVanish and PremiumVanish).

- Pass `null` for `viewer` when checking from console or non-player code.
- On a single server (or before Velocity's first update), `NetworkPlayers` falls back to local online players.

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

- XaliChat never uses Bukkit's legacy scheduler; player work runs on the player's owning region thread and global tasks run on the global region thread.
- `NetworkPlayers.isOnline` reads a thread-safe snapshot of network and local players, so it is safe to call from any region thread.
- Back `PrivateMessageGate.allows` with thread-safe in-memory data so concurrent Folia region threads never block each other.
