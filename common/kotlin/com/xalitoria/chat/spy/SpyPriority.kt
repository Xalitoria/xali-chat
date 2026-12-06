package com.xalitoria.chat.spy

/**
 * Who may see whose commands and private messages through the spies and their history. The two spies have a priority each, so a player can outrank another in one and not in the other.
 * A priority hangs off the permission of the spy's own command (`xalichat.admin.spy.command`, `xalichat.admin.spy.social`): the number is a last node under it.
 *
 * Everyone has a priority per [Kind]: the highest `xalichat.admin.spy.<kind>.<n>` they hold (a whole number, 0 or more), 0 when they hold none, and [OPERATOR] for an operator, for
 * `xalichat.admin.spy.<kind>.*` and for `xalichat.admin.spy.*` (both kinds). The numbers only rank: the command's own permission is still what allows the spy. A spy is shown a line when their priority of that kind is **at least** that of every player in it (the sender of a command;
 * the sender and the receiver of a private message), so a moderator never reads an administrator, and an operator, whom nothing exceeds, reads everyone. Players without a node are all 0 and read each other.
 *
 * Pure: the platform says which nodes a player holds. No platform API, Java 17.
 */
object SpyPriority {
    /** Which spy: what is read through it, and the permission its priority is given by. */
    enum class Kind(val word: String) {
        /** The command spy: the commands players run. */
        COMMAND("command"),

        /** The social spy: private messages. */
        SOCIAL("social");

        /** The permission of the spy's command with a dot, which its priority's number follows: `xalichat.admin.spy.command.50`. */
        val node: String = "$ALL$word."
    }

    /** `xalichat.admin.spy.`: the permission of both spy commands up to the kind; `*` after it is every kind at once. */
    const val ALL = "xalichat.admin.spy."
    private const val ALL_WILDCARD = "${ALL}*"

    /** The priority of an operator and of the wildcards: above every number a node can give. */
    const val OPERATOR = Int.MAX_VALUE

    /** What nobody has less than. */
    const val NONE = 0

    /**
     * The priority of [kind] of someone who is an operator or, when [isOperator] is false, holds [nodes] (permission names, those that are granted). Nodes that aren't ours, or of the other kind, or whose number
     * is not a whole number of 0 or more are ignored; the number is capped just under [OPERATOR], which only an operator and the wildcards reach.
     */
    @JvmStatic
    fun of(isOperator: Boolean, nodes: Iterable<String>, kind: Kind): Int {
        if (isOperator) return OPERATOR
        val prefix = kind.node
        val prefixLen = prefix.length
        var best = NONE
        for (node in nodes) {
            if (!node.startsWith(ALL, ignoreCase = true)) continue
            if (node.equals(ALL_WILDCARD, ignoreCase = true)) return OPERATOR
            if (node.length <= prefixLen || !node.startsWith(prefix, ignoreCase = true)) continue
            if (node.length == prefixLen + 1 && node[prefixLen] == '*') return OPERATOR
            val number = node.substring(prefixLen).toLongOrNull()?.takeIf { it >= 0 } ?: continue
            best = maxOf(best, number.coerceAtMost((OPERATOR - 1).toLong()).toInt())
        }
        return best
    }

    /** Whether a spy of priority [viewer] may read a line whose most senior player has priority [subject]. */
    @JvmStatic
    fun mayRead(viewer: Int, subject: Int): Boolean = viewer >= subject
}
