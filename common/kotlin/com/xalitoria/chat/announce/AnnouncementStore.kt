package com.xalitoria.chat.announce

import com.charleskorn.kaml.Yaml
import com.charleskorn.kaml.YamlConfiguration
import com.charleskorn.kaml.YamlMap
import com.xalitoria.chat.protocol.Entry
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.readText
import kotlin.io.path.writeText

/**
 * An `announcements.yml` and what is known about when each key last changed, kept in a state file beside it. The proxy
 * holds the whole set; a server holds only the keys that name it. Both sides run this, so a key means the same thing
 * everywhere: it has the time it was last saved, a changed key is told apart from an untouched one by its own lines,
 * and the newest save wins.
 *
 * An announcement is shared as it was written, its comments with it ([Layout] says which lines are its own), so a file
 * that is written here keeps what its admin wrote and gets what the others' admins wrote.
 *
 * A deleted key stays in the state as a removal with its own time, so an older copy can't bring it back.
 *
 * Only a file that parses is ever taken, and so synced. When a save doesn't, nothing changes, and the last text that
 * did parse, held in memory, is written beside it as `<file>.bak` so the working version isn't lost with the edit.
 */
class AnnouncementStore(private val file: Path, private val stateFile: Path) {
    /**
     * [hash] is that of the announcement and its lines as of [modified]; null marks a removal. A [pending] stamp is a save made here that the
     * shared set hasn't been told about: [modified] is then when the file was saved by this machine's clock, and
     * [settle] replaces it with the time the shared set gave it, so that stamps are only ever compared on one clock.
     * A [dropped] stamp is a removal this holder made on its own, because the key stopped naming it: the key lives on in
     * the shared set, so the stamp only keeps an older copy out and is never offered back to it.
     */
    @Serializable
    private class Stamp(val hash: String? = null, val modified: Long = 0, val pending: Boolean = false, val dropped: Boolean = false)

    /** A save or removal made here that is waiting to be sent: [saved] is when, by this machine's clock; [json] is null for a removal. */
    class Pending internal constructor(val key: String, val saved: Long, val json: String?, internal val hash: String?)

    private val yaml = Yaml(configuration = YamlConfiguration(strictMode = false, encodeDefaults = false))
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    /**
     * What travels: the announcement with no fields left at their defaults, which the receiver fills in again, and
     * beside them its own lines under [SOURCE].
     */
    private val wire = Json { ignoreUnknownKeys = true }
    private val fileSerializer = MapSerializer(String.serializer(), Announcement.serializer())
    private val stateSerializer = MapSerializer(String.serializer(), Stamp.serializer())
    private val stamps = HashMap<String, Stamp>()

    /** For each announcement held, the lines that say it in a file, comments included; see [Layout]. */
    private val sources = HashMap<String, String>()

    /** The file's text as of the last time it parsed or was written here; what [backup] keeps. */
    private var lastGood: String? = null

    /** What is loaded now. A new map for every change, so it is safe to read from any thread. */
    @Volatile
    var announcements: Map<String, Announcement> = emptyMap()
        private set

    init {
        if (stateFile.exists()) stamps.putAll(json.decodeFromString(stateSerializer, stateFile.readText()))
    }

    /**
     * Reads the file again and returns what changed since the last time it was known: new or edited keys, and keys
     * that are gone, each stamped with when the file was saved. Throws, changing nothing, if the file doesn't parse
     * (after writing the last working text to `<file>.bak`).
     */
    @Synchronized
    fun scan(): List<Entry> {
        val text = if (file.exists()) file.readText() else ""
        val loaded: Map<String, Announcement>
        val written: Map<String, String>
        try {
            loaded = decode(text)
            written = Layout.of(text, yaml)?.parts?.associate { it.key to it.source }.orEmpty()
        } catch (e: Exception) {
            backup()
            throw e
        }
        lastGood = text
        sources.clear()
        loaded.forEach { (key = key, announcement = value) -> sources[key] = source(key, announcement, written[key]) }
        val saved = if (file.exists()) file.getLastModifiedTime().toMillis() else System.currentTimeMillis()

        val changes = ArrayList<Entry>()
        loaded.forEach { (key = key, announcement = value) ->
            val source = sources.getValue(key)
            val hash = hash(announcement, source)
            val known = stamps[key]
            // A stamp of 1.4 told announcements apart by what they say alone. One that still says the same is the same
            // save: it keeps its time, and its lines are shared from its next save on.
            if (known != null && known.hash == hash(announcement)) stamps[key] = Stamp(hash, known.modified, known.pending, known.dropped)
            else if (known?.hash != hash) {
                stamps[key] = Stamp(hash, saved, pending = true)
                changes += Entry(key, saved, shared(announcement, source))
            }
        }
        stamps.toMap().forEach { (key = key, stamp = value) ->
            if (stamp.hash != null && key !in loaded) {
                stamps[key] = Stamp(null, saved, pending = true)
                changes += Entry(key, saved, null)
            }
        }
        announcements = loaded
        saveState()
        return changes
    }

    /**
     * Takes [entry] if it is newer than what is held (a removal also if it is just as new), in memory only: [write]
     * puts it in the file. Returns whether it was taken; an entry that doesn't parse is not.
     */
    @Synchronized
    fun apply(entry: Entry): Boolean {
        // A save not yet sent is stamped by this machine's clock; it is sent first, and then compared.
        if (stamps[entry.key]?.pending == true) return false
        val held = stamps[entry.key]?.modified ?: 0
        if (if (entry.json == null) entry.modified < held else entry.modified <= held) return false

        if (entry.json == null) {
            announcements = announcements - entry.key
            sources.remove(entry.key)
            stamps[entry.key] = Stamp(null, entry.modified, dropped = entry.dropped)
        } else {
            val announcement: Announcement
            val source: String
            try {
                val received = wire.parseToJsonElement(entry.json).jsonObject
                announcement = wire.decodeFromJsonElement(Announcement.serializer(), received).normalized()
                source = source(entry.key, announcement, (received[SOURCE] as? JsonPrimitive)?.takeIf { it.isString }?.content)
            } catch (e: Exception) {
                return false
            }
            announcements = announcements + (entry.key to announcement)
            sources[entry.key] = source
            stamps[entry.key] = Stamp(hash(announcement, source), entry.modified)
        }
        return true
    }

    /** Whether the file exists. */
    fun exists(): Boolean = file.exists()

    /** Whether any key has been seen, saved or removed; false for a store that has never held anything. */
    @Synchronized
    fun hasHistory(): Boolean = stamps.isNotEmpty()

    /**
     * Writes what is loaded to the file and keeps the state in step with it. The file stays as it was but for the
     * announcements that changed: each is replaced by its new lines, one that is gone is taken out, and a new one is
     * added after the others. A file that had nothing in it starts with [HEADER].
     *
     * Not if the file has been saved since it was last read or written here, or has never parsed: what is in it is
     * newer than this, and the next [scan] that can takes it. Returns whether the file was written.
     */
    @Synchronized
    fun write(): Boolean {
        file.parent?.createDirectories()
        val text = compose()
        // Beside the file and then renamed over it, so that nothing reading it ever sees half of it.
        val temporary = file.resolveSibling(file.fileName.toString() + ".tmp")
        temporary.writeText(text)
        // Looked at last, so that as little as can be happens between this and the rename.
        if (file.exists() && file.readText() != lastGood) {
            Files.delete(temporary)
            return false
        }
        try {
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING)
        }
        lastGood = text
        saveState()
        return true
    }

    /** Keeps the last working text as `<file>.bak`, from what is loaded if the file never parsed. */
    private fun backup() {
        val good = lastGood?.takeIf { it.isNotBlank() && announcements.isNotEmpty() } ?: announcements.takeIf { it.isNotEmpty() }?.let { compose() } ?: return
        file.resolveSibling(file.fileName.toString() + ".bak").writeText(good)
    }

    /** What is loaded as a file: the text last read or written here, changed only where its announcements did. */
    private fun compose(): String {
        val before = lastGood.orEmpty()
        // A text that can't be cut by lines keeps only the comments at its head.
        val layout = Layout.of(before, yaml) ?: Layout([], before.lineSequence().takeWhile { Layout.isEmpty(it) }.joinToString("") { it + "\n" })
        val text = StringBuilder()
        // Comments set apart from an announcement that is gone stay where it was; the blank lines above it do when the next
        // one has nothing of its own to set it apart.
        var left = ""
        var space = ""
        for (part in layout.parts) {
            val source = sources[part.key]
            if (source != null) {
                text.append((left + part.gap).ifEmpty { space }).append(source)
                left = ""
                space = ""
            } else if (part.gap.isNotBlank()) left += part.gap
            else if (part.gap.isNotEmpty()) space = part.gap
        }
        var tail = layout.tail
        text.append(left)
        // With none of the old announcements left, what the file says around them is its head, and new ones go below it.
        if (layout.parts.none { it.key in sources }) {
            text.append(if (before.isBlank()) HEADER else tail)
            tail = ""
        }
        val there = layout.parts.mapTo(HashSet()) { it.key }
        for (key in announcements.keys) {
            if (key in there) continue
            if (text.isNotEmpty() && !text.endsWith("\n\n")) text.append('\n')
            text.append(sources.getValue(key))
        }
        text.append(tail)
        // Should the pieces not add up to what is loaded, the announcements are written one after another.
        val whole = text.toString().takeIf { says(it) } ?: (HEADER + announcements.keys.joinToString("") { "\n" + sources.getValue(it) })
        return if ("\r\n" in before) whole.replace("\n", "\r\n") else whole
    }

    /** Whether [text] reads back as what is loaded, lines and all. */
    private fun says(text: String): Boolean = try {
        decode(text) == announcements && (announcements.isEmpty() || Layout.of(text, yaml)?.parts?.associate { it.key to it.source } == sources)
    } catch (e: Exception) {
        false
    }

    private fun decode(text: String): Map<String, Announcement> =
        if (Layout.isEmpty(text)) emptyMap() else yaml.decodeFromString(fileSerializer, text).mapValues { it.value.normalized() }

    /**
     * The lines that say [announcement] under [key]: [written] when those say it by themselves, else lines made from
     * it, with only the settings that differ from their defaults. Lines that lean on the rest of their file (a YAML
     * alias) don't, nor do ones that arrived saying something else.
     */
    private fun source(key: String, announcement: Announcement, written: String?): String = written?.takeIf { saysAlone(it, key, announcement) }
        ?: (yaml.encodeToString(fileSerializer, mapOf(key to announcement)).trimEnd() + "\n")

    private fun saysAlone(source: String, key: String, announcement: Announcement): Boolean = try {
        val layout = Layout.of(source, yaml)
        val part = layout?.parts?.singleOrNull()
        part != null && layout.tail.isEmpty() && part.gap.isEmpty() && part.source == source && decode(source) == mapOf(key to announcement)
    } catch (e: Exception) {
        false
    }

    /** [announcement] and its lines as they travel. */
    private fun shared(announcement: Announcement, source: String): String =
        JsonObject(wire.encodeToJsonElement(Announcement.serializer(), announcement).jsonObject + (SOURCE to JsonPrimitive(source))).toString()

    /** [key] as it is held now, or as the removal that replaced it; null for a key never seen, or dropped because it stopped naming this holder (that is not a removal of the announcement). */
    @Synchronized
    fun entry(key: String): Entry? {
        val stamp = stamps[key]?.takeUnless { it.dropped } ?: return null
        val announcement = announcements[key] ?: return Entry(key, stamp.modified, null)
        return Entry(key, stamp.modified, shared(announcement, sources.getValue(key)))
    }

    /** Every key seen, as it is held now or as the removal that replaced it. */
    @Synchronized
    fun allEntries(): List<Entry> = stamps.keys.mapNotNull { entry(it) }

    /** [allEntries] without the saves still waiting to be sent: those the shared set can be given as they are. */
    @Synchronized
    fun settledEntries(): List<Entry> = stamps.filterValues { !it.pending }.keys.mapNotNull { entry(it) }

    /** The saves and removals made here that the shared set hasn't taken yet, oldest key first. */
    @Synchronized
    fun pending(): List<Pending> = stamps.filterValues { it.pending }.toSortedMap().map { (key = key, stamp = value) ->
        val announcement = announcements[key]
        Pending(key, stamp.modified, if (stamp.hash == null || announcement == null) null else shared(announcement, sources.getValue(key)), stamp.hash)
    }

    /**
     * Records what became of [pending]: the shared set stamped it [assigned], or turned it down for holding a newer
     * copy (0), which [apply] then takes from it. Does nothing for a key saved again in the meantime, which is still pending.
     */
    @Synchronized
    fun settle(pending: Pending, assigned: Long) {
        val stamp = stamps[pending.key] ?: return
        if (!stamp.pending || stamp.hash != pending.hash || stamp.modified != pending.saved) return
        stamps[pending.key] = Stamp(stamp.hash, assigned)
        saveState()
    }

    /**
     * Which of [master], the shared copies, a holder of [server] should [apply]: those that name it (all of them for
     * null, the proxy), a removal for each key it holds that no longer names it, and the removals as they come, for
     * the times to be known. An entry older than the holder's is left in: [apply] turns it down.
     */
    @Synchronized
    fun relevant(server: String?, master: Collection<Entry>): List<Entry> = master.mapNotNull { entry ->
        val held = stamps[entry.key]
        if (entry.json == null) return@mapNotNull entry.takeIf { entry.key in announcements || held == null || held.modified < entry.modified }
        val named = server == null || try {
            wire.decodeFromString(Announcement.serializer(), entry.json).appliesTo(server)
        } catch (e: Exception) {
            return@mapNotNull null
        }
        when {
            named -> entry
            entry.key in announcements && entry.modified >= (held?.modified ?: 0) -> Entry(entry.key, entry.modified, null, dropped = true)
            else -> null
        }
    }

    private fun hash(announcement: Announcement, source: String? = null): String = MessageDigest.getInstance("SHA-256")
        .digest((json.encodeToString(Announcement.serializer(), announcement) + source?.let { "\n$it" }.orEmpty()).toByteArray())
        .joinToString("") { "%02x".format(it) }

    private fun saveState() {
        stateFile.parent?.createDirectories()
        stateFile.writeText(json.encodeToString(stateSerializer, stamps))
    }

    private companion object {
        const val SOURCE = "yaml"
        const val HEADER = """# Announcements: each key below is one announcement. With redis on, saved changes are shared with the other servers and
# the proxy, and each server keeps the keys that name it in `servers`. An empty file has none yet.
#
# Your comments are kept. Those inside an announcement, or directly above its key, are shared along with it; those set
# apart from a key by a blank line, like these, stay in this file.
#
# Settings of an announcement (all optional):
#   enable: true      false switches it off without deleting it
#   delay: 300        seconds before the first automatic run; with delay and repeat both 0 it only runs from
#                     /xannounce and /xgannounce
#   repeat: 1800      seconds between automatic runs; 0 runs it once
#   servers: []       the servers that hold and run it: names as the proxy knows them, with * and ? wildcards
#                     (skyblock-*); empty means every server, and only the servers listed keep it in their file
#   actions: []       run in order, each one of:
#     delay: 2s 10t           pause: seconds, or a number and unit (t ticks, ms, s, m, h, d)
#     command: "say hi"       console command
#     message: "text"         chat line, or a list of lines; &-codes, &#RRGGBB and MiniMessage work
#     condition: "%a% == b"   runs the actions under 'true': or else those under 'false':
#   {name}, {uuid}, %player_name% and other PlaceholderAPI placeholders resolve for the player it was run for
#   (each viewer for a message when there is none).
#
# "example":
#   enable: true
#   delay: 300
#   repeat: 1800
#   servers:
#   - "survival-*"
#   actions:
#   - message: "&6Hello, {name}!"
#   - delay: 2s
#   - condition: "%player_level% >= 10"
#     'true':
#     - command: "give {name} bread"
"""
    }
}
