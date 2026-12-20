import com.xalitoria.chat.announce.Announcement
import com.xalitoria.chat.protocol.Message.AnnounceAck
import mc.xalitoria.chat.velocity.XaliChat
import kotlin.test.Test
import kotlin.test.assertEquals

class ProxyAnnounce {
    @Test
    fun `reports nobody online when no matching server receives the relay`() {
        val survivalOnly = Announcement(enable = true, servers = ["survival"])
        val servers = ["lobby", "survival"]
        val attempted = mutableListOf<String>()

        val [status, reached] = XaliChat.decideAnnounce(
            held = survivalOnly,
            known = false,
            asksForAck = true,
            servers = servers,
            nameOf = { it },
            relay = { name ->
                attempted.add(name)
                name == "lobby" // only lobby has a player online; survival is empty
            },
        )

        assertEquals(AnnounceAck.Status.NOBODY_ONLINE, status)
        assertEquals(0, reached)
        assertEquals(["survival"], attempted, "only matching servers should be tried")
    }

    @Test
    fun `relays to matching populated servers and respects disabled and unknown`() {
        val survivalOnly = Announcement(enable = true, servers = ["survival"])
        val disabled = Announcement(enable = false, servers = ["lobby"])
        val servers = ["lobby", "survival"]

        assertEquals(
            AnnounceAck.Status.PLAYED to 1,
            XaliChat.decideAnnounce(survivalOnly, known = false, asksForAck = true, servers = servers, nameOf = { it }) { it == "survival" },
        )
        assertEquals(
            AnnounceAck.Status.DISABLED to 0,
            XaliChat.decideAnnounce(disabled, known = true, asksForAck = true, servers = servers, nameOf = { it }) { true },
        )
        assertEquals(
            AnnounceAck.Status.UNKNOWN to 0,
            XaliChat.decideAnnounce(null, known = false, asksForAck = true, servers = servers, nameOf = { it }) { true },
        )
        assertEquals(
            AnnounceAck.Status.PLAYED to 2,
            XaliChat.decideAnnounce(null, known = true, asksForAck = true, servers = servers, nameOf = { it }) { true },
        )
    }
}
