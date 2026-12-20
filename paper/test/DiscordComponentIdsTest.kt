import mc.xalitoria.chat.paper.modal.ic.DiscordComponentIds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DiscordComponentIdsTest {
    // Mirrors DiscordSRV's ComponentIdentifier.PATTERN (`[\w\d-_]{1,40}`).
    private val discordSrvPattern = Regex("""[\w\d-_]{1,40}""")

    @Test
    fun `slot menu round-trips and enforces instance ownership`() {
        val raw = DiscordComponentIds.slotMenu(instanceId = "a1b2c3d4", sessionKey = "deadbeef", page = 0)
        assertTrue(discordSrvPattern.matches(raw), "Expected '$raw' to satisfy DiscordSRV ComponentIdentifier regex")
        assertFalse(raw.startsWith("inv_"), "New slot menu IDs must not match legacy inv_ prefix on un-upgraded servers")

        val parsed = assertNotNull(DiscordComponentIds.parseSlotMenu(raw))
        assertEquals("a1b2c3d4", parsed.instanceId)
        assertEquals("deadbeef", parsed.sessionKey)
        assertEquals(0, parsed.page)
        assertTrue(parsed.belongsTo("a1b2c3d4"))
        assertFalse(parsed.belongsTo("99999999"))
    }

    @Test
    fun `book button round-trips and enforces instance ownership`() {
        for (action in listOf("open", "prev", "next")) {
            val raw = DiscordComponentIds.bookButton(instanceId = "a1b2c3d4", sessionKey = "deadbeef", action = action, page = 123)
            assertTrue(discordSrvPattern.matches(raw), "Expected '$raw' to satisfy DiscordSRV ComponentIdentifier regex")
            assertFalse(raw.startsWith("book_"), "New book button IDs must not match legacy book_ prefix on un-upgraded servers")

            val parsed = assertNotNull(DiscordComponentIds.parseBookButton(raw))
            assertEquals("a1b2c3d4", parsed.instanceId)
            assertEquals("deadbeef", parsed.sessionKey)
            assertEquals(action, parsed.action)
            assertEquals(123, parsed.page)
            assertTrue(parsed.belongsTo("a1b2c3d4"))
            assertFalse(parsed.belongsTo("11111111"))
        }
    }

    @Test
    fun `legacy and malformed identifiers are ignored`() {
        assertNull(DiscordComponentIds.parseSlotMenu("inv_deadbeef_0"))
        assertNull(DiscordComponentIds.parseSlotMenu("inv2_deadbeef_0"))
        assertNull(DiscordComponentIds.parseSlotMenu("inv2__deadbeef_0"))
        assertNull(DiscordComponentIds.parseSlotMenu("inv2_a1b2c3d4_deadbeef_-1"))
        assertNull(DiscordComponentIds.parseSlotMenu("inv2_a1b2c3d4_deadbeef_abc"))

        assertNull(DiscordComponentIds.parseBookButton("book_deadbeef_open_0"))
        assertNull(DiscordComponentIds.parseBookButton("book2_deadbeef_open_0"))
        assertNull(DiscordComponentIds.parseBookButton("book2_a1b2c3d4_deadbeef__0"))
        assertNull(DiscordComponentIds.parseBookButton("book2_a1b2c3d4_deadbeef_open_-1"))
    }

    @Test
    fun `selected slot parses DiscordSRV wire format`() {
        val option = DiscordComponentIds.slotOption(10)
        assertTrue(discordSrvPattern.matches(option))
        assertEquals(10, DiscordComponentIds.parseSelectedSlot("DiscordSRV/xalichat:$option"))
        assertEquals(10, DiscordComponentIds.parseSelectedSlot(option))
        assertEquals(0, DiscordComponentIds.parseSelectedSlot("DiscordSRV/xalichat:slot_0"))
        assertNull(DiscordComponentIds.parseSelectedSlot(null))
        assertNull(DiscordComponentIds.parseSelectedSlot(""))
        assertNull(DiscordComponentIds.parseSelectedSlot("DiscordSRV/xalichat:other_10"))
        assertNull(DiscordComponentIds.parseSelectedSlot("DiscordSRV/xalichat:slot_-1"))
    }
}
