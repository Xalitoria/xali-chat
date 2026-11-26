import com.xalitoria.util.message.PLAIN
import mc.xalitoria.chat.paper.util.linkified
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Links {
    private fun Component.flatten(): List<Component> = listOf(this) + children().flatMap { it.flatten() }

    private fun hrefs(component: Component): List<String> =
        component.flatten().mapNotNull { (it.clickEvent()?.payload() as? ClickEvent.Payload.Text)?.value() }

    @Test
    fun anAddressBecomesALinkAndTheTextStays() {
        val component = Component.text("see https://example.com/a?b=1 now").linkified()
        assertEquals("see https://example.com/a?b=1 now", PLAIN.serialize(component))
        assertEquals(["https://example.com/a?b=1"], hrefs(component))
        val link = component.flatten().first { it.clickEvent() != null }
        assertEquals(ClickEvent.Action.OPEN_URL, link.clickEvent()?.action())
        assertEquals(TextDecoration.State.TRUE, link.decoration(TextDecoration.UNDERLINED))
    }

    @Test
    fun textWithoutAnAddressIsUntouched() {
        val original = Component.text("nothing to see. really, www and http only")
        assertEquals(original, original.linkified())
    }

    @Test
    fun punctuationAfterAnAddressIsNotPartOfIt() {
        assertEquals(["https://example.com"], hrefs(Component.text("go to https://example.com.").linkified()))
        assertEquals(["https://example.com"], hrefs(Component.text("(https://example.com)").linkified()))
        assertEquals(["https://example.com/a_(b)"], hrefs(Component.text("https://example.com/a_(b)!").linkified()))
        assertEquals("(https://example.com)", PLAIN.serialize(Component.text("(https://example.com)").linkified()))
    }

    @Test
    fun wwwGetsAScheme() {
        assertEquals(["https://www.example.com"], hrefs(Component.text("www.example.com").linkified()))
        assertEquals([], hrefs(Component.text("www.foo and https:// alone").linkified()))
    }

    @Test
    fun severalAddressesAndOnlyWebSchemes() {
        val component = Component.text("a http://one.example b HTTPS://two.example c ftp://three.example javascript:alert(1)").linkified()
        assertEquals(["http://one.example", "HTTPS://two.example"], hrefs(component))
    }

    @Test
    fun styleSurvivesOnTheLinkAndTheRestOfTheText() {
        val component = Component.text("go https://example.com ok", NamedTextColor.RED).linkified()
        val visible = component.flatten().filter { PLAIN.serialize(it.children(listOf())).isNotEmpty() }
        assertTrue(visible.all { it.color() == null || it.color() == NamedTextColor.RED })
        assertEquals(NamedTextColor.RED, component.color())
        assertEquals("go https://example.com ok", PLAIN.serialize(component))
    }

    @Test
    fun anExistingClickEventWinsOverItsText() {
        val clicked = Component.text("https://example.com").clickEvent(ClickEvent.runCommand("/spawn"))
        assertEquals(["/spawn"], hrefs(Component.text("x ").append(clicked).linkified()))
        val wrapped = Component.text("prefix ").clickEvent(ClickEvent.suggestCommand("/msg a ")).append(Component.text("https://example.com"))
        assertEquals(["/msg a "], hrefs(wrapped.linkified()))
        assertNull(Component.text("plain").linkified().clickEvent())
    }

    @Test
    fun linksInsideChildrenAreFound() {
        val component = Component.text("a ").append(Component.text("b https://example.com", NamedTextColor.GREEN)).linkified()
        assertEquals(["https://example.com"], hrefs(component))
        assertEquals("a b https://example.com", PLAIN.serialize(component))
    }
}
