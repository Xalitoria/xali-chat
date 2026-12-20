package mc.xalitoria.chat.paper.util

import com.xalitoria.util.strings.LocalizedPlaceholders

/** `chat-format` of the configuration. */
object ChatFormat {
    /**
     * [template] with `{player}` and `{message}` filled in, or `{0}` and `{1}` as a format written before they had names has them. Both
     * go in as they are, in one pass: [message] has been cut to what its sender may format, and a name written in it stays text.
     */
    fun fill(template: String, player: String, message: String): String = LocalizedPlaceholders().with(
        "player"  to player,
        "message" to message,
        "0" to player,
        "1" to message,
    ).fill(template)
}
