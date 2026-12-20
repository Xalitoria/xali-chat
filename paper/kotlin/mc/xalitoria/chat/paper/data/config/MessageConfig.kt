package mc.xalitoria.chat.paper.data.config

import com.charleskorn.kaml.YamlComment
import com.xalitoria.util.strings.SafeFiller
import com.xalitoria.util.serial.message.State
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.Locale
import com.xalitoria.util.strings.CommandMessages
import com.xalitoria.util.strings.Heading

/** What every heading starts with: the same colors in every Xali plugin. */
private const val HEAD = "${Heading.PREFIX}CHAT${Heading.SUFFIX}"

private val FILLER = SafeFiller(Locale.ROOT)

/**
 * [template] with its `{name}`s filled in. The nth value is also `{n}`, counting from 0, so that a language file written before the values had
 * names keeps working. Every text is made harmless on its way in: names, and above all what a command repeats of what was typed to it.
 */
private fun named(template: String, vararg values: Pair<String, Any?>): String = formatted(template, setOf(), *values)

/** As [named], with the values named in [keep] kept as formatted text: a message or a nickname, already cut to what its writer may use. */
private fun formatted(template: String, keep: Set<String>, vararg values: Pair<String, Any?>): String {
    val positions = Array(values.size) { "$it" to values[it].second }
    val raw = keep + values.indices.filter { values[it].first in keep }.map { "$it" }
    return FILLER.fillExcept(template, raw, *values, *positions)
}

/** Root language-file message model for XaliChat (`language/<language>.yml`). */
@Serializable
data class MessageConfig(
    val commands: Commands = Commands(),
    @YamlComment("Display names declared to XaliStaff's client mod for the chat channels XaliChat sends to.")
    val staff: Staff = Staff(),
) {
    /** Channel display names declared to XaliStaff for command-spy and social-spy. */
    @Serializable
    data class Staff(
        @SerialName("command-spy")
        val commandSpy: String = "Command Spy",
        @SerialName("social-spy")
        val socialSpy: String = "Social Spy",
    )
    /** General command, subcommand, and moderation message templates. */
    @Serializable
    data class Commands(
        @SerialName("no-permission")
        val noPermission: String = CommandMessages.NO_PERMISSION,
        @SerialName("player-only")
        val playerCommandOnly: String = CommandMessages.PLAYER_ONLY,
        @SerialName("unexpected-error")
        val unexpectedError: String = CommandMessages.UNEXPECTED_ERROR,
        @YamlComment("Placeholders: {label}")
        private val help: String = """
            $HEAD &dHELP
            &d/{label} &rreload
            &d/{label} &r<command> &7- every x-command runs here without the x, e.g. &f/{label} broadcast
        """.trimIndent(),
        val message: Message = Message(),
        val reload: Reload = Reload(),
        val spam: Spam = Spam(),
        val ignore: Ignore = Ignore(),
        val mute: Mute = Mute(),
        @SerialName("command-spy")
        val commandSpy: CommandSpy = CommandSpy(),
        @SerialName("social-spy")
        val socialSpy: SocialSpy = SocialSpy(),
        @SerialName("chat-log")
        val chatLog: ChatLog = ChatLog(),
        val nickname: Nickname = Nickname(),
        val interactive: Interactive = Interactive(),
        val broadcast: Broadcast = Broadcast(),
        val announce: Announce = Announce(),
        val characters: Characters = Characters(),
    ) {
        fun help(label: String): String = named(help, "label" to label)
        /** `/msg` and `/reply` private-messaging templates. */
        @Serializable
        data class Message(
            @YamlComment("Placeholders: {label}")
            private val usage: String = "Usage: &d/{label} &r<target> [message]",
            @YamlComment("Placeholders: {label}")
            @SerialName("reply-usage")
            private val replyUsage: String = "Usage: &d/{label} &r<message>",
            @SerialName("no-reply")
            val noReply: String = "You have no one to reply to.",
            val player: Recipient = Recipient(),
            val console: Recipient = Recipient(),
            val self: String = "You can't message yourself!",
            @YamlComment("Placeholders: {player}")
            @SerialName("target-invalid")
            private val targetInvalid: String = CommandMessages.PLAYER_NOT_FOUND,
            @YamlComment("Placeholders: {player}")
            @SerialName("target-offline")
            private val targetOffline: String = "{player} is offline.",
            @SerialName("no-players")
            val noPlayers: String = "No other players are online!",
            @YamlComment("Placeholders: {player}")
            @SerialName("declined")
            private val declined: String = "{player} isn't accepting messages from you.",
        ) {
            fun targetOffline(playerName: String): String = named(targetOffline, "player" to playerName)
            fun declined(playerName: String): String = named(declined, "player" to playerName)
            /** Two-sided private message formatting for sender and recipient. */
            @Serializable
            data class Recipient(
                @YamlComment("Placeholders: {sender}, {target}, {message}")
                private val sender: String = "&7To {target}: {message}",
                @YamlComment("Placeholders: {sender}, {target}, {message}")
                private val target: String = "&7From {sender}: {message}",
            ) {
                /** [resolve] expands placeholders in the raw template, before [message] is inserted. */
                fun sender(senderName: String, targetName: String, message: String, resolve: (String) -> String = { it }): String =
                    formatted(
                        resolve(sender),
                        setOf("message"),
                        "sender"  to senderName,
                        "target"  to targetName,
                        "message" to message,
                    )

                fun target(senderName: String, targetName: String, message: String, resolve: (String) -> String = { it }): String =
                    formatted(
                        resolve(target),
                        setOf("message"),
                        "sender"  to senderName,
                        "target"  to targetName,
                        "message" to message,
                    )
            }
            fun usage(label: String): String = named(usage, "label" to label)
            fun replyUsage(label: String): String = named(replyUsage, "label" to label)
            fun targetInvalid(playerName: String): String = named(targetInvalid, "player" to playerName)
        }

        /** `/xalichat reload` feedback templates. */
        @Serializable
        data class Reload(
            val pass: String = CommandMessages.RELOAD_PASS
        )

        /** `/xspam` repeating-message templates. */
        @Serializable
        data class Spam(
            @YamlComment("Placeholders: {label}")
            private val usage: String = """$HEAD &dSPAM HELP
                &d/{label} &rsay <repeat> <message>
                &d/{label} &rstop
            """.trimIndent(),
            val stop: String = "Stopped spamming.",
        ) {
            fun usage(label: String): String = named(usage, "label" to label)
        }

        /** `/ignore` list and toggle templates. */
        @Serializable
        data class Ignore(
            @YamlComment("Placeholders: {label}")
            private val usage: String = "Usage: &d/{label} &r<player>",
            val self: String = "You can't ignore yourself!",
            @YamlComment("Placeholders: {player}")
            private val added: String = "You are now ignoring {player}.",
            @YamlComment("Placeholders: {player}")
            private val removed: String = "You are no longer ignoring {player}.",
            @YamlComment("Placeholders: {player}")
            @SerialName("target-invalid")
            private val targetInvalid: String = CommandMessages.PLAYER_NOT_FOUND,
            @SerialName("blocked-by-target")
            val blockedByTarget: String = "You cannot message this player.",
            @YamlComment("Placeholders: {player}")
            private val exempt: String = "{player} can't be ignored.",
        ) {
            fun exempt(targetName: String): String = named(exempt, "player" to targetName)
            fun usage(label: String): String = named(usage, "label" to label)
            fun added(targetName: String): String = named(added, "player" to targetName)
            fun removed(targetName: String): String = named(removed, "player" to targetName)
            fun targetInvalid(playerName: String): String = named(targetInvalid, "player" to playerName)
        }

        /** `/mute` and `/unmute` templates. */
        @Serializable
        data class Mute(
            @YamlComment("Placeholders: {label}")
            private val usage: String = "Usage: &d/{label} &r<players|broadcasts|messages>",
            val players: State = State(
                "Global chat muted; you no longer see other players' messages.",
                "Global chat unmuted."
            ),
            val broadcasts: State = State(
                "Broadcasts muted.",
                "Broadcasts unmuted."
            ),
            val messages: State = State(
                "Private messages turned off; players can no longer message you.",
                "Private messages turned on."
            ),
        ) {
            fun usage(label: String): String = named(usage, "label" to label)
        }

        /** `/commandspy` toggle and spy-line templates. */
        @Serializable
        data class CommandSpy(
            val toggle: State = State(
                "Command spy enabled.",
                "Command spy disabled."
            ),
            @YamlComment("Placeholders: {player}, {command}")
            private val format: String = "&7[CommandSpy] &f{player}&7: &f/{command}",
        ) {
            val hasRelationalPlaceholders: Boolean get() = "%rel_" in format

            /** The command is what a player typed: it cannot bring formatting or a click action to a staff member. */
            fun format(playerName: String, command: String, resolve: (String) -> String = { it }): String =
                named(resolve(format), "player" to playerName, "command" to command)
        }

        /** `/socialspy` toggle and spy-line templates. */
        @Serializable
        data class SocialSpy(
            val toggle: State = State(
                "Social spy enabled.",
                "Social spy disabled."
            ),
            @YamlComment("Placeholders: {sender}, {target}, {message}")
            private val format: String = "&7[SocialSpy] &f{sender} &7-> &f{target}&7: &f{message}",
        ) {
            val hasRelationalPlaceholders: Boolean get() = "%rel_" in format

            fun format(senderName: String, targetName: String, message: String, resolve: (String) -> String = { it }): String =
                formatted(
                    resolve(format),
                    setOf("message"),
                    "sender"  to senderName,
                    "target"  to targetName,
                    "message" to message,
                )
        }

        /** `/nickname` change, reset, and collision templates. */
        @Serializable
        data class Nickname(
            @YamlComment("Placeholders: {label}")
            private val usage: String = "Usage: &d/{label} &r[player|uuid] <nickname|reset|off>",
            @YamlComment("Placeholders: {nickname}")
            private val set: String = "Your nickname is now &r{nickname}&a.",
            @YamlComment("Placeholders: {player}, {nickname}")
            @SerialName("set-other")
            private val setOther: String = "{player}'s nickname is now &r{nickname}&a.",
            val reset: String = "Your nickname has been reset.",
            @YamlComment("Placeholders: {player}")
            @SerialName("reset-other")
            private val resetOther: String = "{player}'s nickname has been reset.",
            @YamlComment("Placeholders: {player}")
            @SerialName("target-invalid")
            private val targetInvalid: String = CommandMessages.PLAYER_NOT_FOUND,
            @YamlComment("Placeholders: {max}")
            @SerialName("too-long")
            private val tooLong: String = "Nicknames can be at most {max} characters long.",
            val invalid: String = "A nickname can't be empty or contain spaces.",
            val taken: String = "That nickname is already taken.",
            val canceled: String = "The nickname change was canceled.",
            val disabled: String = "Nicknames are disabled.",
        ) {
            fun usage(label: String): String = named(usage, "label" to label)
            fun set(nickname: String): String = formatted(set, setOf("nickname"), "nickname" to nickname)
            fun setOther(targetName: String, nickname: String): String = formatted(
                setOther,
                setOf("nickname"),
                "player"   to targetName,
                "nickname" to nickname,
            )
            fun resetOther(targetName: String): String = named(resetOther, "player" to targetName)
            fun targetInvalid(playerName: String): String = named(targetInvalid, "player" to playerName)
            fun tooLong(max: Int): String = named(tooLong, "max" to max)
        }

        /** `/broadcast` usage and message templates. */
        @Serializable
        data class Broadcast(
            @YamlComment("Placeholders: {label}")
            private val usage: String = "Usage: &d/{label} &r<message>",
            @YamlComment("Placeholders: {message}")
            val format: String = "&8[&6Broadcast&8] &f{message}",
            @SerialName("nobody-online")
            val nobodyOnline: String = "Nobody is online here, so the broadcast was not sent.",
            @SerialName("nobody-to-carry")
            val nobodyToCarry: String = "A global broadcast needs a player online here to carry it, so it was not sent anywhere.",
            @SerialName("local-only")
            val localOnly: String = "Global messages need Velocity forwarding enabled and a player online to carry them; only this server saw it.",
        ) {
            fun usage(label: String): String = named(usage, "label" to label)
        }

        /** `/announce` and `/gannounce` management templates. */
        @Serializable
        data class Announce(
            @YamlComment("Placeholders: {label}")
            private val usage: String = "Usage: &d/{label} &r<announcement> [player]",
            @YamlComment("Placeholders: {announcement}")
            private val unknown: String = "No announcement named '{announcement}'.",
            @YamlComment("Placeholders: {announcement}")
            private val disabled: String = "Announcement '{announcement}' is disabled.",
            @YamlComment("Placeholders: {announcement}, {player}")
            private val played: String = "Played '{announcement}' for {player}.",
            @YamlComment("Placeholders: {announcement}")
            @SerialName("played-for-all")
            private val playedForAll: String = "Played '{announcement}'.",
            @YamlComment("Placeholders: {announcement}")
            @SerialName("nobody-online")
            private val nobodyOnline: String = "Nobody is online here, so announcement '{announcement}' did not run.",
            @YamlComment("Placeholders: {announcement}")
            @SerialName("nobody-to-carry")
            private val nobodyToCarry: String = "A global announcement needs a player online here to carry it, so '{announcement}' did not run anywhere.",
            @YamlComment("Placeholders: {announcement}")
            @SerialName("nobody-on-targets")
            private val nobodyOnTargets: String = "Nobody is online on any server announcement '{announcement}' applies to, so it did not run.",
            @YamlComment("Placeholders: {player}")
            @SerialName("target-invalid")
            private val targetInvalid: String = CommandMessages.PLAYER_NOT_FOUND,
            @SerialName("local-only")
            val localOnly: String = "Global messages need Velocity forwarding enabled and a player online to carry them; only this server ran it.",
            @SerialName("proxy-silent")
            val proxySilent: String = "The proxy did not answer, so it is not known whether the announcement ran on the other servers.",
        ) {
            fun usage(label: String): String = named(usage, "label" to label)
            fun unknown(key: String): String = named(unknown, "announcement" to key)
            fun disabled(key: String): String = named(disabled, "announcement" to key)
            fun played(key: String, playerName: String): String = named(played, "announcement" to key, "player" to playerName)
            fun playedForAll(key: String): String = named(playedForAll, "announcement" to key)
            fun nobodyOnline(key: String): String = named(nobodyOnline, "announcement" to key)
            fun nobodyToCarry(key: String): String = named(nobodyToCarry, "announcement" to key)
            fun nobodyOnTargets(key: String): String = named(nobodyOnTargets, "announcement" to key)
            fun targetInvalid(playerName: String): String = named(targetInvalid, "player" to playerName)
        }

        /** Character-filter refusal and staff-alert templates. */
        @Serializable
        data class Characters(
            @YamlComment("Placeholders: {characters}")
            @SerialName("blocked")
            private val blocked: String = "Your message wasn't sent: these characters aren't allowed here: {characters}",
            @YamlComment("Placeholders: {characters}")
            private val stripped: String = "Some characters aren't allowed here ({characters}) and were removed from your message.",
            @YamlComment("Placeholders: {player}, {characters}")
            @SerialName("alert-chat")
            private val alertChat: String = "&eXaliChat &8> &f{player} &7used characters that aren't allowed in chat: &f{characters}",
            @YamlComment("Placeholders: {player}, {characters}")
            @SerialName("alert-message")
            private val alertMessage: String = "&eXaliChat &8> &f{player} &7used characters that aren't allowed in a private message: &f{characters}",
        ) {
            fun alertChat(player: String, characters: String): String = named(alertChat, "player" to player, "characters" to characters)
            fun alertMessage(player: String, characters: String): String = named(alertMessage, "player" to player, "characters" to characters)
            fun blocked(characters: String): String = named(blocked, "characters" to characters)
            fun stripped(characters: String): String = named(stripped, "characters" to characters)
        }

        /** Interactive chat preview (`/xview`) templates. */
        @Serializable
        data class Interactive(
            val expired: String = "That preview has expired.",
            @YamlComment("Placeholders: {player}")
            @SerialName("inventory-title")
            private val inventoryTitle: String = "{player}'s inventory",
            @YamlComment("Placeholders: {player}")
            @SerialName("ender-title")
            private val enderTitle: String = "{player}'s ender chest",
            @YamlComment("Placeholders: {player}")
            private val hover: String = "Click to view {player}'s contents",
        ) {
            fun inventoryTitle(playerName: String): String = named(inventoryTitle, "player" to playerName)
            fun enderTitle(playerName: String): String = named(enderTitle, "player" to playerName)
            fun hover(playerName: String): String = named(hover, "player" to playerName)
        }

        /** `/chatlog` search and pagination templates. */
        @Serializable
        data class ChatLog(
            @YamlComment("Placeholders: {label}")
            private val usage: String = "Usage: &d/{label} &r[player:<name>] [since:<dur>] [text:<term>] [server:<name|*>] [page:<n>]",
            @YamlComment("Placeholders: {label}")
            private val help: String = """
                $HEAD &dLOG HELP
                &d/{label} &r[player:<name|uuid>] [since:<dur>] [text:<word>] [server:<name|*>] [page:<n>]
                &dplayer: &rOnly this player's messages (name or UUID).
                &dsince: &rOnly newer than this, e.g. 30m, 2h, 1d.
                &dtext: &rOnly messages containing this word.
                &dserver: &rA server name, or * for all servers. Defaults to this one.
                &dpage: &rShow this page; alone, it reuses your last search.
                &d/{label} export &r<filename> [filters] &7- save matches to exports/<filename>.txt
                &d/{label} import &r<filename> &7- view an exported file
                &7Example: &f/{label} player:Steve since:1h text:hello
            """.trimIndent(),
            @SerialName("no-results")
            val noResults: String = "No matching chat log entries found.",
            @YamlComment("Placeholders: {label}")
            @SerialName("export-usage")
            private val exportUsage: String = "Usage: &d/{label} export &r<filename> [player:<name>] [since:<dur>] [text:<word>] [server:<name|*>]",
            @YamlComment("Placeholders: {label}")
            @SerialName("import-usage")
            private val importUsage: String = "Usage: &d/{label} import &r<filename>",
            @SerialName("file-invalid")
            val fileInvalid: String = "Filenames may only contain letters, numbers, '.', '_' and '-'.",
            @YamlComment("Placeholders: {filename}")
            @SerialName("file-missing")
            private val fileMissing: String = "No export named '{filename}' was found.",
            @YamlComment("Placeholders: {count}, {file}")
            private val exported: String = "&7Exported &f{count} &7entries to &f{file}",
            @YamlComment("Placeholders: {current_page}, {last_page}, {elements}")
            private val header: String = "&7Showing page {current_page}/{last_page} ({elements|number} {elements|plural:result,results})",
            @YamlComment("The date and time line above each entry. Placeholders: {time}")
            private val time: String = "&7{time}",
            @YamlComment("Prefix of the username and message line; {player} is the username.")
            private val entry: String = "&f{player}&7: &f",
            @SerialName("page-prev")
            val pagePrev: String = "&d« Prev",
            @SerialName("page-next")
            val pageNext: String = "&dNext »",
        ) {
            fun usage(label: String): String = named(usage, "label" to label)
            fun help(label: String): String = named(help, "label" to label)
            fun exportUsage(label: String): String = named(exportUsage, "label" to label)
            fun importUsage(label: String): String = named(importUsage, "label" to label)
            fun fileMissing(name: String): String = named(fileMissing, "filename" to name)
            fun exported(count: Int, path: String): String = named(exported, "count" to count, "file" to path)
            fun header(page: Int, totalPages: Int, totalItems: Int): String = named(
                header,
                "current_page" to page,
                "last_page"    to totalPages,
                "elements"     to totalItems,
            )
            fun time(dateTime: String): String = named(time, "time" to dateTime)
            fun entry(name: String): String = named(entry, "player" to name)
        }
    }
}
