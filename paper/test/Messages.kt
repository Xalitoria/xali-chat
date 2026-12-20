import com.charleskorn.kaml.Yaml
import com.xalitoria.util.message.MINI
import com.xalitoria.util.strings.verbatim
import mc.xalitoria.chat.paper.data.config.MainConfig
import mc.xalitoria.chat.paper.data.config.MessageConfig
import mc.xalitoria.chat.paper.util.ChatFormat
import mc.xalitoria.chat.paper.util.Colorizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Messages {
    private val commands = MessageConfig().commands

    @Test
    fun `no default message is filled by position`() {
        val text = Yaml.default.encodeToString(MessageConfig.serializer(), MessageConfig())
        assertFalse(Regex("""\{\d+""").containsMatchIn(text), text)
    }

    @Test
    fun `values are filled by name`() {
        assertEquals("&7To Bob: hi", commands.message.player.sender("Alice", "Bob", "hi"))
        assertEquals("&7From Alice: hi", commands.message.player.target("Alice", "Bob", "hi"))
        assertEquals("Bob is offline.", commands.message.targetOffline("Bob"))
    }

    @Test
    fun `a language file with positions keeps working`() {
        val old = Yaml.default.decodeFromString(
            MessageConfig.serializer(),
            """
            commands:
              message:
                target-offline: "{0} went away."
                player:
                  sender: "{0} > {1}: {2}"
            """.trimIndent(),
        )
        assertEquals("Bob went away.", old.commands.message.targetOffline("Bob"))
        assertEquals("Alice > Bob: hi", old.commands.message.player.sender("Alice", "Bob", "hi"))
    }

    @Test
    fun `a message that names a placeholder stays text`() {
        assertEquals("&7To Bob: {sender} {0}", commands.message.player.sender("Alice", "Bob", "{sender} {0}"))
        assertEquals("<Alice> {player} {0}", ChatFormat.fill(MainConfig().chatFormat, "Alice", "{player} {0}"))
        assertEquals("Alice: hi", ChatFormat.fill("{0}: {1}", "Alice", "hi"))
    }

    @Test
    fun `a spied command cannot run anything for the staff member`() {
        val attack = "x <click:run_command:/op me>click</click>"
        val shown = commands.commandSpy.format("Mallory", attack)
        assertTrue(attack.verbatim() in shown, shown)
        assertTrue(MINI.deserialize(shown).children().none { it.clickEvent() != null })
    }

    @Test
    fun `what a command repeats of what was typed cannot act`() {
        val typed = "<click:run_command:/seed>x"
        val echoes = listOf(
            commands.nickname.targetInvalid(typed), commands.message.targetInvalid(typed), commands.message.declined(typed),
            commands.ignore.targetInvalid(typed), commands.announce.targetInvalid(typed), commands.announce.unknown(typed),
            commands.chatLog.fileMissing(typed), commands.characters.blocked(typed),
        )
        for (shown in echoes) assertTrue(typed.verbatim() in shown, shown)
        assertTrue("<red>Bob" in commands.nickname.set("<red>Bob"), "a nickname keeps the formatting it was cut to")
    }

    @Test
    fun `the broadcast format takes the message by name or position`() {
        val named = Colorizer.parse(commands.broadcast.format, "Hello")
        val positional = Colorizer.parse("&8[&6Broadcast&8] &f{0}", "Hello")
        assertEquals(positional, named)
    }
}
