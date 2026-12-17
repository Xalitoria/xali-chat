# Public API

The `api/` library (`net.xalitoria.chat:api`) lets other Paper and Folia plugins block or allow private messages (`PrivateMessageGate`) and check if a player is online across a Velocity network (`NetworkPlayers`) using Bukkit's `ServicesManager`.

> [!NOTE]
> `net.xalitoria.chat:api` is licensed under **MPL-2.0**, so any plugin (open-source or private) can compile against it without changing its own license. It is already bundled inside `xali-chat-<version>-paper.jar` and uses **only Java and Bukkit/Paper types** — never Kotlin's built-in library or third-party types — so Java and Kotlin plugins never clash at runtime.

## Dependency Setup

Add `net.xalitoria.chat:api` as `compileOnly` (Gradle) or `provided` (Maven). That tells your build tool to compile against the API without packing a second copy inside your plugin jar.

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

When `XaliChat` is optional (`required: false`), check whether it is enabled before touching any class that imports `net.xalitoria.chat.*`. In the examples below, `FriendCache` is your own plugin's in-memory storage class:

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

Register a `PrivateMessageGate` in `ServicesManager` to allow or block local and cross-server `/msg` and `/reply` messages sent to players on this server.

### Rules and Thread Safety

- **All gates must approve**: Delivery succeeds only if every registered gate returns `true`. If any gate returns `false`, XaliChat cancels the message and sends `commands.message.declined` (`"{player} isn't accepting messages from you."`) to the sender.
- **`sender`**: The sender's `UUID`, or `null` for console and non-player senders.
- **Bypass**: Senders with `xalichat.bypass.message.ignore` skip all gates.
- **Keep it fast**: `allows` runs directly on the server or player thread for every private message. Never run database queries, web requests, or slow blocking code inside `allows` — read from a fast in-memory map (like a `ConcurrentHashMap` loaded on join).
- **Cleanup**: Bukkit automatically unregisters your service when your plugin disables.

Here is a complete example where `FriendCache` is a small in-memory class inside **your own plugin**:

### Kotlin Example

```kotlin
import net.xalitoria.chat.PrivateMessageGate
import org.bukkit.plugin.Plugin
import org.bukkit.plugin.ServicePriority
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

// Example in-memory storage inside your own plugin
class FriendCache {
    private val friendsByPlayer = ConcurrentHashMap<UUID, Set<UUID>>()
    fun canMessage(sender: UUID, receiver: UUID): Boolean =
        friendsByPlayer[receiver]?.contains(sender) ?: false
}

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
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

// Example in-memory storage inside your own plugin
final class FriendCache {
    private final Map<UUID, Set<UUID>> friendsByPlayer = new ConcurrentHashMap<>();

    boolean canMessage(UUID sender, UUID receiver) {
        return friendsByPlayer.getOrDefault(receiver, Set.of()).contains(sender);
    }
}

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

XaliChat registers `NetworkPlayers` on startup. Call `isOnline(name, viewer)` to check whether a player is online on this server or anywhere else behind Velocity and visible to `viewer`:

- **Local players**: Checks `Bukkit.getPlayerExact(name)` and SuperVanish/PremiumVanish hooks.
- **Other Velocity servers**: Checks the cached player list and hidden vanish map sent by Velocity (when `cross-server-messages: true`).
- **When `viewer` is `null`** (such as console or non-player code): Vanished players count as offline (hidden).
- **Single server**: If Velocity has not sent a player list (or on a standalone server), it checks local online players only.

When XaliChat is not installed, fall back to a local Bukkit check (note that `Bukkit.getPlayerExact` alone does not hide vanished players when `viewer == null` unless you check your vanish plugin yourself):

### Kotlin Example

```kotlin
import net.xalitoria.chat.NetworkPlayers
import org.bukkit.Bukkit
import org.bukkit.entity.Player

fun isPlayerOnlineOnNetwork(targetName: String, viewer: Player?): Boolean {
    val provider = Bukkit.getServicesManager().load(NetworkPlayers::class.java)
    if (provider != null) {
        return provider.isOnline(targetName, viewer)
    }
    // Fallback when XaliChat is absent (local server only; does not filter vanish plugins when viewer == null)
    val local = Bukkit.getPlayerExact(targetName) ?: return false
    return viewer == null || viewer.canSee(local)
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
        // Fallback when XaliChat is absent (local server only; does not filter vanish plugins when viewer == null)
        Player local = Bukkit.getPlayerExact(targetName);
        return local != null && (viewer == null || viewer.canSee(local));
    }
}
```

## Folia Compatibility Notes

- XaliChat never uses Bukkit's old scheduler. Anything that touches a player runs on that player's region thread (the Folia thread running that player's area of the world), and server-wide work runs on the global thread.
- `NetworkPlayers.isOnline` reads cached proxy lists for remote players, and checks local players plus SuperVanish/PremiumVanish hooks for players on this server. Call it on a safe server or region thread when vanish plugins are installed.
- Back `PrivateMessageGate.allows` with thread-safe in-memory data (like `ConcurrentHashMap`) so different Folia region threads never block or corrupt each other.
