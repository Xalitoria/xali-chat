package com.xalitoria.chat.spy

/**
 * Who may see whose commands and private messages through the spies and their history.
 *
 * Everyone has a priority: the highest `xalichat.spy.priority.<n>` they hold (a whole number, 0 or more), 0 when they hold none, and [OPERATOR] for an operator or
 * for `xalichat.spy.priority.*`. A spy is shown a line when their priority is **at least** that of every player in it (the sender of a command; the sender and the receiver of
 * a private message), so a moderator never reads an administrator, and an operator, whose priority nothing exceeds, reads everyone. Players without a node are all 0 and read each other.
 *
 * Pure: the platform says which nodes a player holds. No platform API, Java 17.
 */
object SpyPriority {
    /** The permission a priority is given by, followed by its number: `xalichat.spy.priority.50`. */
    const val NODE = "xalichat.spy.priority."

    /** The priority of an operator and of `xalichat.spy.priority.*`: above every number a node can give. */
    const val OPERATOR = Int.MAX_VALUE

    /** What nobody has less than. */
    const val NONE = 0

    /**
     * The priority of someone who is an operator or [isOperator] is false and holds [nodes] (permission names, those that are granted). Nodes that aren't ours or whose number
     * is not a whole number of 0 or more are ignored; the number is capped just under [OPERATOR], which only an operator and the wildcard reach.
     */
    @JvmStatic
    fun of(isOperator: Boolean, nodes: Iterable<String>): Int {
        if (isOperator) return OPERATOR
        var best = NONE
        for (node in nodes) {
            val tail = node.lowercase().takeIf { it.startsWith(NODE) }?.substring(NODE.length) ?: continue
            if (tail == "*") return OPERATOR
            val number = tail.toLongOrNull()?.takeIf { it >= 0 } ?: continue
            best = maxOf(best, number.coerceAtMost((OPERATOR - 1).toLong()).toInt())
        }
        return best
    }

    /** Whether a spy of priority [viewer] may read a line whose most senior player has priority [subject]. */
    @JvmStatic
    fun mayRead(viewer: Int, subject: Int): Boolean = viewer >= subject
}
