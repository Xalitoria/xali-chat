package com.xalitoria.chat.announce

import com.charleskorn.kaml.Yaml
import com.charleskorn.kaml.YamlMap

/**
 * The text of an `announcements.yml` cut up by announcement, so that each keeps what its writer wrote.
 *
 * An announcement's own lines, its [Part.source], are the comments directly above its key (no blank line between), the
 * key and everything under it, comments included; they are what is shared with the other holders of the announcement.
 * What lies between two announcements (blank lines, and comments set apart by one) is the [Part.gap] before the second,
 * and what follows the last is the [tail]: both stay in the file they are in.
 */
internal class Layout(val parts: List<Part>, val tail: String) {
    /** [source] starts at the left margin, whatever the file's own indentation, and ends with one line break. */
    class Part(val key: String, val gap: String, val source: String)

    companion object {
        /** [text] cut up; null when it can't be cut by lines, as with `{a: ..., b: ...}`. Throws if it isn't YAML. */
        fun of(text: String, yaml: Yaml): Layout? {
            val lines = text.replace("\r\n", "\n").split('\n').let { if (it.last().isEmpty()) it.dropLast(1) else it }
            fun join(from: Int, to: Int) = (from until to).joinToString("") { lines[it] + "\n" }
            if (isEmpty(text)) return Layout([], join(0, lines.size))

            val keys = (yaml.parseToYamlNode(text) as? YamlMap)?.entries?.keys?.sortedBy { it.location.line } ?: return null
            if (keys.isEmpty()) return null
            val margin = indent(lines[keys.first().location.line - 1])
            if (keys.any { it.location.column - 1 != margin || indent(lines[it.location.line - 1]) != margin }) return null

            fun isComment(line: String) = indent(line) <= margin && line.trimStart().startsWith('#')
            fun isAside(line: String) = line.isBlank() || isComment(line) || line.trimEnd() == "---" || line.trimEnd() == "..." || line.startsWith('%')

            val parts = ArrayList<Part>()
            var taken = 0
            keys.forEachIndexed { index, key ->
                val start = key.location.line - 1
                var above = start
                while (above > taken && isComment(lines[above - 1])) above--
                if ((taken until above).any { !isAside(lines[it]) }) return null
                var end = keys.getOrNull(index + 1)?.let { it.location.line - 1 } ?: lines.size
                while (end > start + 1 && isAside(lines[end - 1])) end--
                val source = (above until end).joinToString("") { lines[it].drop(minOf(margin, indent(lines[it]))) + "\n" }
                parts.add(Part(key.content, join(taken, above), source))
                taken = end
            }
            return Layout(parts, join(taken, lines.size))
        }

        /** Whether [text] holds nothing but blank lines and comments. */
        fun isEmpty(text: String): Boolean = text.lineSequence().all { it.isBlank() || it.trimStart().startsWith('#') }

        private fun indent(line: String) = line.length - line.trimStart(' ').length
    }
}
