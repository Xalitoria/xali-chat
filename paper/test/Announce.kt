import com.xalitoria.chat.announce.Announcement
import com.xalitoria.util.config.YamlFile
import mc.xalitoria.chat.paper.data.config.MessageConfig
import mc.xalitoria.chat.paper.modal.announce.Announcements
import java.nio.file.Files
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals

class Announce {
    @Test
    fun checkDecidesWhetherAnAnnouncementCanStart() {
        val enabled = Announcement(enable = true, servers = ["lobby"])
        val disabled = Announcement(enable = false, servers = ["lobby"])

        assertEquals(Announcements.Result.UNKNOWN, Announcements.check(null, "lobby", respectServers = false, hasPlayers = false))
        assertEquals(Announcements.Result.DISABLED, Announcements.check(disabled, "survival", respectServers = true, hasPlayers = false))
        assertEquals(Announcements.Result.SKIPPED_SERVER, Announcements.check(enabled, "survival", respectServers = true, hasPlayers = false))
        assertEquals(Announcements.Result.NOBODY_ONLINE, Announcements.check(enabled, "survival", respectServers = false, hasPlayers = false))
        assertEquals(Announcements.Result.NOBODY_ONLINE, Announcements.check(enabled, "lobby", respectServers = true, hasPlayers = false))
        assertEquals(Announcements.Result.STARTED, Announcements.check(enabled, "lobby", respectServers = true, hasPlayers = true))
        assertEquals(Announcements.Result.STARTED, Announcements.check(enabled, "survival", respectServers = false, hasPlayers = true))
    }

    @Test
    fun olderLanguageFilesKeepDefaultsForEmptyServerMessages() {
        val folder = Files.createTempDirectory("chat-lang")
        try {
            val file = folder.resolve("en-us.yml")
            file.writeText(
                """
                commands:
                  announce:
                    played-for-all: "Ran {0}"
                """.trimIndent() + "\n",
            )
            val loaded = YamlFile(file, MessageConfig.serializer(), ::MessageConfig)
            loaded.load()
            val msg = loaded.data.commands.announce
            assertEquals("Ran welcome", msg.playedForAll("welcome"))
            assertEquals("Nobody is online here, so announcement 'welcome' did not run.", msg.nobodyOnline("welcome"))
            assertEquals("A global announcement needs a player online here to carry it, so 'welcome' did not run anywhere.", msg.nobodyToCarry("welcome"))
            assertEquals("Nobody is online on any server announcement 'welcome' applies to, so it did not run.", msg.nobodyOnTargets("welcome"))
            val bcast = loaded.data.commands.broadcast
            assertEquals("Nobody is online here, so the broadcast was not sent.", bcast.nobodyOnline)
            assertEquals("A global broadcast needs a player online here to carry it, so it was not sent anywhere.", bcast.nobodyToCarry)

            file.writeText(
                """
                commands:
                  announce:
                    nobody-online: "Empty: {0}"
                    nobody-to-carry: "No carrier: {0}"
                    nobody-on-targets: "No targets: {0}"
                  broadcast:
                    nobody-online: "Empty broadcast"
                    nobody-to-carry: "No broadcast carrier"
                """.trimIndent() + "\n",
            )
            loaded.load()
            assertEquals("Empty: welcome", loaded.data.commands.announce.nobodyOnline("welcome"))
            assertEquals("No carrier: welcome", loaded.data.commands.announce.nobodyToCarry("welcome"))
            assertEquals("No targets: welcome", loaded.data.commands.announce.nobodyOnTargets("welcome"))
            assertEquals("Empty broadcast", loaded.data.commands.broadcast.nobodyOnline)
            assertEquals("No broadcast carrier", loaded.data.commands.broadcast.nobodyToCarry)
        } finally {
            folder.toFile().deleteRecursively()
        }
    }
}
