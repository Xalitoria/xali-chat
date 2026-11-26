import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.runBlocking
import mc.xalitoria.chat.paper.data.LocalNicknameBackend
import mc.xalitoria.chat.paper.data.NicknameBackend.WriteResult
import mc.xalitoria.chat.paper.data.NicknameFormatting
import mc.xalitoria.chat.paper.data.NicknameFormatting.UserIdentity
import mc.xalitoria.chat.paper.data.NicknameProvider
import mc.xalitoria.chat.paper.data.config.MainConfig
import mc.xalitoria.chat.paper.data.db.DatabaseManager
import mc.xalitoria.chat.paper.data.selectNicknameProvider
import org.bukkit.OfflinePlayer
import org.bukkit.command.CommandSender
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NicknameStore {
    private fun offlinePlayer(uuid: UUID, name: String): OfflinePlayer =
        Proxy.newProxyInstance(OfflinePlayer::class.java.classLoader, arrayOf(OfflinePlayer::class.java)) { _, method, _ ->
            when (method.name) {
                "getUniqueId" -> uuid
                "getName" -> name
                else -> error("unexpected ${method.name}")
            }
        } as OfflinePlayer

    private fun sender(name: String = "CONSOLE"): CommandSender =
        Proxy.newProxyInstance(CommandSender::class.java.classLoader, arrayOf(CommandSender::class.java)) { _, method, _ ->
            when (method.name) {
                "getName" -> name
                else -> error("unexpected ${method.name}")
            }
        } as CommandSender

    @Test
    fun `provider selection prefers Essentials, then CMI, then local`() {
        assertEquals(NicknameProvider.LOCAL, selectNicknameProvider(emptySet()))
        assertEquals(NicknameProvider.LOCAL, selectNicknameProvider(setOf("PlaceholderAPI", "Vault")))
        assertEquals(NicknameProvider.ESSENTIALS, selectNicknameProvider(setOf("Essentials")))
        assertEquals(NicknameProvider.CMI, selectNicknameProvider(setOf("CMI")))
        assertEquals(NicknameProvider.ESSENTIALS, selectNicknameProvider(setOf("CMI", "Essentials")))
    }

    @Test
    fun `reset keywords accept reset and off case-insensitively`() {
        assertTrue(NicknameFormatting.isResetKeyword("reset"))
        assertTrue(NicknameFormatting.isResetKeyword("RESET"))
        assertTrue(NicknameFormatting.isResetKeyword("off"))
        assertTrue(NicknameFormatting.isResetKeyword("OFF"))
        assertTrue(NicknameFormatting.isResetKeyword("Off"))
        assertFalse(NicknameFormatting.isResetKeyword("offline"))
        assertFalse(NicknameFormatting.isResetKeyword("reset1"))
        assertFalse(NicknameFormatting.isResetKeyword("Steve"))
    }

    @Test
    fun `plain strips every supported nickname format`() {
        assertEquals("Steve", NicknameFormatting.plain("Steve"))
        assertEquals("Steve", NicknameFormatting.plain("&c&lSteve"))
        assertEquals("Steve", NicknameFormatting.plain("§c§lSteve"))
        assertEquals("Steve", NicknameFormatting.plain("§x§f§f§0§0§a§aSteve"))
        assertEquals("Steve", NicknameFormatting.plain("&#ff00aaSteve"))
        assertEquals("Steve", NicknameFormatting.plain("{#ff0000>}Steve{#0000ff<}"))
        assertEquals("Steve", NicknameFormatting.plain("<red><bold>Steve"))
        assertEquals("Steve", NicknameFormatting.plain("<gradient:#ff0000:#0000ff>Steve</gradient>"))
    }

    @Test
    fun `section legacy output matches EssentialsX format`() {
        assertEquals("Steve", NicknameFormatting.toSectionLegacy("Steve"))
        assertEquals("§c§lSteve", NicknameFormatting.toSectionLegacy("<red><bold>Steve"))
        assertEquals("§x§f§f§0§0§a§aSteve", NicknameFormatting.toSectionLegacy("<#ff00aa>Steve"))
        val gradient = NicknameFormatting.toSectionLegacy("<gradient:#ff0000:#0000ff>Hi</gradient>")
        assertTrue("§x" in gradient, "expected §x hex codes in $gradient")
        assertEquals("Hi", NicknameFormatting.plain(gradient))
    }

    @Test
    fun `ampersand legacy output matches CMI format`() {
        assertEquals("Steve", NicknameFormatting.toAmpersandLegacy("Steve"))
        assertEquals("&c&lSteve", NicknameFormatting.toAmpersandLegacy("<red><bold>Steve"))
        assertEquals("&#ff00aaSteve", NicknameFormatting.toAmpersandLegacy("<#ff00aa>Steve"))
        val gradient = NicknameFormatting.toAmpersandLegacy("<gradient:#ff0000:#0000ff>Hi</gradient>")
        assertTrue("&#" in gradient, "expected &# hex codes in $gradient")
        assertEquals("Hi", NicknameFormatting.plain(gradient))
    }

    @Test
    fun `uniqueness check strips formatting and ignores self`() {
        val alice = UUID.randomUUID()
        val bob = UUID.randomUUID()
        val charlie = UUID.randomUUID()
        val users = [
            UserIdentity(alice, "Alice", "§c§lStar"),
            UserIdentity(bob, "Bob", "&#ff00aaMoon"),
            UserIdentity(charlie, "Charlie", "   "),
        ]

        assertFalse(NicknameFormatting.isTakenByAny("star", alice, users), "a player's own nickname is not taken")
        assertTrue(NicknameFormatting.isTakenByAny("star", bob, users), "another player's formatted nickname counts")
        assertTrue(NicknameFormatting.isTakenByAny("MOON", alice, users), "comparison is case-insensitive")
        assertTrue(NicknameFormatting.isTakenByAny("charlie", alice, users), "another player's real name counts")
        assertFalse(NicknameFormatting.isTakenByAny("charlie", charlie, users), "a player's own real name is not taken")
        assertFalse(NicknameFormatting.isTakenByAny("nova", alice, users))
    }

    @Test
    fun `local backend stores, checks uniqueness and clears nicknames in sqlite`() = runBlocking<Unit> {
        val dir = Files.createTempDirectory("xalichat-nick-test")
        val dbFile = dir.resolve("test.db").toFile()
        val source = HikariDataSource(HikariConfig().apply {
            jdbcUrl = "jdbc:sqlite:${dbFile.absolutePath}"
            driverClassName = "org.sqlite.JDBC"
            maximumPoolSize = 1
        })
        try {
            DatabaseManager.attach(source, MainConfig.Database(serverName = "test"))
            val alice = UUID.randomUUID()
            val bob = UUID.randomUUID()
            val alicePlayer = offlinePlayer(alice, "Alice")
            val console = sender()

            assertNull(LocalNicknameBackend.get(alice))
            assertFalse(LocalNicknameBackend.isTaken("star", bob))

            assertEquals(WriteResult.Saved("<red>Star"), LocalNicknameBackend.set(console, alicePlayer, "<red>Star", "star"))
            assertEquals("<red>Star", LocalNicknameBackend.get(alice))
            assertTrue(LocalNicknameBackend.isTaken("star", bob))
            assertFalse(LocalNicknameBackend.isTaken("star", alice))

            assertEquals(WriteResult.Saved(null), LocalNicknameBackend.clear(console, alicePlayer))
            assertNull(LocalNicknameBackend.get(alice))
            assertFalse(LocalNicknameBackend.isTaken("star", bob))
        } finally {
            DatabaseManager.close()
            dir.toFile().deleteRecursively()
        }
    }
}
