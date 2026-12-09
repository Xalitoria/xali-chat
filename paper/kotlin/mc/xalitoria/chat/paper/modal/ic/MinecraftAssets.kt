package mc.xalitoria.chat.paper.modal.ic

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Duration
import java.util.Collections
import java.util.zip.ZipFile
import javax.imageio.ImageIO
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile

/**
 * Reads textures, item/block models, fonts and English translations from a cached Minecraft client jar and an optional
 * server resource pack overlay (such as Nexo, Oraxen or ItemsAdder). Every lookup is safe to call before downloads
 * finish: missing assets return null and callers fall back cleanly.
 */
class MinecraftAssets(
    private val cacheDir: Path? = null,
    private val logInfo: (String) -> Unit = {},
    private val logWarn: (String) -> Unit = {},
) : AutoCloseable {
    private val lock = Any()
    private val zips = mutableListOf<ZipFile>()

    @Volatile
    private var translations: Map<String, String> = emptyMap()

    @Volatile
    private var fontCache: MinecraftFont? = null

    private val imageCache: MutableMap<String, BufferedImage?> = Collections.synchronizedMap(
        object : LinkedHashMap<String, BufferedImage?>(128, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, BufferedImage?>) = size > MAX_IMAGE_CACHE
        }
    )

    private val jsonCache: MutableMap<String, JsonObject?> = Collections.synchronizedMap(
        object : LinkedHashMap<String, JsonObject?>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, JsonObject?>) = size > MAX_JSON_CACHE
        }
    )

    /** True once at least one asset archive (vanilla client jar or pack overlay) is open. */
    val ready: Boolean get() = synchronized(lock) { zips.isNotEmpty() }

    /**
     * Loads archives in priority order (first wins): e.g. `[overlayPack, vanillaClientJar]`. Closes any previously
     * opened archives and resets caches so reloads pick up updated packs.
     */
    fun loadArchives(paths: List<Path>) {
        val opened = mutableListOf<ZipFile>()
        for (path in paths) {
            if (!path.isRegularFile()) continue
            runCatching { ZipFile(path.toFile()) }
                .onSuccess { opened.add(it) }
                .onFailure { logWarn("Could not open asset archive ${path.fileName}: ${it.message}") }
        }
        synchronized(lock) {
            zips.forEach { runCatching { it.close() } }
            zips.clear()
            zips.addAll(opened)
            imageCache.clear()
            jsonCache.clear()
            fontCache = null
            translations = loadTranslationsLocked()
        }
    }

    /**
     * Ensures the vanilla client jar for [minecraftVersion] is cached in [cacheDir] (downloading from Mojang's manifest
     * when [download] is true and not already cached) and mounts [overlayPack] above it if present. Run off the main thread.
     */
    fun loadFromCacheOrDownload(minecraftVersion: String, download: Boolean, overlayPack: Path?) {
        val dir = cacheDir ?: return
        val versionJar = dir.resolve("$minecraftVersion-client.jar")
        val vanilla = when {
            versionJar.isRegularFile() -> versionJar
            download -> downloadClientJar(minecraftVersion, dir)
            else -> findAnyCachedJar(dir)
        }
        val sources = mutableListOf<Path>()
        if (overlayPack != null && overlayPack.isRegularFile()) sources.add(overlayPack)
        if (vanilla != null && vanilla.isRegularFile()) sources.add(vanilla)
        loadArchives(sources)
        if (sources.isNotEmpty()) {
            logInfo("Loaded interactive chat assets from ${sources.joinToString { it.fileName.toString() }} (${translations.size} translations)")
        }
    }

    /** Returns the Minecraft bitmap font backed by loaded font providers (and pixel fallbacks when assets are absent). */
    fun font(): MinecraftFont = fontCache ?: synchronized(lock) {
        fontCache ?: MinecraftFont(
            defaultGlyphs = loadFontGlyphs(MinecraftFont.DEFAULT_FONT),
            translator = ::translate,
            fontLoader = ::loadFontGlyphs,
        ).also { fontCache = it }
    }

    /** Translates a Minecraft translation key (`item.minecraft.diamond_sword`) using `en_us.json`, applying `%s` arguments. */
    fun translate(key: String, args: List<String> = []): String {
        val pattern = translations[key] ?: return fallbackTranslation(key)
        if (args.isEmpty()) return pattern.replace("%%", "%")
        var positional = 0
        return FORMAT_ARG.replace(pattern) { match ->
            val raw = match.value
            if (raw == "%%") "%"
            else {
                val explicit = match.groupValues[1].toIntOrNull()
                val index = if (explicit != null) explicit - 1 else positional++
                args.getOrNull(index) ?: ""
            }
        }
    }

    /** Reads raw bytes for [entryPath] (e.g. `assets/minecraft/textures/item/diamond_sword.png`) from the highest-priority archive. */
    fun bytes(entryPath: String): ByteArray? = synchronized(lock) {
        for (zip in zips) {
            val entry = zip.getEntry(entryPath) ?: continue
            return runCatching { zip.getInputStream(entry).use { it.readBytes() } }.getOrNull()
        }
        null
    }

    /** Reads and caches a PNG image from the archives. */
    fun image(entryPath: String): BufferedImage? {
        if (imageCache.containsKey(entryPath)) return imageCache[entryPath]
        val decoded = bytes(entryPath)?.let { raw ->
            runCatching { ImageIO.read(ByteArrayInputStream(raw)) }.getOrNull()
        }
        imageCache[entryPath] = decoded
        return decoded
    }

    /** Reads and caches a JSON object from the archives. */
    fun json(entryPath: String): JsonObject? {
        if (jsonCache.containsKey(entryPath)) return jsonCache[entryPath]
        val parsed = bytes(entryPath)?.let { raw ->
            runCatching { JSON.parseToJsonElement(String(raw, Charsets.UTF_8)).jsonObject }.getOrNull()
        }
        jsonCache[entryPath] = parsed
        return parsed
    }

    /** Reads [entryPath] from every loaded archive in priority order (overlay packs before vanilla). */
    fun allJsons(entryPath: String): List<JsonObject> = synchronized(lock) {
        val result = mutableListOf<JsonObject>()
        for (zip in zips) {
            val entry = zip.getEntry(entryPath) ?: continue
            runCatching {
                val text = zip.getInputStream(entry).use { String(it.readBytes(), Charsets.UTF_8) }
                JSON.parseToJsonElement(text).jsonObject
            }.onSuccess { result.add(it) }
        }
        result
    }

    /** Resolves a namespaced texture id (`minecraft:item/diamond_sword` or `item/diamond_sword`) to its PNG. */
    fun texture(id: String): BufferedImage? {
        val clean = id.removePrefix("#")
        val [ns, path] = splitKey(clean)
        return image("assets/$ns/textures/$path.png")
    }

    /** Resolves a font bitmap texture id (`minecraft:font/ascii.png` or `font/ascii.png`) to its PNG. */
    fun fontImage(fileId: String): BufferedImage? {
        val [ns, rawPath] = splitKey(fileId)
        val path = if (rawPath.endsWith(".png")) rawPath else "$rawPath.png"
        return image("assets/$ns/textures/$path")
    }

    /** Loads all `space` and `bitmap` glyphs for [fontKey], expanding `reference` providers across loaded archives. */
    internal fun loadFontGlyphs(fontKey: String): Map<Int, MinecraftFont.Glyph> {
        val normalized = normalizeKey(fontKey)
        val glyphs = HashMap<Int, MinecraftFont.Glyph>()
        collectFontProviders(normalized, HashSet(), glyphs)
        if (glyphs.isEmpty() && normalized == MinecraftFont.DEFAULT_FONT) {
            image("assets/minecraft/textures/font/ascii.png")?.let { glyphs.putAll(MinecraftFont.asciiGlyphs(it)) }
        }
        return glyphs
    }

    private fun collectFontProviders(
        fontKey: String,
        seen: MutableSet<String>,
        out: MutableMap<Int, MinecraftFont.Glyph>,
    ) {
        if (!seen.add(fontKey)) return
        val [ns, name] = splitKey(fontKey)
        for (doc in allJsons("assets/$ns/font/$name.json")) {
            val providers = doc["providers"] as? JsonArray ?: continue
            for (elem in providers) {
                val obj = elem as? JsonObject ?: continue
                val filter = obj["filter"] as? JsonObject
                if (filter != null) {
                    if (filter["uniform"]?.jsonPrimitive?.booleanOrNull == true) continue
                    if (filter["jp"]?.jsonPrimitive?.booleanOrNull == true) continue
                }
                when (obj["type"]?.jsonPrimitive?.content?.removePrefix("minecraft:")) {
                    "reference" -> {
                        val id = obj["id"]?.jsonPrimitive?.content ?: continue
                        collectFontProviders(normalizeKey(id), seen, out)
                    }
                    "space" -> {
                        val advances = obj["advances"] as? JsonObject ?: continue
                        for ([key, value] in advances) {
                            if (key.isEmpty()) continue
                            val cp = key.codePointAt(0)
                            val adv = (value as? JsonPrimitive)?.doubleOrNull?.toInt() ?: continue
                            out.putIfAbsent(cp, MinecraftFont.Glyph.Space(adv))
                        }
                    }
                    "bitmap" -> {
                        val file = obj["file"]?.jsonPrimitive?.content ?: continue
                        val sheet = fontImage(file) ?: continue
                        val charsArr = obj["chars"] as? JsonArray ?: continue
                        val rowCodePoints = charsArr.mapNotNull { (it as? JsonPrimitive)?.content?.codePoints()?.toArray() }
                        if (rowCodePoints.isEmpty()) continue
                        val cols = rowCodePoints.first().size
                        if (cols <= 0) continue
                        val cellW = sheet.width / cols
                        val cellH = sheet.height / rowCodePoints.size
                        if (cellW <= 0 || cellH <= 0) continue
                        val height = obj["height"]?.jsonPrimitive?.intOrNull ?: 8
                        if (height <= 0) continue
                        val ascent = obj["ascent"]?.jsonPrimitive?.intOrNull ?: 7
                        val scaleFactor = height.toDouble() / cellH.toDouble()
                        rowCodePoints.forEachIndexed { rowIdx, cps ->
                            val limit = minOf(cols, cps.size)
                            for (colIdx in 0 until limit) {
                                val cp = cps[colIdx]
                                if (cp == 0 || cp in out) continue
                                val srcX = colIdx * cellW
                                val srcY = rowIdx * cellH
                                val contentW = MinecraftFont.measureContentWidth(sheet, srcX, srcY, cellW, cellH)
                                val advance = if (cp == ' '.code) 4 else (0.5 + contentW * scaleFactor).toInt() + 1
                                out[cp] = MinecraftFont.Glyph.Bitmap(sheet, srcX, srcY, cellW, cellH, contentW, height, ascent, advance)
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Resolves an item's visual model from 1.21.4+/26.x `assets/<ns>/items/<path>.json` and its `models/<path>.json` parent chain.
     */
    fun resolveItemModel(itemModelKey: String, customModelData: Double? = null): ResolvedModel? {
        val [ns, path] = splitKey(itemModelKey)
        val itemDef = json("assets/$ns/items/$path.json")
        val modelKey = itemDef?.get("model")?.let { pickModel(it, customModelData) }
            ?: "$ns:item/$path"
        return resolveModelChain(modelKey)
    }

    private fun pickModel(element: JsonElement, cmd: Double?): String? {
        val obj = element as? JsonObject ?: return null
        val type = obj["type"]?.jsonPrimitive?.content?.removePrefix("minecraft:") ?: return null
        return when (type) {
            "model" -> obj["model"]?.jsonPrimitive?.content
            "special" -> obj["base"]?.jsonPrimitive?.content
            "range_dispatch" -> {
                val property = obj["property"]?.jsonPrimitive?.content?.removePrefix("minecraft:")
                if (property == "custom_model_data" && cmd != null) {
                    val entries = obj["entries"] as? JsonArray
                    var bestThreshold = Double.NEGATIVE_INFINITY
                    var bestModel: JsonElement? = null
                    entries?.forEach { entry ->
                        val eObj = entry as? JsonObject ?: return@forEach
                        val threshold = eObj["threshold"]?.jsonPrimitive?.doubleOrNull ?: return@forEach
                        if (cmd >= threshold && threshold >= bestThreshold) {
                            bestThreshold = threshold
                            bestModel = eObj["model"]
                        }
                    }
                    bestModel?.let { pickModel(it, cmd) } ?: obj["fallback"]?.let { pickModel(it, cmd) }
                } else {
                    obj["fallback"]?.let { pickModel(it, cmd) }
                }
            }
            "condition" -> obj["on_false"]?.let { pickModel(it, cmd) } ?: obj["on_true"]?.let { pickModel(it, cmd) }
            "select" -> obj["fallback"]?.let { pickModel(it, cmd) }
                ?: (obj["cases"] as? JsonArray)?.firstOrNull()?.let { (it as? JsonObject)?.get("model")?.let { m -> pickModel(m, cmd) } }
            "composite" -> (obj["models"] as? JsonArray)?.firstOrNull()?.let { pickModel(it, cmd) }
            else -> obj["model"]?.jsonPrimitive?.content ?: obj["fallback"]?.let { pickModel(it, cmd) }
        }
    }

    private fun resolveModelChain(modelKey: String): ResolvedModel? {
        val textures = LinkedHashMap<String, String>()
        var isBlock = false
        var current: String? = modelKey
        var depth = 0
        while (current != null && depth++ < 16) {
            val [ns, path] = splitKey(current)
            if (path.startsWith("block/cube") || path == "block/block" || path.startsWith("block/orientable") || path.startsWith("block/slab") || path.startsWith("block/stairs")) {
                isBlock = true
            }
            val obj = json("assets/$ns/models/$path.json") ?: break
            (obj["textures"] as? JsonObject)?.forEach { [k, v] ->
                if (k !in textures && v is JsonPrimitive) textures[k] = v.content
            }
            val parent = obj["parent"]?.jsonPrimitive?.content
            if (parent != null && (parent.removePrefix("minecraft:").startsWith("block/"))) {
                isBlock = true
            }
            current = parent
        }
        if (textures.isEmpty()) return null
        // Resolve texture variable references like "#all" -> "minecraft:block/stone".
        val resolved = LinkedHashMap<String, String>()
        for ([k, v] in textures) {
            var value = v
            var hops = 0
            while (value.startsWith("#") && hops++ < 8) {
                value = textures[value.substring(1)] ?: break
            }
            if (!value.startsWith("#")) resolved[k] = value
        }
        val layers = (0..4).mapNotNull { resolved["layer$it"] }
        if (layers.isNotEmpty()) return ResolvedModel.Flat(layers)
        if (isBlock) {
            val top = resolved["top"] ?: resolved["up"] ?: resolved["end"] ?: resolved["all"] ?: resolved["particle"]
            val left = resolved["front"] ?: resolved["north"] ?: resolved["side"] ?: resolved["all"] ?: top
            val right = resolved["side"] ?: resolved["east"] ?: resolved["south"] ?: left ?: top
            if (top != null && left != null && right != null) {
                return ResolvedModel.Cube(top, left, right)
            }
        }
        val fallback = resolved["particle"] ?: resolved.values.firstOrNull() ?: return null
        return ResolvedModel.Flat([fallback])
    }

    private fun loadTranslationsLocked(): Map<String, String> {
        val merged = HashMap<String, String>(8192)
        // Load lowest-priority archive first so overlay packs win.
        for (zip in zips.asReversed()) {
            val entry = zip.getEntry("assets/minecraft/lang/en_us.json") ?: continue
            runCatching {
                val text = zip.getInputStream(entry).use { String(it.readBytes(), Charsets.UTF_8) }
                JSON.parseToJsonElement(text).jsonObject.forEach { [k, v] ->
                    if (v is JsonPrimitive) merged[k] = v.content
                }
            }
        }
        return merged
    }

    private fun downloadClientJar(minecraftVersion: String, dir: Path): Path? {
        return try {
            dir.createDirectories()
            val client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(15))
                .build()
            fun fetchText(url: String): String {
                val req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30)).GET().build()
                val res = client.send(req, HttpResponse.BodyHandlers.ofString())
                check(res.statusCode() == 200) { "HTTP ${res.statusCode()} for $url" }
                return res.body()
            }
            val manifest = JSON.parseToJsonElement(fetchText(VERSION_MANIFEST_URL)).jsonObject
            val versions = manifest["versions"]?.jsonArray ?: return null
            val releaseId = manifest["latest"]?.jsonObject?.get("release")?.jsonPrimitive?.content
            val entry = versions.firstOrNull { it.jsonObject["id"]?.jsonPrimitive?.content == minecraftVersion }?.jsonObject
                ?: versions.firstOrNull { it.jsonObject["id"]?.jsonPrimitive?.content == releaseId }?.jsonObject
                ?: return null
            val resolvedId = entry["id"]?.jsonPrimitive?.content ?: minecraftVersion
            val target = dir.resolve("$resolvedId-client.jar")
            if (target.isRegularFile()) return target

            val versionUrl = entry["url"]?.jsonPrimitive?.content ?: return null
            val versionMeta = JSON.parseToJsonElement(fetchText(versionUrl)).jsonObject
            val clientDownload = versionMeta["downloads"]?.jsonObject?.get("client")?.jsonObject ?: return null
            val clientUrl = clientDownload["url"]?.jsonPrimitive?.content ?: return null
            val expectedSha1 = clientDownload["sha1"]?.jsonPrimitive?.content?.lowercase()

            logInfo("Downloading Minecraft $resolvedId client assets for Discord interactive chat...")
            val tmp = dir.resolve("$resolvedId-client.jar.part")
            val req = HttpRequest.newBuilder(URI.create(clientUrl)).timeout(Duration.ofSeconds(120)).GET().build()
            val res = client.send(req, HttpResponse.BodyHandlers.ofFile(tmp))
            check(res.statusCode() == 200) { "HTTP ${res.statusCode()} downloading client jar" }
            if (expectedSha1 != null) {
                val actualSha1 = sha1(tmp)
                if (actualSha1 != expectedSha1) {
                    Files.deleteIfExists(tmp)
                    error("Client jar SHA-1 mismatch (expected $expectedSha1, got $actualSha1)")
                }
            }
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING)
            target
        } catch (e: Exception) {
            logWarn("Could not download Minecraft client assets for $minecraftVersion: ${e.message}")
            findAnyCachedJar(dir)
        }
    }

    private fun findAnyCachedJar(dir: Path): Path? {
        if (!dir.exists()) return null
        return runCatching {
            Files.list(dir).use { stream ->
                stream.filter { it.isRegularFile() && it.fileName.toString().endsWith("-client.jar") }
                    .findFirst().orElse(null)
            }
        }.getOrNull()
    }

    override fun close() {
        synchronized(lock) {
            zips.forEach { runCatching { it.close() } }
            zips.clear()
            imageCache.clear()
            jsonCache.clear()
            fontCache = null
        }
    }

    /** Simplified vanilla/resource-pack item model geometry resolved for Discord card rendering. */
    sealed interface ResolvedModel {
        /** Layered 2D item sprite stack. */
        data class Flat(val layers: List<String>) : ResolvedModel

        /** Isometric 3D block cube with [top], [left], and [right] face textures. */
        data class Cube(val top: String, val left: String, val right: String) : ResolvedModel
    }

    companion object {
        private const val VERSION_MANIFEST_URL = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
        private const val MAX_IMAGE_CACHE = 512
        private const val MAX_JSON_CACHE = 1024
        private val JSON = Json { ignoreUnknownKeys = true }
        private val FORMAT_ARG = Regex("%%|%(\\d+)\\\$s|%s")

        fun splitKey(key: String): Pair<String, String> {
            val colon = key.indexOf(':')
            return if (colon < 0) "minecraft" to key else key.substring(0, colon) to key.substring(colon + 1)
        }

        fun normalizeKey(key: String): String {
            val [ns, path] = splitKey(key)
            return "$ns:$path"
        }

        private fun fallbackTranslation(key: String): String =
            key.substringAfterLast('.').split('_').joinToString(" ") { part ->
                part.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            }

        private fun sha1(path: Path): String {
            val digest = MessageDigest.getInstance("SHA-1")
            Files.newInputStream(path).use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read < 0) break
                    digest.update(buf, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
