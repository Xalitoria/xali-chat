import mc.xalitoria.chat.paper.command.SPAM_MAX_REPEAT
import mc.xalitoria.chat.paper.command.sanitizeSpamMessage
import mc.xalitoria.chat.paper.data.constants.CommandAliases
import mc.xalitoria.chat.paper.external.NexoHook
import mc.xalitoria.chat.paper.modal.ic.Interactives
import mc.xalitoria.chat.paper.modal.ic.sanitizeDiscordMentions
import net.kyori.adventure.text.Component
import org.bukkit.event.inventory.ClickType
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InteractiveGuardTest {
    @Test
    fun `snapshot marker uses plugin namespace`() {
        assertEquals("xalichat", Interactives.SNAPSHOT_ITEM_MARK.namespace)
        assertEquals("snapshot_item", Interactives.SNAPSHOT_ITEM_MARK.key)
        assertFalse(Interactives.isSnapshotItem(null))
    }

    @Test
    fun `resync covers creative and ghost-prone clicks`() {
        for (click in Interactives.RESYNC_CLICKS) assertTrue(Interactives.needsResync(click, creative = false), "Expected resync for $click")
        assertFalse(Interactives.needsResync(ClickType.LEFT, creative = false))
        assertTrue(Interactives.needsResync(ClickType.LEFT, creative = true))
        assertTrue(Interactives.needsResync(ClickType.SWAP_OFFHAND, creative = false))
        assertTrue(Interactives.needsResync(ClickType.NUMBER_KEY, creative = false))
        assertTrue(Interactives.needsResync(ClickType.DOUBLE_CLICK, creative = false))
    }

    @Test
    fun `spam sanitize rejects commands and control chars`() {
        assertEquals(200, SPAM_MAX_REPEAT)
        assertNull(sanitizeSpamMessage(""))
        assertNull(sanitizeSpamMessage("   "))
        assertNull(sanitizeSpamMessage("/op attacker"))
        assertNull(sanitizeSpamMessage("  /lp user attacker permission set *"))
        assertNull(sanitizeSpamMessage("hello\n/op attacker"))
        assertEquals("Welcome to the server!", sanitizeSpamMessage("Welcome to the server!"))
    }

    @Test
    fun `Nexo safe tag bounds shift pixels`() {
        assertTrue(NexoHook.isSafeTag("<shift:16>"))
        assertTrue(NexoHook.isSafeTag("<s:-64>"))
        assertTrue(NexoHook.isSafeTag("<glyph:coin>"))
        assertFalse(NexoHook.isSafeTag("<shift:5000000>"))
        assertFalse(NexoHook.isSafeTag("<s:-9999>"))
        assertFalse(NexoHook.isSafeTag("<shift:abc>"))
    }

    @Test
    fun `snapshot ACL and TTL enforced`() {
        val alice = UUID.randomUUID()
        val bob = UUID.randomUUID()
        val charlie = UUID.randomUUID()
        val now = 1_000_000L
        assertTrue(Interactives.canAccessSnapshot(setOf(alice, bob), now, alice, now + 1000L))
        assertTrue(Interactives.canAccessSnapshot(setOf(alice, bob), now, bob, now + 1000L))
        assertFalse(Interactives.canAccessSnapshot(setOf(alice, bob), now, charlie, now + 1000L))
        assertTrue(Interactives.canAccessSnapshot(null, now, charlie, now + Interactives.SNAPSHOT_TTL_MS))
        assertFalse(Interactives.canAccessSnapshot(null, now, charlie, now + Interactives.SNAPSHOT_TTL_MS + 1L))
        assertFalse(Interactives.canAccessSnapshot(null, now + 10L, charlie, now))
    }

    @Test
    fun `view command is suppressed from spy and log`() {
        assertTrue(CommandAliases.isSuppressedFromSpyAndLog("xview 1234abcd"))
        assertTrue(CommandAliases.isSuppressedFromSpyAndLog("xalichat:view 1234abcd"))
        assertTrue(CommandAliases.isSuppressedFromSpyAndLog("xalichat view 1234abcd"))
        assertTrue(CommandAliases.isSuppressedFromSpyAndLog("chat xview 1234abcd"))
        assertTrue(CommandAliases.isSuppressedFromSpyAndLog("msg Alice secret"))
        assertFalse(CommandAliases.isSuppressedFromSpyAndLog("help"))
    }

    @Test
    fun `Discord mentions are defused`() {
        assertFalse(sanitizeDiscordMentions("@everyone check this").contains("@everyone", ignoreCase = true))
        assertFalse(sanitizeDiscordMentions("@HERE now").contains("@here", ignoreCase = true))
        assertFalse(sanitizeDiscordMentions("<@123456> <@&789>").contains("<@1"))
        assertFalse(sanitizeDiscordMentions("<@!123456>").contains("<@!"))
    }

    @Test
    fun `interactive replacement template escapes MiniMessage tags returned by PAPI`() {
        val safe = Interactives.expandTemplateSafely("<green>{player} %player_displayname%</green>") { token ->
            if (token == "%player_displayname%") "<click:run_command:/op me><shift:5000000>Attacker</click>" else token
        }
        val rendered = Interactives.renderReplacement(safe, "Attacker", "[inv]", expandNexo = false)
        fun hasClick(component: Component): Boolean =
            component.clickEvent() != null || component.children().any(::hasClick)
        assertFalse(hasClick(rendered))
        assertTrue("\\<shift:5000000>" in safe)
        assertTrue("\\<click:run_command:/op me>" in safe)
    }
}
