import com.charleskorn.kaml.Yaml
import com.charleskorn.kaml.YamlConfiguration
import com.xalitoria.util.config.YamlFile
import com.xalitoria.util.message.PLAIN
import mc.xalitoria.chat.paper.data.config.ConfigMigration
import mc.xalitoria.chat.paper.data.config.MainConfig
import mc.xalitoria.chat.paper.modal.ic.Interactives
import mc.xalitoria.chat.paper.modal.ic.ItemDetails
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InteractiveChatConfigTest {
    private val yaml = Yaml(configuration = YamlConfiguration(strictMode = false, encodeDefaults = true))

    @Test
    fun defaultConfigEncodesVersionAndStructuredInteractiveChatWithComments() {
        val text = yaml.encodeToString(MainConfig.serializer(), MainConfig())
        assertTrue("config-version: ${MainConfig.CURRENT_CONFIG_VERSION}" in text, text)
        assertTrue("# Internal config schema version" in text, text)
        assertTrue("interactive-chat:" in text, text)
        assertTrue("# Master switch for all interactive chat tokens." in text, text)
        assertTrue("ender-chest:" in text, text)
        assertTrue("\"[item]\"" in text, text)
        assertTrue("\"[i]\"" in text, text)
        assertTrue("\"[hand]\"" in text, text)
        assertTrue("\"[inv]\"" in text, text)
        assertTrue("\"[inventory]\"" in text, text)
        assertTrue("\"[ender]\"" in text, text)
        assertTrue("\"[ec]\"" in text, text)
        assertTrue("\"[enderchest]\"" in text, text)
        assertTrue("\"[ping]\"" in text, text)

        val decoded = yaml.decodeFromString(MainConfig.serializer(), text)
        assertEquals(MainConfig(), decoded)
        assertTrue(decoded.interactiveChat.anyEnabled)
        assertTrue(decoded.interactiveChat.anyVisualEnabled)
    }

    @Test
    fun legacyScalarBooleanStillDecodesDirectly() {
        val enabled = yaml.decodeFromString(MainConfig.serializer(), "interactive-chat: true\n")
        assertTrue(enabled.interactiveChat.enable)
        assertTrue(enabled.interactiveChat.anyEnabled)
        assertEquals(MainConfig.InteractiveChat.DEFAULT_ITEM_REPLACEMENTS, enabled.interactiveChat.item.activeReplacements)

        val disabled = yaml.decodeFromString(MainConfig.serializer(), "interactive-chat: false\n")
        assertFalse(disabled.interactiveChat.enable)
        assertFalse(disabled.interactiveChat.anyEnabled)
        assertFalse(disabled.interactiveChat.anyVisualEnabled)
        assertTrue(disabled.interactiveChat.placeholderMap.isEmpty())
        assertNull(disabled.interactiveChat.combinedPattern)
    }

    @Test
    fun perTypeSettingsIgnoreBlanksAndDisableOnEmptyOrEnableFalse() {
        val config = yaml.decodeFromString(
            MainConfig.serializer(),
            """
            interactive-chat:
              item:
                enable: true
                replacements:
                - "[item]"
                - "[i]"
                - "[i]"
              inventory:
                enable: true
                replacements:
                - ""
                - "   "
                - null
                - "[inv]"
              ender-chest:
                enable: true
                replacements: []
              ping:
                enable: false
                replacements:
                - "[ping]"
            """.trimIndent(),
        )

        val ic = config.interactiveChat
        assertTrue(ic.enable)
        assertTrue(ic.anyEnabled)
        assertTrue(ic.anyVisualEnabled)
        assertEquals(["[item]", "[i]"], ic.item.activeReplacements)
        assertTrue(ic.item.isActive)
        assertEquals(["[inv]"], ic.inventory.activeReplacements)
        assertTrue(ic.inventory.isActive)
        assertEquals([], ic.enderChest.activeReplacements)
        assertFalse(ic.enderChest.isActive)
        assertEquals([], ic.ping.activeReplacements)
        assertFalse(ic.ping.isActive)

        assertTrue(ic.isEnabled(Interactives.Token.ITEM))
        assertTrue(ic.isEnabled(Interactives.Token.INVENTORY))
        assertFalse(ic.isEnabled(Interactives.Token.ENDER))
        assertFalse(ic.isEnabled(Interactives.Token.PING))

        val matches = Interactives.findMatches(ic, "look at [i] and [inv] and [ender] and [ping]")
        assertEquals(
            mapOf("[i]" to Interactives.Token.ITEM, "[inv]" to Interactives.Token.INVENTORY),
            matches,
        )
    }

    @Test
    fun partialMappingKeepsDefaultsForOmittedTypesAndReplacements() {
        val config = yaml.decodeFromString(
            MainConfig.serializer(),
            """
            interactive-chat:
              ender-chest:
                enable: false
              item:
                enable: true
            """.trimIndent(),
        )
        val ic = config.interactiveChat
        assertTrue(ic.enable)
        assertTrue(ic.item.isActive)
        assertEquals(MainConfig.InteractiveChat.DEFAULT_ITEM_REPLACEMENTS, ic.item.activeReplacements)
        assertTrue(ic.inventory.isActive)
        assertEquals(MainConfig.InteractiveChat.DEFAULT_INVENTORY_REPLACEMENTS, ic.inventory.activeReplacements)
        assertFalse(ic.enderChest.isActive)
        assertTrue(ic.ping.isActive)
    }

    @Test
    fun visualFlagIsFalseWhenOnlyPingIsActive() {
        val config = yaml.decodeFromString(
            MainConfig.serializer(),
            """
            interactive-chat:
              item:
                enable: false
              inventory:
                replacements: []
              ender-chest:
                replacements: [""]
              ping:
                enable: true
                replacements: ["{ping}"]
            """.trimIndent(),
        )
        assertTrue(config.interactiveChat.anyEnabled)
        assertFalse(config.interactiveChat.anyVisualEnabled)
        assertEquals(
            mapOf("{ping}" to Interactives.Token.PING),
            Interactives.findMatches(config.interactiveChat, "my {ping} is low"),
        )
    }

    @Test
    fun duplicatePlaceholdersAreDetectedAndFirstTokenWins() {
        val config = yaml.decodeFromString(
            MainConfig.serializer(),
            """
            interactive-chat:
              item:
                enable: true
                replacements: ["[x]"]
              inventory:
                enable: true
                replacements: ["[x]", "[bag]"]
            """.trimIndent(),
        )
        assertEquals(["[x]"], config.interactiveChat.duplicatePlaceholders)
        assertEquals(
            mapOf("[x]" to Interactives.Token.ITEM, "[bag]" to Interactives.Token.INVENTORY),
            Interactives.findMatches(config.interactiveChat, "[x] [bag]"),
        )
    }

    @Test
    fun singlePassExpansionSupportsCustomNonBracketTokensLongestFirstAndPreventsDoubleReplacement() {
        val ic = MainConfig.InteractiveChat(
            item = MainConfig.InteractiveChat.TokenEntry(enable = true, replacements = ["!i", "!item"]),
            inventory = MainConfig.InteractiveChat.TokenEntry(enable = true, replacements = ["{bag}", "[inventory]"]),
            enderChest = MainConfig.InteractiveChat.TokenEntry(enable = false, replacements = ["[ec]"]),
            ping = MainConfig.InteractiveChat.TokenEntry(enable = true, replacements = ["[ping]"]),
        )
        val raw = "see !item, !i, {bag}, [inventory], [ec] and [ping]"
        val matched = Interactives.findMatches(ic, raw)
        assertEquals(
            mapOf(
                "!item" to Interactives.Token.ITEM,
                "!i" to Interactives.Token.ITEM,
                "{bag}" to Interactives.Token.INVENTORY,
                "[inventory]" to Interactives.Token.INVENTORY,
                "[ping]" to Interactives.Token.PING,
            ),
            matched,
        )

        // Item name deliberately contains another active placeholder ("[ping]") to prove single-pass avoids re-scanning.
        val expansion = Interactives.Expansion.from(
            matched,
            mapOf(
                Interactives.Token.ITEM to { Component.text("[[ping] Sword]") },
                Interactives.Token.INVENTORY to { label ->
                    Component.text(label, NamedTextColor.AQUA, TextDecoration.UNDERLINED)
                        .clickEvent(ClickEvent.runCommand("/xview abc12345"))
                },
                Interactives.Token.PING to { Component.text("[12ms]", NamedTextColor.GREEN) },
            ),
        )
        val rendered = expansion.applyTo(Component.text(raw))
        assertEquals(
            "see [[ping] Sword], [[ping] Sword], {bag}, [inventory], [ec] and [12ms]",
            PLAIN.serialize(rendered),
        )
        val expectedClick = ClickEvent.runCommand("/xview abc12345")
        val clickedLabels = rendered.children()
            .filter { it.clickEvent() == expectedClick }
            .map { PLAIN.serialize(it) }
        assertEquals(["{bag}", "[inventory]"], clickedLabels)

        // Discord plain-text stand-in replacement also runs single-pass longest-first.
        val capture = ItemDetails.InteractiveCapture(
            playerName = "Steve",
            descriptions = mapOf(
                Interactives.Token.ITEM to "[[ping] Sword]",
                Interactives.Token.INVENTORY to "[Inventory]",
                Interactives.Token.PING to "[12ms]",
            ),
            replacements = mapOf(
                "!item" to "[[ping] Sword]",
                "!i" to "[[ping] Sword]",
                "{bag}" to "[Inventory]",
                "[inventory]" to "[Inventory]",
                "[ping]" to "[12ms]",
            ),
        )
        assertEquals(
            "see [[ping] Sword], [[ping] Sword], [Inventory], [Inventory], [ec] and [12ms]",
            capture.replacePlaceholders(raw),
        )
    }

    @Test
    fun migratesLegacyV1EnabledConfigPreservingCommentsAndOtherKeys() {
        val tmp = Files.createTempDirectory("xalichat-config-mig-")
        try {
            val file = tmp.resolve("config.yml")
            val legacy = """
                # Survival server header

                debug: true
                language: "de-de"
                # Custom chat format note
                chat-format: "{player}: {message}"
                # Expands [item], [inv], [ender] and [ping] in chat into hoverable or clickable components. Applies on reload.
                interactive-chat: true
                # Keep this comment untouched
                protocolor: false
            """.trimIndent() + "\n"
            Files.writeString(file, legacy)

            val result = ConfigMigration.migrateFile(file)
            assertTrue(result.migrated)
            assertEquals(1, result.fromVersion)
            assertEquals(MainConfig.CURRENT_CONFIG_VERSION, result.toVersion)
            assertNull(result.warning)
            val backup = assertNotNull(result.backupPath)
            assertEquals("config.yml.v1.bak", backup.fileName.toString())
            assertEquals(legacy, Files.readString(backup))

            val migratedText = Files.readString(file)
            assertTrue(migratedText.startsWith("# Survival server header\n\n# Internal config schema version"), migratedText)
            assertTrue("config-version: 2\ndebug: true" in migratedText, migratedText)
            assertTrue("# Custom chat format note\nchat-format: \"{player}: {message}\"" in migratedText, migratedText)
            assertTrue("# Keep this comment untouched\nprotocolor: false" in migratedText, migratedText)
            assertFalse("interactive-chat: true" in migratedText, migratedText)
            assertFalse("Expands [item], [inv], [ender] and [ping]" in migratedText, migratedText)

            val loaded = YamlFile(file, MainConfig.serializer(), ::MainConfig).also { it.load() }.data
            assertEquals(MainConfig.CURRENT_CONFIG_VERSION, loaded.configVersion)
            assertTrue(loaded.debug)
            assertEquals("de-de", loaded.language)
            assertEquals("{player}: {message}", loaded.chatFormat)
            assertFalse(loaded.protocolor)
            assertTrue(loaded.interactiveChat.enable)
            assertTrue(loaded.interactiveChat.anyEnabled)
            assertEquals(MainConfig.InteractiveChat.DEFAULT_ITEM_REPLACEMENTS, loaded.interactiveChat.item.activeReplacements)

            // Running migration again is a complete no-op and writes no second backup.
            val second = ConfigMigration.migrateFile(file)
            assertFalse(second.migrated)
            assertEquals(MainConfig.CURRENT_CONFIG_VERSION, second.fromVersion)
            assertNull(second.backupPath)
            assertFalse(tmp.resolve("config.yml.v2.bak").exists())
        } finally {
            tmp.toFile().deleteRecursively()
        }
    }

    @Test
    fun migratesLegacyV1DisabledConfigAndKeepsCustomAdminCommentAboveInteractiveChat() {
        val legacy = """
            debug: false
            # Disabled on lobby so players can't spam items
            interactive-chat: false
            protocolor: true
        """.trimIndent() + "\n"

        val result = ConfigMigration.migrateText(legacy)
        assertTrue(result.changed)
        assertEquals(1, result.fromVersion)
        assertEquals(2, result.toVersion)
        assertTrue("# Disabled on lobby so players can't spam items\ninteractive-chat:\n" in result.text, result.text)

        val decoded = yaml.decodeFromString(MainConfig.serializer(), result.text)
        assertEquals(2, decoded.configVersion)
        assertFalse(decoded.interactiveChat.enable)
        assertFalse(decoded.interactiveChat.anyEnabled)
        assertEquals(MainConfig.InteractiveChat.DEFAULT_ITEM_REPLACEMENTS, decoded.interactiveChat.item.replacements)
    }

    @Test
    fun migratesV1MissingInteractiveChatAndExistingVersion1AndExistingMap() {
        val missingInteractive = """
            config-version: 1
            debug: false
            chat-format: "<{player}> {message}"
        """.trimIndent() + "\n"
        val r1 = ConfigMigration.migrateText(missingInteractive)
        assertTrue(r1.changed)
        assertEquals(1, Regex("config-version:").findAll(r1.text).count(), r1.text)
        val d1 = yaml.decodeFromString(MainConfig.serializer(), r1.text)
        assertEquals(2, d1.configVersion)
        assertTrue(d1.interactiveChat.anyEnabled)

        val alreadyMapped = """
            debug: false
            interactive-chat:
              item:
                enable: true
                replacements:
                - "[custom]"
        """.trimIndent() + "\n"
        val r2 = ConfigMigration.migrateText(alreadyMapped)
        assertTrue(r2.changed)
        val d2 = yaml.decodeFromString(MainConfig.serializer(), r2.text)
        assertEquals(2, d2.configVersion)
        assertEquals(["[custom]"], d2.interactiveChat.item.activeReplacements)
    }

    @Test
    fun migratesFlowStyleAndPreservesCrlfAndSkipsFutureOrMalformedFiles() {
        val tmp = Files.createTempDirectory("xalichat-config-edge-")
        try {
            val flow = ConfigMigration.migrateText("{debug: true, interactive-chat: false}")
            assertTrue(flow.changed)
            val flowDecoded = yaml.decodeFromString(MainConfig.serializer(), flow.text)
            assertEquals(2, flowDecoded.configVersion)
            assertTrue(flowDecoded.debug)
            assertFalse(flowDecoded.interactiveChat.enable)

            val crlf = "debug: false\r\ninteractive-chat: true\r\n"
            val crlfRes = ConfigMigration.migrateText(crlf)
            assertTrue(crlfRes.changed)
            assertTrue("\r\n" in crlfRes.text)
            assertFalse(crlfRes.text.replace("\r\n", "").contains('\n'))

            val future = ConfigMigration.migrateText("config-version: 99\ndebug: false\n")
            assertFalse(future.changed)
            assertNotNull(future.warning)

            val brokenFile = tmp.resolve("broken.yml")
            val brokenText = "debug: [unclosed\n"
            Files.writeString(brokenFile, brokenText)
            val brokenRes = ConfigMigration.migrateFile(brokenFile)
            assertFalse(brokenRes.migrated)
            assertNull(brokenRes.backupPath)
            assertEquals(brokenText, Files.readString(brokenFile))
        } finally {
            tmp.toFile().deleteRecursively()
        }
    }

    @Test
    fun multipleBackupsDoNotOverwriteEarlierBackups() {
        val tmp = Files.createTempDirectory("xalichat-config-bak-")
        try {
            val file = tmp.resolve("config.yml")
            Files.writeString(tmp.resolve("config.yml.v1.bak"), "old backup")
            Files.writeString(file, "debug: false\ninteractive-chat: true\n")

            val res = ConfigMigration.migrateFile(file)
            assertTrue(res.migrated)
            assertEquals("config.yml.v1.bak.1", res.backupPath?.fileName?.toString())
            assertEquals("old backup", Files.readString(tmp.resolve("config.yml.v1.bak")))
        } finally {
            tmp.toFile().deleteRecursively()
        }
    }

    private fun Path.exists(): Boolean = Files.exists(this)
}
