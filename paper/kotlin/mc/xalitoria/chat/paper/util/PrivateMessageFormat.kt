package mc.xalitoria.chat.paper.util

import com.xalitoria.util.message.INFO_COLOR
import com.xalitoria.util.message.toComponent
import mc.xalitoria.chat.paper.modal.ic.Interactives
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextReplacementConfig
import java.util.concurrent.ThreadLocalRandom

/**
 * Renders private-message bodies (with optional URL linkification and interactive chat tokens) and splices them into
 * a formatted message template without re-scanning the sender/target names or template prefix.
 */
object PrivateMessageFormat {
    private const val SENTINEL_START = "\uFDD0"
    private const val SENTINEL_END = "\uFDD1"

    /**
     * Renders a sanitized private-message [message] into a [Component], optionally linkifying URLs and expanding
     * [tokens] in a single pass.
     */
    fun body(message: String, links: Boolean, tokens: Interactives.Expansion): Component =
        message.toComponent()
            .let { if (links) it.linkified() else it }
            .let { if (tokens.isEmpty) it else tokens.applyTo(it) }

    /**
     * Inserts a pre-rendered [body] into the template returned by [fillWithSentinel].
     *
     * A unique noncharacter sentinel is replaced inside the parsed template component so [body] inherits the template's
     * style at `{message}` while interactive tokens and links never touch `{sender}`, `{target}`, or template text.
     */
    fun compose(body: Component, fillWithSentinel: (String) -> String): Component {
        val sentinel = newSentinel()
        return fillWithSentinel(sentinel).toComponent().replaceText(
            TextReplacementConfig.builder()
                .matchLiteral(sentinel)
                .replacement(body)
                .build()
        )
    }

    /** Same as [compose], prefixed with [INFO_COLOR] for social spy lines. */
    fun composeInfo(body: Component, fillWithSentinel: (String) -> String): Component =
        compose(body) { sentinel -> INFO_COLOR + fillWithSentinel(sentinel) }

    private fun newSentinel(): String =
        SENTINEL_START + java.lang.Long.toHexString(ThreadLocalRandom.current().nextLong()) + SENTINEL_END
}
