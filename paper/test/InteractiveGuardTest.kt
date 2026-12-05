import mc.xalitoria.chat.paper.modal.ic.Interactives
import org.bukkit.event.inventory.ClickType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InteractiveGuardTest {
    @Test
    fun snapshotMarkerUsesPluginNamespace() {
        assertEquals("xalichat", Interactives.SNAPSHOT_ITEM_MARK.namespace)
        assertEquals("snapshot_item", Interactives.SNAPSHOT_ITEM_MARK.key)
        assertFalse(Interactives.isSnapshotItem(null))
    }

    @Test
    fun resyncCoversCreativeAndGhostProneClicks() {
        for (click in Interactives.RESYNC_CLICKS) {
            assertTrue(Interactives.needsResync(click, creative = false), "Expected resync for $click")
        }
        assertFalse(Interactives.needsResync(ClickType.LEFT, creative = false))
        assertTrue(Interactives.needsResync(ClickType.LEFT, creative = true))
        assertTrue(Interactives.needsResync(ClickType.SWAP_OFFHAND, creative = false))
        assertTrue(Interactives.needsResync(ClickType.NUMBER_KEY, creative = false))
        assertTrue(Interactives.needsResync(ClickType.DOUBLE_CLICK, creative = false))
    }
}
