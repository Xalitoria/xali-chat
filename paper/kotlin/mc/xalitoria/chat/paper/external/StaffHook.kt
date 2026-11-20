package mc.xalitoria.chat.paper.external

import com.xalitoria.color.applyColors
import com.xalitoria.color.componentColors
import com.xalitoria.util.message.INFO_COLOR
import com.xalitoria.util.message.MINI
import com.xalitoria.util.message.send
import mc.xalitoria.chat.paper.XaliChat.Companion.INSTANCE
import net.kyori.adventure.text.Component
import net.xalitoria.staff.StaffChannels
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

/**
 * Puts messages in the channels of XaliStaff's client mod, when XaliStaff is on the server and the player has the mod. Without either, a
 * message is sent exactly as it was before, so a server that has no use for channels notices nothing.
 *
 * It asks for the service every time it sends: XaliStaff loads before this plugin, but it can also be reloaded or removed while the
 * server runs, and the lookup is a map access. Only this class touches XaliStaff's classes, and only after checking it is enabled.
 */
object StaffHook {
    private const val PLUGIN = "XaliStaff"

    /** [message] to [target], in the channel [channel] if [target] has the mod and as a chat message if not. [message] is a language-file text, with its colors. */
    fun send(target: CommandSender, channel: String, message: String?) {
        if (message == null) return
        val player = target as? Player
        val channels = if (player != null) channels() else null
        if (channels == null || !channels.hasMod(player!!)) {
            target send message
            return
        }
        channels.send(player, channel, message.render())
    }

    /** [send] with the color of a note, as `info` has. */
    fun info(target: CommandSender, channel: String, message: String?) {
        if (message != null) send(target, channel, INFO_COLOR + message)
    }

    private fun channels(): StaffChannels? {
        if (!INSTANCE.server.pluginManager.isPluginEnabled(PLUGIN)) return null
        return try {
            INSTANCE.server.servicesManager.load(StaffChannels::class.java)
        } catch (_: NoClassDefFoundError) {
            // Enabled, but without the API (an older XaliStaff).
            null
        }
    }

    /** What `CommandSender.send` does to a text before it sends it, so that a message in a channel looks as it does in chat. */
    private fun String.render(): Component = MINI.deserialize(applyColors(true).componentColors())
}
