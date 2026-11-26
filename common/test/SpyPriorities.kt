import com.xalitoria.chat.spy.SpyPriority
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Who may read whose commands and private messages: the numbers a player's permissions give, and what outranks what. */
class SpyPriorities {
    @Test
    fun `nobody with no node has the lowest priority`() {
        assertEquals(SpyPriority.NONE, SpyPriority.of(false, []))
        assertEquals(SpyPriority.NONE, SpyPriority.of(false, ["xalichat.admin.spy.command", "xalichat.spy.priority", "essentials.fly"]))
    }

    @Test
    fun `the highest number held counts`() {
        assertEquals(50, SpyPriority.of(false, ["xalichat.spy.priority.10", "xalichat.spy.priority.50", "xalichat.spy.priority.20"]))
        assertEquals(0, SpyPriority.of(false, ["xalichat.spy.priority.0"]))
    }

    @Test
    fun `nodes that are not a whole number of zero or more are ignored`() {
        assertEquals(7, SpyPriority.of(false, ["xalichat.spy.priority.7", "xalichat.spy.priority.-5", "xalichat.spy.priority.high", "xalichat.spy.priority.3.5", "xalichat.spy.priority."]))
    }

    @Test
    fun `an operator and the wildcard outrank every number`() {
        assertEquals(SpyPriority.OPERATOR, SpyPriority.of(true, []))
        assertEquals(SpyPriority.OPERATOR, SpyPriority.of(false, ["xalichat.spy.priority.*"]))
        assertEquals(SpyPriority.OPERATOR, SpyPriority.of(false, ["xalichat.spy.priority.10", "XaliChat.Spy.Priority.*"]))
        val huge = SpyPriority.of(false, ["xalichat.spy.priority.99999999999999"])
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
