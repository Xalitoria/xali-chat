package mc.xalitoria.chat.paper.modal.ic

/**
 * Pure encoding and parsing of DiscordSRV `ComponentIdentifier` payloads for interactive previews.
 *
 * Every component carries the creating server's per-process [instanceId] so multiple Paper servers connected to the
 * same Discord bot never race to acknowledge each other's interactions (which otherwise yields `Unknown Interaction`
 * on the owning server and `"This interactive preview has expired."` from another server).
 *
 * Uses `inv2_` / `book2_` prefixes so older un-upgraded servers on the same bot also ignore these components during a
 * rolling upgrade. Every identifier fits DiscordSRV's `[\w\d-_]{1,40}` constraint.
 */
internal object DiscordComponentIds {
    const val SLOT_MENU_PREFIX = "inv2"
    const val BOOK_BUTTON_PREFIX = "book2"
    const val SLOT_OPTION_PREFIX = "slot"

    data class SlotMenuId(val instanceId: String, val sessionKey: String, val page: Int) {
        fun belongsTo(ownerInstanceId: String): Boolean = instanceId == ownerInstanceId
    }

    data class BookButtonId(val instanceId: String, val sessionKey: String, val action: String, val page: Int) {
        fun belongsTo(ownerInstanceId: String): Boolean = instanceId == ownerInstanceId
    }

    fun slotMenu(instanceId: String, sessionKey: String, page: Int): String =
        "${SLOT_MENU_PREFIX}_${instanceId}_${sessionKey}_$page"

    fun parseSlotMenu(identifier: String): SlotMenuId? {
        val parts = identifier.split('_')
        if (parts.size != 4 || parts[0] != SLOT_MENU_PREFIX) return null
        val instanceId = parts[1].takeIf { it.isNotEmpty() } ?: return null
        val sessionKey = parts[2].takeIf { it.isNotEmpty() } ?: return null
        val page = parts[3].toIntOrNull()?.takeIf { it >= 0 } ?: return null
        return SlotMenuId(instanceId, sessionKey, page)
    }

    fun slotOption(slot: Int): String = "${SLOT_OPTION_PREFIX}_$slot"

    fun parseSelectedSlot(value: String?): Int? {
        if (value.isNullOrEmpty()) return null
        val local = value.substringAfterLast(':')
        if (!local.startsWith("${SLOT_OPTION_PREFIX}_")) return null
        return local.removePrefix("${SLOT_OPTION_PREFIX}_").toIntOrNull()?.takeIf { it >= 0 }
    }

    fun bookButton(instanceId: String, sessionKey: String, action: String, page: Int): String =
        "${BOOK_BUTTON_PREFIX}_${instanceId}_${sessionKey}_${action}_$page"

    fun parseBookButton(identifier: String): BookButtonId? {
        val parts = identifier.split('_')
        if (parts.size != 5 || parts[0] != BOOK_BUTTON_PREFIX) return null
        val instanceId = parts[1].takeIf { it.isNotEmpty() } ?: return null
        val sessionKey = parts[2].takeIf { it.isNotEmpty() } ?: return null
        val action = parts[3].takeIf { it.isNotEmpty() } ?: return null
        val page = parts[4].toIntOrNull()?.takeIf { it >= 0 } ?: return null
        return BookButtonId(instanceId, sessionKey, action, page)
    }
}
