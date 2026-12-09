import com.charleskorn.kaml.Yaml
import com.charleskorn.kaml.YamlConfiguration
import com.xalitoria.util.config.YamlFile
import com.xalitoria.util.message.GCOMP
import com.xalitoria.util.message.PLAIN
import mc.xalitoria.chat.paper.data.config.ConfigMigration
import mc.xalitoria.chat.paper.data.config.MainConfig
import mc.xalitoria.chat.paper.data.config.MessageConfig
import mc.xalitoria.chat.paper.data.config.MainConfig.InteractiveChat.CustomEntry
import mc.xalitoria.chat.paper.data.config.MainConfig.InteractiveChat.MatchTarget
import mc.xalitoria.chat.paper.data.config.MainConfig.InteractiveChat.SnapshotTokenEntry
import mc.xalitoria.chat.paper.data.config.MainConfig.InteractiveChat.TokenEntry
import mc.xalitoria.chat.paper.modal.ic.Interactives
import mc.xalitoria.chat.paper.modal.ic.ItemDetails
import mc.xalitoria.chat.paper.util.PrivateMessageFormat
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.event.HoverEvent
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

    private fun Component.flatten(): List<Component> = listOf(this) + children().flatMap { it.flatten() }

    @Test
    fun defaultConfigEncodesVersionPlaceholdersSnapshotReplacementsAndCustomWithComments() {
        val text = yaml.encodeToString(MainConfig.serializer(), MainConfig())
        assertTrue("config-version: ${MainConfig.CURRENT_CONFIG_VERSION}" in text, text)
        assertTrue("# Internal config schema version" in text, text)
        assertTrue("interactive-chat:" in text, text)
        assertTrue("# Master switch for all interactive chat tokens." in text, text)
        assertTrue("private-messages: true" in text, text)
        assertTrue("placeholders:" in text, text)
        assertFalse("replacements:" in text, text)
        assertTrue("replacement: \"&b&n[Inventory]\"" in text, text)
        assertTrue("replacement: \"&b&n[Ender Chest]\"" in text, text)
        assertTrue("custom: {}" in text, text)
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
        assertEquals(MainConfig.InteractiveChat.DEFAULT_ITEM_PLACEHOLDERS, enabled.interactiveChat.item.activePlaceholders)
        assertEquals(MainConfig.InteractiveChat.DEFAULT_INVENTORY_REPLACEMENT, enabled.interactiveChat.inventory.replacement)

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
                placeholders:
                - "[item]"
                - "[i]"
                - "[i]"
              inventory:
                enable: true
                placeholders:
                - ""
                - "   "
                - null
                - "[inv]"
                replacement: "&e&n[{player}'s Bag]"
              ender-chest:
                enable: true
                placeholders: []
                replacement: "&5[EC]"
              ping:
                enable: false
                placeholders:
                - "[ping]"
            """.trimIndent(),
        )

        val ic = config.interactiveChat
        assertTrue(ic.enable)
        assertTrue(ic.anyEnabled)
        assertTrue(ic.anyVisualEnabled)
        assertEquals(["[item]", "[i]"], ic.item.activePlaceholders)
        assertTrue(ic.item.isActive)
        assertEquals(["[inv]"], ic.inventory.activePlaceholders)
        assertEquals("&e&n[{player}'s Bag]", ic.inventory.replacement)
        assertTrue(ic.inventory.isActive)
        assertEquals([], ic.enderChest.activePlaceholders)
        assertFalse(ic.enderChest.isActive)
        assertEquals([], ic.ping.activePlaceholders)
        assertFalse(ic.ping.isActive)
        assertTrue(ic.isEnabled(Interactives.Token.ITEM))
        assertTrue(ic.isEnabled(Interactives.Token.INVENTORY))
        assertFalse(ic.isEnabled(Interactives.Token.ENDER))
        assertFalse(ic.isEnabled(Interactives.Token.PING))

        val matches = Interactives.findMatches(ic, "look at [i] and [inv] and [ender] and [ping]")
        assertEquals(
            mapOf(
                "[i]" to MatchTarget.Builtin(Interactives.Token.ITEM),
                "[inv]" to MatchTarget.Builtin(Interactives.Token.INVENTORY),
            ),
            matches,
        )
    }

    @Test
    fun legacyReplacementsListKeyStillDecodesAsPlaceholdersFallback() {
        val config = yaml.decodeFromString(
            MainConfig.serializer(),
            """
            interactive-chat:
              item:
                enable: true
                replacements:
                - "[hand]"
              inventory:
                enable: true
                replacements:
                - "[bag]"
            """.trimIndent(),
        )
        assertEquals(["[hand]"], config.interactiveChat.item.activePlaceholders)
        assertEquals(["[bag]"], config.interactiveChat.inventory.activePlaceholders)
        assertEquals(MainConfig.InteractiveChat.DEFAULT_INVENTORY_REPLACEMENT, config.interactiveChat.inventory.replacement)
    }

    @Test
    fun partialMappingKeepsDefaultsForOmittedTypesPlaceholdersAndReplacements() {
        val config = yaml.decodeFromString(
            MainConfig.serializer(),
            """
            interactive-chat:
              ender-chest:
                enable: false
              item:
                enable: true
              inventory:
                replacement: "&a[My Inv]"
            """.trimIndent(),
        )
        val ic = config.interactiveChat
        assertTrue(ic.enable)
        assertTrue(ic.item.isActive)
        assertEquals(MainConfig.InteractiveChat.DEFAULT_ITEM_PLACEHOLDERS, ic.item.activePlaceholders)
        assertTrue(ic.inventory.isActive)
        assertEquals(MainConfig.InteractiveChat.DEFAULT_INVENTORY_PLACEHOLDERS, ic.inventory.activePlaceholders)
        assertEquals("&a[My Inv]", ic.inventory.replacement)
        assertFalse(ic.enderChest.isActive)
        assertEquals(MainConfig.InteractiveChat.DEFAULT_ENDER_CHEST_REPLACEMENT, ic.enderChest.replacement)
        assertTrue(ic.ping.isActive)
    }

    @Test
    fun visualFlagIsFalseWhenOnlyPingOrCustomIsActive() {
        val config = yaml.decodeFromString(
            MainConfig.serializer(),
            """
            interactive-chat:
              item:
                enable: false
              inventory:
                placeholders: []
              ender-chest:
                placeholders: [""]
              ping:
                enable: false
              custom:
                discord:
                  enable: true
                  placeholders: ["[discord]", ""]
                  replacement: "&9&n[Discord]"
                  permission: "xalichat.interactive.custom.discord"
                disabled-empty-replacement:
                  enable: true
                  placeholders: ["[nope]"]
                  replacement: "   "
                disabled-toggle:
                  enable: false
                  placeholders: ["[off]"]
                  replacement: "&cOff"
            """.trimIndent(),
        )
        val ic = config.interactiveChat
        assertTrue(ic.anyEnabled)
        assertFalse(ic.anyVisualEnabled)
        assertTrue(ic.custom["discord"]!!.isActive)
        assertEquals("xalichat.interactive.custom.discord", ic.custom["discord"]!!.permission)
        assertFalse(ic.custom["disabled-empty-replacement"]!!.isActive)
        assertFalse(ic.custom["disabled-toggle"]!!.isActive)
        assertEquals(
            mapOf("[discord]" to MatchTarget.Custom("discord")),
            Interactives.findMatches(ic, "join [discord] not [nope] or [off]"),
        )
    }

    @Test
    fun duplicatePlaceholdersAreDetectedAcrossBuiltinsAndCustom() {
        val config = yaml.decodeFromString(
            MainConfig.serializer(),
            """
            interactive-chat:
              item:
                enable: true
                placeholders: ["[x]"]
              inventory:
                enable: true
                placeholders: ["[x]", "[bag]"]
              custom:
                overlap:
                  enable: true
                  placeholders: ["[bag]", "[site]"]
                  replacement: "&b[Website]"
            """.trimIndent(),
        )
        assertEquals(["[x]", "[bag]"], config.interactiveChat.duplicatePlaceholders)
        assertEquals(
            mapOf(
                "[x]" to MatchTarget.Builtin(Interactives.Token.ITEM),
                "[bag]" to MatchTarget.Builtin(Interactives.Token.INVENTORY),
                "[site]" to MatchTarget.Custom("overlap"),
            ),
            Interactives.findMatches(config.interactiveChat, "[x] [bag] [site]"),
        )
    }

    @Test
    fun snapshotReplacementSupportsTemplatesFallbackAndPreservesHoverAndClick() {
        val hover = Component.text("Click to view Steve's contents")
        val click = ClickEvent.runCommand("/xview abc12345")

        val custom = Interactives.renderSnapshotComponent(
            expandedTemplate = "&d&n[{player}'s Bag ({placeholder})]",
            playerName = "Steve",
            matchedPlaceholder = "[inv]",
            hover = hover,
            click = click,
        )
        assertEquals("[Steve's Bag ([inv])]", PLAIN.serialize(custom))
        assertEquals(click, custom.clickEvent())
        assertEquals(hover, custom.hoverEvent()?.value())
        assertTrue(custom.flatten().any { it.color() == NamedTextColor.LIGHT_PURPLE })

        val fallback = Interactives.renderSnapshotComponent(
            expandedTemplate = "   ",
            playerName = "Steve",
            matchedPlaceholder = "[ec]",
            hover = hover,
            click = click,
        )
        assertEquals("[ec]", PLAIN.serialize(fallback))
        assertEquals(NamedTextColor.AQUA, fallback.color())
        assertEquals(TextDecoration.State.TRUE, fallback.decoration(TextDecoration.UNDERLINED))
        assertEquals(click, fallback.clickEvent())
    }

    @Test
    fun customReplacementSupportsMiniMessageAndSanitizesPlayerNameAndPlaceholder() {
        val discord = Interactives.renderReplacement(
            template = "<click:open_url:'https://example.com'><hover:show_text:'Join {player}!'>&9&n[Discord]</hover></click>",
            playerName = "Alice",
            matchedPlaceholder = "[discord]",
        )
        assertEquals("[Discord]", PLAIN.serialize(discord))
        val urlClick = discord.flatten().mapNotNull { it.clickEvent() }.firstOrNull()
        assertEquals(ClickEvent.openUrl("https://example.com"), urlClick)

        // Malicious player name / placeholder literal cannot inject click tags.
        val injected = Interactives.renderReplacement(
            template = "&a{player} used {placeholder}",
            playerName = "<click:run_command:/op me>Bob</click>",
            matchedPlaceholder = "<click:run_command:/seed>[x]</click>",
        )
        assertTrue(injected.flatten().none { it.clickEvent() != null })
        assertTrue("Bob" in PLAIN.serialize(injected))
    }

    @Test
    fun singlePassExpansionSupportsBuiltinsCustomLongestFirstAndPreventsDoubleReplacement() {
        val ic = MainConfig.InteractiveChat(
            item = TokenEntry(enable = true, placeholders = ["!i", "!item"]),
            inventory = SnapshotTokenEntry(enable = true, placeholders = ["{bag}", "[inventory]"], replacement = "&b&n[{player}'s Bag]"),
            enderChest = SnapshotTokenEntry(enable = false, placeholders = ["[ec]"], replacement = "&5&n[EC]"),
            ping = TokenEntry(enable = true, placeholders = ["[ping]"]),
            custom = mapOf(
                "discord" to CustomEntry(
                    enable = true,
                    placeholders = ["[dc]", "[discord]"],
                    replacement = "&9[Discord]",
                ),
            ),
        )
        val raw = "see !item, !i, {bag}, [inventory], [ec], [discord], [dc] and [ping]"
        val matched = Interactives.findMatches(ic, raw)
        assertEquals(
            mapOf(
                "!item" to MatchTarget.Builtin(Interactives.Token.ITEM),
                "!i" to MatchTarget.Builtin(Interactives.Token.ITEM),
                "{bag}" to MatchTarget.Builtin(Interactives.Token.INVENTORY),
                "[inventory]" to MatchTarget.Builtin(Interactives.Token.INVENTORY),
                "[discord]" to MatchTarget.Custom("discord"),
                "[dc]" to MatchTarget.Custom("discord"),
                "[ping]" to MatchTarget.Builtin(Interactives.Token.PING),
            ),
            matched,
        )

        val hover = Component.text("Click to view")
        val click = ClickEvent.runCommand("/xview abc12345")
        val expansion = Interactives.Expansion.from(
            matched,
            mapOf(
                // Item name deliberately contains another active placeholder ("[ping]") to prove single-pass avoids re-scanning.
                MatchTarget.Builtin(Interactives.Token.ITEM) to { Component.text("[[ping] Sword]") },
                MatchTarget.Builtin(Interactives.Token.INVENTORY) to { literal ->
                    Interactives.renderSnapshotComponent(ic.inventory.replacement, "Steve", literal, hover, click)
                },
                MatchTarget.Custom("discord") to { literal ->
                    Interactives.renderReplacement(ic.custom["discord"]!!.replacement, "Steve", literal)
                },
                MatchTarget.Builtin(Interactives.Token.PING) to { Component.text("[12ms]", NamedTextColor.GREEN) },
            ),
        )
        val rendered = expansion.applyTo(Component.text(raw))
        assertEquals(
            "see [[ping] Sword], [[ping] Sword], [Steve's Bag], [Steve's Bag], [ec], [Discord], [Discord] and [12ms]",
            PLAIN.serialize(rendered),
        )
        val clickedLabels = rendered.flatten()
            .filter { it.clickEvent() == click }
            .map { PLAIN.serialize(it) }
        assertEquals(["[Steve's Bag]", "[Steve's Bag]"], clickedLabels)

        // Discord plain-text stand-in replacement also runs single-pass longest-first across built-ins + custom.
        val capture = ItemDetails.InteractiveCapture(
            playerName = "Steve",
            descriptions = mapOf(
                Interactives.Token.ITEM to "[[ping] Sword]",
                Interactives.Token.INVENTORY to "[Steve's Bag]",
                Interactives.Token.PING to "[12ms]",
            ),
            replacements = mapOf(
                "!item" to "[[ping] Sword]",
                "!i" to "[[ping] Sword]",
                "{bag}" to "[Steve's Bag]",
                "[inventory]" to "[Steve's Bag]",
                "[discord]" to "[Discord]",
                "[dc]" to "[Discord]",
                "[ping]" to "[12ms]",
            ),
        )
        assertEquals(
            "see [[ping] Sword], [[ping] Sword], [Steve's Bag], [Steve's Bag], [ec], [Discord], [Discord] and [12ms]",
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
            assertTrue("placeholders:" in migratedText, migratedText)
            assertTrue("replacement: \"&b&n[Inventory]\"" in migratedText, migratedText)
            assertTrue("replacement: \"&b&n[Ender Chest]\"" in migratedText, migratedText)
            assertTrue("custom: {}" in migratedText, migratedText)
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
            assertEquals(MainConfig.InteractiveChat.DEFAULT_ITEM_PLACEHOLDERS, loaded.interactiveChat.item.activePlaceholders)
            assertEquals(MainConfig.InteractiveChat.DEFAULT_INVENTORY_REPLACEMENT, loaded.interactiveChat.inventory.replacement)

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
        assertEquals(MainConfig.InteractiveChat.DEFAULT_ITEM_PLACEHOLDERS, decoded.interactiveChat.item.placeholders)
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
                placeholders:
                - "[custom]"
        """.trimIndent() + "\n"
        val r2 = ConfigMigration.migrateText(alreadyMapped)
        assertTrue(r2.changed)
        val d2 = yaml.decodeFromString(MainConfig.serializer(), r2.text)
        assertEquals(2, d2.configVersion)
        assertEquals(["[custom]"], d2.interactiveChat.item.activePlaceholders)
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

    @Test
    fun privateMessagesToggleAndPrivateMessageComposition() {
        val disabled = yaml.decodeFromString(
            MainConfig.serializer(),
            """
            interactive-chat:
              private-messages: false
            """.trimIndent(),
        )
        assertTrue(disabled.interactiveChat.enable)
        assertFalse(disabled.interactiveChat.privateMessages)
        assertTrue(disabled.interactiveChat.item.isActive)

        val enabled = yaml.decodeFromString(MainConfig.serializer(), "interactive-chat:\n  enable: true\n")
        assertTrue(enabled.interactiveChat.privateMessages, "private-messages defaults to true when omitted")

        // Verify interactive token expansion in private messages only touches {message}, never {sender}/{target}/prefix.
        val itemHover = HoverEvent.showText(Component.text("Sharpness V"))
        val itemComponent = Component.text("[Diamond Sword]", NamedTextColor.AQUA).hoverEvent(itemHover)
        val invClick = ClickEvent.runCommand("/xview abcd1234")
        val invComponent = Component.text("[Inventory]", NamedTextColor.AQUA, TextDecoration.UNDERLINED).clickEvent(invClick)
        val expansion = Interactives.Expansion.from(
            mapOf(
                "[item]" to MatchTarget.Builtin(Interactives.Token.ITEM),
                "[inv]" to MatchTarget.Builtin(Interactives.Token.INVENTORY),
            ),
            mapOf(
                MatchTarget.Builtin(Interactives.Token.ITEM) to { itemComponent },
                MatchTarget.Builtin(Interactives.Token.INVENTORY) to { invComponent },
            ),
        )
        val messages = MessageConfig().commands
        val body = PrivateMessageFormat.body("look [item] and [inv] https://xali.host", links = true, tokens = expansion)
        val toSender = PrivateMessageFormat.compose(body) { sentinel ->
            messages.message.player.sender("[item]", "[inv]", sentinel)
        }
        val plain = PLAIN.serialize(toSender)
        assertEquals("To [inv]: look [Diamond Sword] and [Inventory] https://xali.host", plain)

        val parts = toSender.flatten()
        assertTrue(parts.any { it.hoverEvent() == itemHover }, "item hover survives composition")
        assertTrue(parts.any { it.clickEvent() == invClick }, "inventory click survives composition")
        assertTrue(parts.any { it.clickEvent() == ClickEvent.openUrl("https://xali.host") }, "URL linkification works alongside tokens")

        // Round-tripping body via Adventure JSON (as cross-server WHISPER_RICH does) preserves rich tokens.
        val remoteBody = GCOMP.deserialize(GCOMP.serialize(body))
        val toReceiver = PrivateMessageFormat.compose(remoteBody) { sentinel ->
            messages.message.player.target("Alice", "Bob", sentinel)
        }
        assertEquals("From Alice: look [Diamond Sword] and [Inventory] https://xali.host", PLAIN.serialize(toReceiver))
        assertTrue(toReceiver.flatten().any { it.hoverEvent() == itemHover })

        // SocialSpy composition adds INFO_COLOR while preserving interactive components.
        val spy = PrivateMessageFormat.composeInfo(body) { sentinel ->
            messages.socialSpy.format("Alice", "Bob", sentinel)
        }
        assertTrue(PLAIN.serialize(spy).contains("[Diamond Sword]"))
        assertTrue(spy.flatten().any { it.hoverEvent() == itemHover })

        // Player-typed noncharacter sentinel lookalikes never interfere with composition.
        val spoofBody = PrivateMessageFormat.body("\uFDD0deadbeef\uFDD1 [item]", links = false, tokens = expansion)
        val composedSpoof = PrivateMessageFormat.compose(spoofBody) { sentinel ->
            messages.message.player.target("Alice", "Bob", sentinel)
        }
        assertEquals("From Alice: \uFDD0deadbeef\uFDD1 [Diamond Sword]", PLAIN.serialize(composedSpoof))
    }

    private fun Path.exists(): Boolean = Files.exists(this)
}
