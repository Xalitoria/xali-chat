# XaliChat Public API

`chat/api` (`net.xalitoria.chat:api`) uses only JDK and Bukkit types so plugins with their own Kotlin runtime or written in Java can depend on it safely (`compileOnly`).

## Blocking private messages (`PrivateMessageGate`)

Register a `PrivateMessageGate` in Bukkit's `ServicesManager` to control whether a sender may private-message a recipient on this server (local or proxy-relayed):

```kotlin
import net.xalitoria.chat.PrivateMessageGate
import org.bukkit.plugin.ServicePriority

server.servicesManager.register(
    PrivateMessageGate::class.java,
    PrivateMessageGate { sender, receiver ->
        sender == null || friends.canMessage(sender, receiver.uniqueId)
    },
    plugin,
    ServicePriority.Normal,
)
```

- Every registered gate must return `true` for delivery to proceed.
- Senders holding `xalichat.bypass.message.ignore` bypass gates.
- `allows` runs on the server thread and must answer from memory.

## Querying network players (`NetworkPlayers`)

Look up `NetworkPlayers` from Bukkit's `ServicesManager` when XaliChat is enabled to inspect online players across the proxy network.
