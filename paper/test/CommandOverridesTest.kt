import com.charleskorn.kaml.Yaml
import com.charleskorn.kaml.YamlConfiguration
import mc.xalitoria.chat.paper.data.config.MainConfig
import mc.xalitoria.chat.paper.modal.command.XCommand
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CommandOverridesTest {
    private val yaml = Yaml(configuration = YamlConfiguration(strictMode = false))

    @Test
    fun defaultsEnableEveryCommandOverride() {
        val overrides = MainConfig().commandOverrides
        val keys = [
            "chat", "message", "reply", "spam", "ignore", "silence",
            "msgtoggle", "commandspy", "socialspy", "chatlog",
            "broadcast", "gbroadcast", "announce", "gannounce", "nickname",
        ]
        for (key in keys) {
            assertTrue(overrides.isEnabled(key), "expected default true for $key")
        }
    }

    @Test
    fun partialConfigLeavesUnspecifiedOverridesEnabled() {
        val config = yaml.decodeFromString(
            MainConfig.serializer(),
            """
            config-version: 2
            command-overrides:
              nickname: false
              message: false
              reply: false
              chat: false
            """.trimIndent(),
        )
        val overrides = config.commandOverrides
        assertFalse(overrides.isEnabled("nickname"))
        assertFalse(overrides.isEnabled("message"))
        assertFalse(overrides.isEnabled("reply"))
        assertFalse(overrides.isEnabled("chat"))
        assertTrue(overrides.isEnabled("ignore"))
        assertTrue(overrides.isEnabled("broadcast"))
        assertTrue(overrides.isEnabled("msgtoggle"))
        assertTrue(overrides.isEnabled("socialspy"))
    }

    @Test
    fun defaultSerializationWritesCommandOverridesWithAliasComments() {
        val rendered = yaml.encodeToString(MainConfig.serializer(), MainConfig())
        assertTrue("command-overrides:" in rendered, rendered)
        assertTrue("# /nickname, /nick" in rendered, rendered)
        assertTrue("# /message, /msg, /pm, /tell, /t, /whisper, /w" in rendered, rendered)
        assertTrue("nickname: true" in rendered, rendered)
    }

    @Test
    fun resolveAliasesIncludesPlainLabelsWhenOverrideEnabled() {
        assertEquals(
            ["chat", "xchat"],
            XCommand.resolveAliases("xalichat", ["chat"], overridePlain = true),
        )
        assertEquals(
            ["message", "msg", "xmsg", "pm", "xpm", "tell", "xtell", "t", "whisper", "xwhisper", "w"],
            XCommand.resolveAliases("xmessage", ["message", "msg", "pm", "tell", "t", "whisper", "w"], overridePlain = true),
        )
        assertEquals(
            ["reply", "r"],
            XCommand.resolveAliases("xreply", ["reply", "r"], overridePlain = true),
        )
        assertEquals(
            ["nickname", "nick", "xnick"],
            XCommand.resolveAliases("xnickname", ["nickname", "nick"], overridePlain = true),
        )
        assertEquals(
            ["ignore"],
            XCommand.resolveAliases("xignore", ["ignore"], overridePlain = true),
        )
        assertEquals(
            [],
            XCommand.resolveAliases("xview", [], overridePlain = true),
        )
    }

    @Test
    fun resolveAliasesKeepsOnlyXPrefixedLabelsWhenOverrideDisabled() {
        assertEquals(
            ["xchat"],
            XCommand.resolveAliases("xalichat", ["chat"], overridePlain = false),
        )
        assertEquals(
            ["xmsg", "xpm", "xtell", "xwhisper"],
            XCommand.resolveAliases("xmessage", ["message", "msg", "pm", "tell", "t", "whisper", "w"], overridePlain = false),
        )
        assertEquals(
            [],
            XCommand.resolveAliases("xreply", ["reply", "r"], overridePlain = false),
        )
        assertEquals(
            ["xnick"],
            XCommand.resolveAliases("xnickname", ["nickname", "nick"], overridePlain = false),
        )
        assertEquals(
            ["xbcast", "xbc"],
            XCommand.resolveAliases("xbroadcast", ["broadcast", "bcast", "bc"], overridePlain = false),
        )
        assertEquals(
            [],
            XCommand.resolveAliases("xignore", ["ignore"], overridePlain = false),
        )
        assertEquals(
            [],
            XCommand.resolveAliases("xview", [], overridePlain = false),
        )
    }
}
