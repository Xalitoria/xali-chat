import com.xalitoria.chat.spy.SpyPriority
import com.xalitoria.chat.spy.SpyPriority.Kind.COMMAND
import com.xalitoria.chat.spy.SpyPriority.Kind.SOCIAL
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Who may read whose commands and private messages: the numbers a player's permissions give for each spy, and what outranks what. */
class SpyPriorities {
    @Test
    fun `nobody with no node has the lowest priority`() {
        for (kind in SpyPriority.Kind.entries) {
            assertEquals(SpyPriority.NONE, SpyPriority.of(false, [], kind))
            assertEquals(SpyPriority.NONE, SpyPriority.of(false, ["xalichat.admin.spy.command", "xalichat.admin.spy.social", "xalichat.admin.spy", "xalichat.admin.spy.50", "essentials.fly"], kind), "the command's own permission is priority 0, and a number with no kind is nobody's")
        }
    }

    @Test
    fun `each spy has its own priority`() {
        val nodes = ["xalichat.admin.spy.command.100", "xalichat.admin.spy.social.10", "xalichat.admin.spy.command.20"]
        assertEquals(100, SpyPriority.of(false, nodes, COMMAND))
        assertEquals(10, SpyPriority.of(false, nodes, SOCIAL))
        assertEquals(0, SpyPriority.of(false, ["xalichat.admin.spy.command.5"], SOCIAL))
    }

    @Test
    fun `nodes that are not a whole number of zero or more are ignored`() {
        assertEquals(7, SpyPriority.of(false, ["xalichat.admin.spy.command.7", "xalichat.admin.spy.command.-5", "xalichat.admin.spy.command.high", "xalichat.admin.spy.command.3.5", "xalichat.admin.spy.command."], COMMAND))
    }

    @Test
    fun `an operator and the wildcards outrank every number`() {
        assertEquals(SpyPriority.OPERATOR, SpyPriority.of(true, [], COMMAND))
        assertEquals(SpyPriority.OPERATOR, SpyPriority.of(true, [], SOCIAL))
        assertEquals(SpyPriority.OPERATOR, SpyPriority.of(false, ["xalichat.admin.spy.*"], COMMAND), "the wildcard is both spies")
        assertEquals(SpyPriority.OPERATOR, SpyPriority.of(false, ["xalichat.admin.spy.*"], SOCIAL))
        assertEquals(SpyPriority.OPERATOR, SpyPriority.of(false, ["xalichat.admin.spy.social.10", "XaliChat.Admin.Spy.Social.*"], SOCIAL))
        assertEquals(SpyPriority.NONE, SpyPriority.of(false, ["xalichat.admin.spy.social.*"], COMMAND), "a kind's wildcard is only that spy")
        val huge = SpyPriority.of(false, ["xalichat.admin.spy.command.99999999999999"], COMMAND)
        assertTrue(huge < SpyPriority.OPERATOR, "a number is never an operator's priority")
        assertTrue(SpyPriority.mayRead(SpyPriority.OPERATOR, huge))
        assertFalse(SpyPriority.mayRead(huge, SpyPriority.OPERATOR))
    }

    @Test
    fun `a spy reads those of equal or lower priority only`() {
        assertTrue(SpyPriority.mayRead(50, 50))
        assertTrue(SpyPriority.mayRead(50, 10))
        assertTrue(SpyPriority.mayRead(0, 0))
        assertFalse(SpyPriority.mayRead(10, 50))
        assertFalse(SpyPriority.mayRead(0, 1))
        assertTrue(SpyPriority.mayRead(SpyPriority.OPERATOR, SpyPriority.OPERATOR), "operators read each other")
    }
}
