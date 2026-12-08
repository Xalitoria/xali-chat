package mc.xalitoria.chat.paper.data.config

import com.charleskorn.kaml.Yaml
import com.charleskorn.kaml.YamlComment
import com.charleskorn.kaml.YamlConfiguration
import com.charleskorn.kaml.YamlMap
import com.charleskorn.kaml.YamlNode
import com.charleskorn.kaml.YamlNull
import com.charleskorn.kaml.YamlScalar
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.io.path.exists

/**
 * Versioned, comment-preserving automatic migrator for `plugins/XaliChat/config.yml`.
 *
 * Files without `config-version` are treated as version `1` and upgraded step-by-step to [CURRENT_VERSION].
 * Existing comments, blank lines, and unrelated settings are preserved whenever the file is standard block YAML.
 */
object ConfigMigration {
    const val CURRENT_VERSION: Int = MainConfig.CURRENT_CONFIG_VERSION

    private const val LEGACY_INTERACTIVE_COMMENT =
        "# Expands [item], [inv], [ender] and [ping] in chat into hoverable or clickable components. Applies on reload."

    private const val CONFIG_VERSION_COMMENT =
        "# Internal config schema version used for automatic migrations. Do not edit manually."

    private val yaml = Yaml(configuration = YamlConfiguration(strictMode = false, encodeDefaults = true))

    /** Result of migrating raw config text in memory. */
    data class TextResult(
        val text: String,
        val fromVersion: Int,
        val toVersion: Int,
        val changed: Boolean,
        val warning: String? = null,
    )

    /** Result of migrating a config file on disk. */
    data class FileResult(
        val fromVersion: Int,
        val toVersion: Int,
        val migrated: Boolean,
        val backupPath: Path? = null,
        val warning: String? = null,
    )

    private data class Step(
        val from: Int,
        val to: Int,
        val apply: (String) -> String,
    )

    private val steps: List<Step> = [
        Step(from = 1, to = 2, apply = ::migrateV1ToV2),
    ]

    /**
     * Migrates [path] in place if its `config-version` is older than [CURRENT_VERSION].
     *
     * Does nothing when the file does not exist, is already up to date, is from a newer version, or cannot be parsed.
     * When a migration applies, a backup copy (`<name>.v<from>.bak`) is written first and the migrated text is saved
     * atomically only after validating that it decodes as [MainConfig].
     */
    fun migrateFile(path: Path, backup: Boolean = true): FileResult {
        if (!path.exists()) return FileResult(CURRENT_VERSION, CURRENT_VERSION, migrated = false)
        val original = Files.readString(path)
        val result = migrateText(original)
        if (!result.changed) {
            return FileResult(result.fromVersion, result.toVersion, migrated = false, warning = result.warning)
        }
        val backupPath = if (backup) copyBackup(path, result.fromVersion) else null
        writeAtomically(path, result.text)
        return FileResult(
            fromVersion = result.fromVersion,
            toVersion = result.toVersion,
            migrated = true,
            backupPath = backupPath,
            warning = result.warning,
        )
    }

    /** Migrates [text] through every applicable version step, preserving line endings and unrelated formatting. */
    fun migrateText(text: String): TextResult {
        val root = runCatching { yaml.parseToYamlNode(text) }.getOrNull()
            ?: return TextResult(text, 0, 0, changed = false)
        if (root !is YamlMap) return TextResult(text, 0, 0, changed = false)

        val rawVersion = root.get<YamlNode>("config-version")
        val fromVersion = when (rawVersion) {
            null -> 1
            is YamlScalar -> rawVersion.content.trim().toIntOrNull()
                ?: return TextResult(
                    text, 0, 0, changed = false,
                    warning = "Invalid config-version '${rawVersion.content}'; skipping automatic migration.",
                )
            else -> return TextResult(
                text, 0, 0, changed = false,
                warning = "Invalid config-version; skipping automatic migration.",
            )
        }

        if (fromVersion < 1) {
            return TextResult(
                text, fromVersion, fromVersion, changed = false,
                warning = "Unsupported config-version $fromVersion; skipping automatic migration.",
            )
        }
        if (fromVersion > CURRENT_VERSION) {
            return TextResult(
                text, fromVersion, fromVersion, changed = false,
                warning = "config.yml has config-version $fromVersion, newer than supported version $CURRENT_VERSION; leaving file untouched.",
            )
        }
        if (fromVersion == CURRENT_VERSION) {
            return TextResult(text, fromVersion, fromVersion, changed = false)
        }

        val eol = if ("\r\n" in text) "\r\n" else "\n"
        var current = text.replace("\r\n", "\n")
        var version = fromVersion
        while (version < CURRENT_VERSION) {
            val step = steps.firstOrNull { it.from == version } ?: break
            val next = runCatching { step.apply(current) }.getOrNull()
                ?: return TextResult(text, fromVersion, fromVersion, changed = false)
            current = next
            version = step.to
        }

        // Self-check: never emit YAML that fails to decode as MainConfig.
        runCatching { yaml.decodeFromString(MainConfig.serializer(), current) }.getOrElse {
            return TextResult(text, fromVersion, fromVersion, changed = false)
        }

        val finalText = if (eol == "\n") current else current.replace("\n", eol)
        return TextResult(finalText, fromVersion, version, changed = finalText != text)
    }

    /**
     * Migrates v1 (`interactive-chat: true|false`, no `config-version`) to v2 (structured `interactive-chat:` section
     * with per-type `enable` and `replacements`, plus `config-version: 2`).
     */
    private fun migrateV1ToV2(normalized: String): String {
        val root = yaml.parseToYamlNode(normalized) as? YamlMap ?: return fallbackV1ToV2(normalized)
        val trailingNewline = normalized.endsWith("\n")
        val lines = normalized.split('\n').let { if (it.last().isEmpty()) it.dropLast(1) else it }
        val sortedEntries = root.entries.entries.sortedBy { it.key.location.line }
        if (sortedEntries.isEmpty()) return fallbackV1ToV2(normalized)

        val margin = indentOf(lines[sortedEntries.first().key.location.line - 1])
        val sliceable = sortedEntries.all { [key, _] ->
            val idx = key.location.line - 1
            idx in lines.indices && key.location.column - 1 == margin && indentOf(lines[idx]) == margin
        } && sortedEntries.map { it.key.location.line }.distinct().size == sortedEntries.size

        if (!sliceable) return fallbackV1ToV2(normalized)

        val spans = buildSpans(lines, sortedEntries, margin)
        val indent = " ".repeat(margin)

        // Collect line replacements as (startInclusive, endExclusive, replacementLines) and apply bottom-to-top.
        val edits = ArrayList<Triple<Int, Int, List<String>>>()

        // 1. Migrate interactive-chat if scalar/null, or insert if missing; leave existing maps untouched.
        val interactiveSpan = spans.firstOrNull { it.key == "interactive-chat" }
        if (interactiveSpan == null) {
            val anchor = spans.firstOrNull { it.key == "chat-format" }
            val insertAt = anchor?.valueEnd ?: lines.size
            val rendered = renderInteractiveChatLines(enabled = true, includeHeaderComment = true, indent = indent)
            edits.add(Triple(insertAt, insertAt, rendered))
        } else {
            when (val value = interactiveSpan.value) {
                is YamlScalar -> {
                    val enabled = value.toBoolean()
                    val attached = lines.subList(interactiveSpan.commentStart, interactiveSpan.keyLine)
                    val isLegacyComment = attached.size == 1 && attached[0].trim() == LEGACY_INTERACTIVE_COMMENT
                    val replaceStart = if (isLegacyComment) interactiveSpan.commentStart else interactiveSpan.keyLine
                    val includeHeader = attached.isEmpty() || isLegacyComment
                    val rendered = renderInteractiveChatLines(enabled, includeHeader, indent)
                    edits.add(Triple(replaceStart, interactiveSpan.valueEnd, rendered))
                }
                is YamlNull -> {
                    val attached = lines.subList(interactiveSpan.commentStart, interactiveSpan.keyLine)
                    val isLegacyComment = attached.size == 1 && attached[0].trim() == LEGACY_INTERACTIVE_COMMENT
                    val replaceStart = if (isLegacyComment) interactiveSpan.commentStart else interactiveSpan.keyLine
                    val includeHeader = attached.isEmpty() || isLegacyComment
                    val rendered = renderInteractiveChatLines(enabled = true, includeHeaderComment = includeHeader, indent = indent)
                    edits.add(Triple(replaceStart, interactiveSpan.valueEnd, rendered))
                }
                is YamlMap -> {
                    // Already converted to the structured mapping by hand; leave it alone.
                }
                else -> error("Unsupported interactive-chat node: ${value::class.simpleName}")
            }
        }

        // 2. Bump existing config-version in place, or insert at the top before the first key (keeping file headers above).
        val versionSpan = spans.firstOrNull { it.key == "config-version" }
        if (versionSpan != null) {
            edits.add(Triple(versionSpan.keyLine, versionSpan.valueEnd, ["${indent}config-version: 2"]))
        } else {
            val insertAt = spans.first().commentStart
            edits.add(Triple(insertAt, insertAt, ["$indent$CONFIG_VERSION_COMMENT", "${indent}config-version: 2"]))
        }

        val out = lines.toMutableList()
        for ([start, end, replacement] in edits.sortedWith(compareByDescending<Triple<Int, Int, List<String>>> { it.first }.thenByDescending { it.second })) {
            out.subList(start, end).clear()
            out.addAll(start, replacement)
        }

        val joined = out.joinToString("\n")
        return if (trailingNewline || joined.isNotEmpty()) "$joined\n" else joined
    }

    private fun fallbackV1ToV2(normalized: String): String {
        val decoded = yaml.decodeFromString(MainConfig.serializer(), normalized)
        return yaml.encodeToString(MainConfig.serializer(), decoded.copy(configVersion = 2)) + "\n"
    }

    private class KeySpan(
        val key: String,
        val value: YamlNode,
        val commentStart: Int,
        val keyLine: Int,
        val valueEnd: Int,
    )

    private fun buildSpans(
        lines: List<String>,
        entries: List<Map.Entry<YamlScalar, YamlNode>>,
        margin: Int,
    ): List<KeySpan> {
        fun isTopComment(line: String): Boolean = indentOf(line) <= margin && line.trimStart().startsWith('#')
        fun isAside(line: String): Boolean = line.isBlank() || isTopComment(line) || line.trimEnd() == "---" || line.trimEnd() == "..." || line.startsWith('%')

        val spans = ArrayList<KeySpan>(entries.size)
        var prevEnd = 0
        entries.forEachIndexed { index, [key, value] ->
            val keyLine = key.location.line - 1
            var commentStart = keyLine
            while (commentStart > prevEnd && isTopComment(lines[commentStart - 1])) commentStart--
            var valueEnd = entries.getOrNull(index + 1)?.let { it.key.location.line - 1 } ?: lines.size
            while (valueEnd > keyLine + 1 && isAside(lines[valueEnd - 1])) valueEnd--
            spans.add(KeySpan(key.content, value, commentStart, keyLine, valueEnd))
            prevEnd = valueEnd
        }
        return spans
    }

    @Serializable
    private data class InteractiveChatSection(
        @YamlComment(
            "Expands configured placeholders for held item, inventory, ender chest and ping into hoverable or clickable components.",
            "Blank entries in replacements are ignored; an empty list disables that type. Applies on reload.",
        )
        @SerialName("interactive-chat")
        val interactiveChat: MainConfig.InteractiveChat,
    )

    private fun renderInteractiveChatLines(enabled: Boolean, includeHeaderComment: Boolean, indent: String): List<String> {
        val raw = yaml.encodeToString(
            InteractiveChatSection.serializer(),
            InteractiveChatSection(MainConfig.InteractiveChat(enable = enabled)),
        )
        val lines = raw.replace("\r\n", "\n").trimEnd('\n').split('\n')
        val trimmed = if (includeHeaderComment) lines else lines.dropWhile { it.trimStart().startsWith('#') }
        return if (indent.isEmpty()) trimmed else trimmed.map { "$indent$it" }
    }

    private fun indentOf(line: String): Int = line.length - line.trimStart(' ').length

    private fun copyBackup(path: Path, fromVersion: Int): Path {
        val fileName = path.fileName.toString()
        var index = 0
        while (true) {
            val suffix = if (index == 0) ".v$fromVersion.bak" else ".v$fromVersion.bak.$index"
            val candidate = path.resolveSibling(fileName + suffix)
            if (candidate.exists()) {
                index++
                continue
            }
            try {
                return Files.copy(path, candidate)
            } catch (_: FileAlreadyExistsException) {
                index++
            }
        }
    }

    private fun writeAtomically(path: Path, content: String) {
        val dir = path.parent
        val tmp = Files.createTempFile(dir ?: Path.of("."), path.fileName.toString(), ".tmp")
        try {
            Files.writeString(tmp, content)
            try {
                Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: Throwable) {
            runCatching { Files.deleteIfExists(tmp) }
            throw e
        }
    }
}
