package mc.xalitoria.chat.paper.external

import com.xalitoria.util.color.applyColors
import com.xalitoria.util.color.componentColors
import com.xalitoria.util.message.INFO_COLOR
import com.xalitoria.util.message.MINI
import com.xalitoria.util.message.send
import mc.xalitoria.chat.paper.util.linkified
import mc.xalitoria.chat.paper.XaliChat.Companion.INSTANCE
import net.kyori.adventure.text.Component
import net.xalitoria.staff.StaffChannel
import net.xalitoria.staff.StaffChannels
import net.xalitoria.staff.channel.StaffChannelInfo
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
    private const val OWNER = "XaliChat"
    private const val COMMAND_SPY_PERM = "xalistaff.channel.command-spy"
    private const val SOCIAL_SPY_PERM = "xalistaff.channel.social-spy"
    @Volatile
    private var warnedIncompatible = false

    /**
     * [message] to [target], in the channel [channel] if [target] has the mod and as a chat message if not. [message] is a
     * language-file text, with its colors. With [links] the web addresses in it are made clickable, either way.
     */
    fun send(target: CommandSender, channel: String, message: String?, links: Boolean = false) {
        if (message == null) return
        val player = target as? Player
        val channels = if (player != null) channels() else null
        val hasMod = channels != null && try { channels.hasMod(player!!) } catch (e: LinkageError) { warnIncompatible(e); false }
        if (!hasMod && !links) {
            target send message
            return
        }
        val component = message.render().let { if (links) it.linkified() else it }
        if (hasMod) {
            try {
                channels.post(player!!.uniqueId, channel, component)
                return
            } catch (e: LinkageError) {
                warnIncompatible(e)
            }
        }
        target.sendMessage(component)
    }

    /** [send] with the color of a note, as `info` has. */
    fun info(target: CommandSender, channel: String, message: String?) {
        if (message != null) send(target, channel, INFO_COLOR + message)
    }

    /** Pre-renders a spy/info line once so it can be delivered to multiple viewers without re-parsing MiniMessage. */
    fun renderInfo(message: String): Component = (INFO_COLOR + message).render()

    /** Sends an already-rendered [component] to [target], routing into [channel] when [target] has the XaliStaff mod. */
    fun sendComponent(target: CommandSender, channel: String, component: Component) {
        val player = target as? Player
        val channels = if (player != null) channels() else null
        val hasMod = channels != null && try { channels.hasMod(player!!) } catch (e: LinkageError) { warnIncompatible(e); false }
        if (hasMod) {
            try {
                channels.post(player!!.uniqueId, channel, component)
                return
            } catch (e: LinkageError) {
                warnIncompatible(e)
            }
        }
        target.sendMessage(component)
    }

    /**
     * Tells XaliStaff what XaliChat calls the channels it sends to (from the language file), so every player's mod updates at once on start and reload.
     * Permissions written in XaliStaff's `channels.yml` are never loosened.
     */
    fun declare(commandSpyName: String, socialSpyName: String) {
        val channels = channels() ?: return
        try {
            channels.declare(
                OWNER,
                listOf(
                    StaffChannelInfo.builder(StaffChannel.COMMAND_SPY, commandSpyName).permission(COMMAND_SPY_PERM).optIn().build(),
                    StaffChannelInfo.builder(StaffChannel.SOCIAL_SPY, socialSpyName).permission(SOCIAL_SPY_PERM).optIn().build(),
                ),
            )
            warnedIncompatible = false
        } catch (e: LinkageError) {
            warnIncompatible(e)
        }
    }

    /**
     * Tells XaliStaff that [player] switched a spy [channel] on or off with `/commandspy` or `/socialspy`: the channel is declared opt-in, so the player's mod is given its tab (and
     * the history behind it) only while this says it is on.
     */
    fun setEnabled(player: Player, channel: String, enabled: Boolean) {
        val channels = channels() ?: return
        try {
            channels.setChannelEnabled(player.uniqueId, channel, enabled)
        } catch (e: LinkageError) {
            warnIncompatible(e)
        }
    }

    /** Removes XaliChat's channel declarations when the plugin disables, so `channels.yml` names return. */
    fun clear() {
        val channels = channels() ?: return
        try {
            channels.undeclare(OWNER)
        } catch (_: LinkageError) {
        }
    }

    private fun channels(): StaffChannels? {
        if (!INSTANCE.server.pluginManager.isPluginEnabled(PLUGIN)) return null
        return try {
            INSTANCE.server.servicesManager.load(StaffChannels::class.java)
        } catch (e: LinkageError) {
            warnIncompatible(e)
            null
        }
    }

    private fun warnIncompatible(error: LinkageError) {
        if (warnedIncompatible) return
        warnedIncompatible = true
        INSTANCE.logger.warning("XaliStaff is installed, but its API could not be used (update XaliStaff): $error")
    }

    /** What `CommandSender.send` does to a text before it sends it, so that a message in a channel looks as it does in chat. */
    private fun String.render(): Component = MINI.deserialize(applyColors().componentColors())
}
