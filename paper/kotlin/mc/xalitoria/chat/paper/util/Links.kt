package mc.xalitoria.chat.paper.util

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.format.TextDecoration

/** A web address typed as plain text: `http://` or `https://`, or `www.` with a dot after it. */
private val URL = Regex("""(?i)\b(?:https?://|www\.)[^\s<>"'`\\]+""")

/** What may end a sentence after an address without being part of it. */
private const val TRAILING = ".,;:!?"

/**
 * The part of [raw] that is the address, cut off before the punctuation that ends a sentence and before a closing
 * bracket that has no opening one in the address (so `(https://example.com)` links without the `)`, and
 * `https://example.com/a_(b)` keeps its own). Null when nothing but the scheme is left.
 */
private fun trimAddress(raw: String): String? {
    var end = raw.length
    while (end > 0) {
        val last = raw[end - 1]
        val unmatched = when (last) {
            ')' -> raw.take(end).count { it == '(' } < raw.take(end).count { it == ')' }
            ']' -> raw.take(end).count { it == '[' } < raw.take(end).count { it == ']' }
            else -> false
        }
        if (last in TRAILING || unmatched) end-- else break
    }
    val address = raw.take(end)
    val host = address.substringAfter("://").removePrefix("www.").takeIf { it.isNotEmpty() } ?: return null
    // "www." alone, or "www.x" without a dot in "x", is not an address anyone meant.
    if (address.startsWith("www.", ignoreCase = true) && '.' !in host) return null
    return address
}

/** `http(s)://…` as typed, with `https://` put in front of a bare `www.`: a link only ever opens a web page. */
private fun hrefOf(address: String): String = if (address.startsWith("www.", ignoreCase = true)) "https://$address" else address

/** [text] cut into plain parts and links, or null when it has no address. */
private fun split(text: String): List<Component>? {
    if ('.' !in text) return null
    val parts = ArrayList<Component>()
    var from = 0
    var found = false
    for (match in URL.findAll(text)) {
        val address = trimAddress(match.value) ?: continue
        found = true
        if (match.range.first > from) parts += Component.text(text.substring(from, match.range.first))
        parts += Component.text(address).clickEvent(ClickEvent.openUrl(hrefOf(address))).decorate(TextDecoration.UNDERLINED)
        from = match.range.first + address.length
    }
    if (!found) return null
    if (from < text.length) parts += Component.text(text.substring(from))
    return parts
}

/**
 * This component with every web address in its text made a link that opens it. A component that already has a click
 * event (a name the format makes clickable, a `<click>` tag the sender was allowed to type) and everything inside it
 * is left as it is: a part of a message has one click event, and the one that was put there on purpose wins.
 *
 * It does not decide who may link: the caller checks the sender's `<prefix>.link` permission, so the same text is
 * plain text for a sender without it.
 */
fun Component.linkified(): Component {
    if (clickEvent() != null) return this
    val own = (this as? TextComponent)?.let { split(it.content()) }
    val origChildren = children()
    if (origChildren.isEmpty()) {
        return if (own == null) this else (this as TextComponent).content("").children(own)
    }
    var changed = false
    val rest = ArrayList<Component>(origChildren.size)
    for (child in origChildren) {
        val linked = child.linkified()
        if (linked !== child) changed = true
        rest.add(linked)
    }
    // The parts become children, so the text node keeps its style and hover and they inherit it.
    return when {
        own != null -> (this as TextComponent).content("").children(own + rest)
        changed -> children(rest)
        else -> this
    }
}
