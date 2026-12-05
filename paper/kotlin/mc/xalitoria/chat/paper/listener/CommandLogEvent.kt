package mc.xalitoria.chat.paper.listener

import com.xalitoria.chat.spy.SpyPriority
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug
import mc.xalitoria.chat.paper.data.constants.CommandAliases
import mc.xalitoria.chat.paper.data.log.CommandLogEntry
import mc.xalitoria.chat.paper.util.SpyPriorities
import org.bukkit.command.PluginIdentifiableCommand
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerCommandPreprocessEvent
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Records players' commands, except `logging.commands.ignored-commands`, under the name of the plugin that owns them
 * (`/gmc` is logged as `essentials:gmc`), and the proxy's commands that [mc.xalitoria.chat.paper.concurrent.ProxyMessenger] hands over.
 */
class CommandLogEvent(private val plugin: XaliChat) : Listener {
    private val namespaceCache = ConcurrentHashMap<String, String>()

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onCommand(event: PlayerCommandPreprocessEvent) {
        record(event.player.uniqueId, event.player.name, event.message.removePrefix("/"), qualify = true)
    }

    /** Logs [command] (without the slash) run by a player; [qualify] puts the owner's namespace in front of the label. */
    fun record(uniqueId: UUID, name: String, command: String, qualify: Boolean) {
        val words = command.split(' ')
        // `/xalichat msg ...` is logged under the subcommand, so it follows the same ignore rules as `/msg`.
        val label = words[0].substringAfter(':').let {
            if (it.lowercase() in CommandAliases.XALICHAT) words.getOrElse(1) { "" } else it
        }
        if (label.lowercase() in CommandAliases.PRIVATE || plugin.config.data.logging.commands.isIgnored(label)) {
            debug("Command /{0} by {1} not logged: ignored label", label, name)
            return
        }

        val logged = if (qualify) namespaced(words[0]) + command.substring(words[0].length) else command
        debug("Logging command /{0} by {1}", logged, name)
        plugin.logs.command(CommandLogEntry(System.currentTimeMillis(), uniqueId, name, logged, SpyPriorities.of(plugin, uniqueId, SpyPriority.Kind.COMMAND)))
    }

    /**
     * [label] as `namespace:label`: already so when typed, else the prefix the command map registered it under (the
     * owning plugin's name, `minecraft` or `bukkit`), else as typed. The map has one `namespace:label` entry per
     * namespace that took the label; the one of the plugin that owns [label] is taken when there are several.
     */
    private fun namespaced(label: String): String {
        if (':' in label) return label
        val key = label.lowercase()
        namespaceCache[key]?.let { return it }
        return try {
            val map = plugin.server.commandMap
            val owner = (map.getCommand(label) as? PluginIdentifiableCommand)?.plugin
            val entries = map.knownCommands.entries.filter { it.key.length > label.length && it.key.endsWith(":$label", ignoreCase = true) }
            val resolved = (entries.firstOrNull { owner != null && (it.value as? PluginIdentifiableCommand)?.plugin == owner } ?: entries.firstOrNull())?.key
            if (resolved != null) {
                if (namespaceCache.size < 2048) namespaceCache[key] = resolved
                resolved
            } else {
                label
            }
        } catch (e: Exception) {
            debug("Could not find the namespace of /{0}: {1}", label, e)
            label
        }
    }
}
