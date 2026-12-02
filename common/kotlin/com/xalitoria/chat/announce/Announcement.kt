package com.xalitoria.chat.announce

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.EncodeDefault.Mode.NEVER
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/**
 * One entry of `announcements.yml`; the file maps each announcement's key to this. The fields carry no `@YamlComment`:
 * a comment on a field is written again above every key, so what they mean is said once, in the head of the file
 * ([AnnouncementStore]'s `HEADER`) and in the README.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class Announcement(
    val enable: Boolean = true,
    val delay: Long = 0,
    val repeat: Long = 0,
    val servers: List<String> = [],
    val actions: List<Action> = [],
    /** The format before [actions]: still read, as the messages and then the commands; never written. */
    @EncodeDefault(NEVER) val messages: List<String> = [],
    @EncodeDefault(NEVER) val commands: List<String> = [],
) {
    /** Whether [server] is named by [servers]: any entry matches, `*` stands for any text and `?` for one character. */
    fun appliesTo(server: String): Boolean = serverMatches(servers, server)

    /** This with [messages] and [commands] (the old format) folded into the front of [actions], so only actions are left. */
    fun normalized(): Announcement {
        if (messages.isEmpty() && commands.isEmpty()) return this
        val old = ArrayList<Action>()
        if (messages.isNotEmpty()) old += Action.Message(messages)
        for (command in commands) {
            val words = command.trim().split(Regex("\\s+"))
            if (!words[0].equals("delay", ignoreCase = true)) {
                old += Action.Command(command)
                continue
            }
            val time = words.drop(1).joinToString(" ")
            if (parseDelay(time) != null) old += Action.Delay(time)
        }
        return copy(actions = old + actions, messages = [], commands = [])
    }
}

/** Whether [server] is named by [patterns]: any matches, `*` standing for any text and `?` for one character; none names every server. */
fun serverMatches(patterns: List<String>, server: String): Boolean = patterns.isEmpty() || patterns.any { pattern ->
    Regex(pattern.map { if (it == '*') ".*" else if (it == '?') "." else Regex.escape(it.toString()) }.joinToString(""), RegexOption.IGNORE_CASE)
        .matches(server)
}
