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
import mc.xalitoria.chat.paper.external.NexoHook
import mc.xalitoria.chat.paper.modal.ic.ItemDetails.ItemSnapshot
import net.kyori.adventure.text.Component
import java.awt.Color
import java.awt.color.ColorSpace
import java.awt.image.BufferedImage
import java.awt.image.DataBuffer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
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
import kotlin.math.roundToInt

/**
 * Reads textures, item/block models, fonts, `pack.mcmeta` overlays, and English translations from a cached Minecraft
 * client jar, an optional server resource pack zip, and/or Nexo's live in-memory `ResourcePack`. Every lookup is safe
 * to call before downloads finish: missing assets return null and callers fall back cleanly.
 */
class MinecraftAssets(
    private val cacheDir: Path? = null,
    private val logInfo: (String) -> Unit = {},
    private val logWarn: (String) -> Unit = {},
) : AutoCloseable {
    private sealed interface AssetSource : AutoCloseable {
        val label: String
        val overlays: List<String>

        fun rawBytes(path: String): ByteArray?

        fun bytes(entryPath: String): ByteArray? {
            for (dir in overlays) rawBytes("$dir/$entryPath")?.let { return it }
            return rawBytes(entryPath)
        }

        fun allBytes(entryPath: String): List<ByteArray> {
            val out = mutableListOf<ByteArray>()
            for (dir in overlays) rawBytes("$dir/$entryPath")?.let { out.add(it) }
            rawBytes(entryPath)?.let { out.add(it) }
            return out
        }
    }

    private class ZipSource(
        override val label: String,
        private val zip: ZipFile,
        override val overlays: List<String>,
    ) : AssetSource {
        override fun rawBytes(path: String): ByteArray? {
            val entry = zip.getEntry(path) ?: return null
            if (entry.size > MAX_PACK_ENTRY_BYTES) return null
            return runCatching {
                zip.getInputStream(entry).use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val read = input.read(buf)
                        if (read < 0) break
                        total += read
                        if (total > MAX_PACK_ENTRY_BYTES) return null
                        out.write(buf, 0, read)
                    }
                    out.toByteArray()
                }
            }.getOrNull()
        }

        override fun close() {
            try { zip.close() } catch (_: Throwable) {}
        }
    }

    private class MemorySource(
        override val label: String,
        private val entries: Map<String, ByteArray>,
        override val overlays: List<String>,
    ) : AssetSource {
        override fun rawBytes(path: String): ByteArray? = entries[path]
        override fun close() {}
    }

    private val lock = Any()
    private val sources = mutableListOf<AssetSource>()

    private class PalettedSpec(
        val baseTexture: String,
        val paletteKey: String,
        val permutationPalette: String,
    )

    @Volatile
    private var translations: Map<String, String> = emptyMap()

    @Volatile
    private var palettedTextures: Map<String, PalettedSpec> = emptyMap()

    @Volatile
    private var fontCache: MinecraftFont? = null

    private val imageCache: MutableMap<String, BufferedImage?> = Collections.synchronizedMap(object : LinkedHashMap<String, BufferedImage?>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, BufferedImage?>) = size > MAX_IMAGE_CACHE
    })

    private val jsonCache: MutableMap<String, JsonObject?> = Collections.synchronizedMap(object : LinkedHashMap<String, JsonObject?>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, JsonObject?>) = size > MAX_JSON_CACHE
    })

    private val modelCache: MutableMap<String, BakedModel?> = Collections.synchronizedMap(object : LinkedHashMap<String, BakedModel?>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, BakedModel?>) = size > MAX_JSON_CACHE
    })

    /** True once at least one asset source (live Nexo pack, pack zip, or vanilla client jar) is loaded. */
    val ready: Boolean get() = synchronized(lock) { sources.isNotEmpty() }

    /**
     * Loads zip archives in priority order (first wins): e.g. `[overlayPack, vanillaClientJar]`. Closes any previously
     * opened archives and resets caches so reloads pick up updated packs.
     */
    fun loadArchives(paths: List<Path>, minecraftVersion: String = DEFAULT_VERSION) {
        loadSources(memoryOverlays = [], archivePaths = paths, minecraftVersion = minecraftVersion)
    }

    /**
     * Loads live in-memory pack overlays (such as Nexo's `ResourcePack`) followed by zip [archivePaths] in priority
     * order, respecting `pack.mcmeta` version overlays for [minecraftVersion].
     */
    fun loadSources(
        memoryOverlays: List<Pair<String, Map<String, ByteArray>>>,
        archivePaths: List<Path>,
        minecraftVersion: String = DEFAULT_VERSION,
    ) {
        val packFormat = packFormatForVersion(minecraftVersion)
        val opened = mutableListOf<AssetSource>()
        for ([label, map] in memoryOverlays) {
            if (map.isEmpty()) continue
            val overlays = parseActiveOverlays(map["pack.mcmeta"], packFormat)
            opened.add(MemorySource(label, map, overlays))
        }
        val hasMemoryPack = opened.isNotEmpty()
        for (path in archivePaths) {
            if (!path.isRegularFile()) continue
            runCatching {
                val zip = ZipFile(path.toFile())
                val mcmeta = zip.getEntry("pack.mcmeta")?.let { e ->
                    runCatching { zip.getInputStream(e).use { it.readBytes() } }.getOrNull()
                }
                val overlays = parseActiveOverlays(mcmeta, packFormat)
                ZipSource(path.fileName.toString(), zip, overlays)
            }.onSuccess {
                opened.add(it)
            }.onFailure { err ->
                // Obfuscated Nexo pack.zip files intentionally corrupt ZIP headers; skip warning if live pack is loaded.
                if (!hasMemoryPack || !path.toString().contains("Nexo", ignoreCase = true)) {
                    logWarn("Could not open asset archive ${path.fileName}: ${err.message}")
                }
            }
        }
        synchronized(lock) {
            sources.forEach { try { it.close() } catch (_: Throwable) {} }
            sources.clear()
            sources.addAll(opened)
            imageCache.clear()
            jsonCache.clear()
            modelCache.clear()
            fontCache = null
            // Load lowest-priority source first so overlay packs win.
            val merged = HashMap<String, String>(8192)
            for (src in sources.asReversed()) for (raw in src.allBytes("assets/minecraft/lang/en_us.json").asReversed()) {
                parseJsonObject(raw)?.forEach { [k, v] -> if (v is JsonPrimitive) merged[k] = v.content }
            }
            translations = merged
            palettedTextures = loadPalettedTexturesLocked()
        }
    }

    /**
     * Ensures the vanilla client jar for [minecraftVersion] is cached in [cacheDir] (downloading from Mojang's manifest
     * when [download] is true and not already cached) and mounts [memoryOverlay] (e.g. live Nexo pack) and [overlayPack]
     * above it if present. Run off the main thread.
     */
    fun loadFromCacheOrDownload(
        minecraftVersion: String,
        download: Boolean,
        overlayPack: Path?,
        memoryOverlay: Pair<String, Map<String, ByteArray>>? = null,
    ) {
        val dir = cacheDir ?: return
        val versionJar = dir.resolve("$minecraftVersion-client.jar")
        val vanilla = when {
            versionJar.isRegularFile() -> versionJar
            download -> downloadClientJar(minecraftVersion, dir)
            else -> findAnyCachedJar(dir)
        }
        val memSources = if (memoryOverlay != null && memoryOverlay.second.isNotEmpty()) [memoryOverlay] else []
        val archiveSources = mutableListOf<Path>()
        if (overlayPack != null && overlayPack.isRegularFile()) archiveSources.add(overlayPack)
        if (vanilla != null && vanilla.isRegularFile()) archiveSources.add(vanilla)
        loadSources(memSources, archiveSources, minecraftVersion)
        val labels = synchronized(lock) { sources.map { it.label } }
        if (labels.isNotEmpty()) logInfo("Loaded interactive chat assets from ${labels.joinToString()} (${translations.size} translations)")
    }

    /** Returns the Minecraft bitmap font backed by loaded font providers (and pixel fallbacks when assets are absent). */
    fun font(): MinecraftFont = fontCache ?: synchronized(lock) {
        fontCache ?: MinecraftFont(
            defaultGlyphs = loadFontGlyphs(MinecraftFont.DEFAULT_FONT),
            translator = ::translate,
            fontLoader = ::loadFontGlyphs,
            componentPreprocessor = NexoHook::expandComponent,
        ).also { fontCache = it }
    }

    /** Translates a Minecraft translation key (`item.minecraft.diamond_sword`) using `en_us.json`, applying `%s` arguments. */
    fun translate(key: String, args: List<String> = []): String {
        val pattern = translations[key] ?: return key.substringAfterLast('.').split('_').joinToString(" ") { part ->
            part.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }
        if (args.isEmpty()) return pattern.replace("%%", "%")
        var positional = 0
        return FORMAT_ARG.replace(pattern) { match ->
            if (match.value == "%%") "%"
            else {
                val explicit = match.groupValues[1].toIntOrNull()
                args.getOrNull(if (explicit != null) explicit - 1 else positional++) ?: ""
            }
        }
    }

    /** Reads raw bytes for [entryPath] (e.g. `assets/minecraft/textures/item/diamond_sword.png`) from the highest-priority source. */
    fun bytes(entryPath: String): ByteArray? = synchronized(lock) {
        for (src in sources) src.bytes(entryPath)?.let { return it }
        null
    }

    /** Reads and caches a PNG image from the sources, preserving raw sRGB values for grayscale PNGs. */
    fun image(entryPath: String): BufferedImage? {
        if (imageCache.containsKey(entryPath)) return imageCache[entryPath]
        val decoded = bytes(entryPath)?.let(::decodeImage)
        imageCache[entryPath] = decoded
        return decoded
    }

    private fun decodeImage(raw: ByteArray): BufferedImage? {
        val decoded = runCatching {
            ImageIO.createImageInputStream(ByteArrayInputStream(raw)).use { iis ->
                if (iis == null) return null
                val readers = ImageIO.getImageReaders(iis)
                if (!readers.hasNext()) return null
                val reader = readers.next()
                try {
                    reader.setInput(iis, true, true)
                    val w = reader.getWidth(0)
                    val h = reader.getHeight(0)
                    if (w <= 0 || h <= 0 || w > MAX_IMAGE_DIMENSION || h > MAX_IMAGE_DIMENSION || w.toLong() * h > MAX_IMAGE_PIXELS) {
                        return null
                    }
                    reader.read(0)
                } finally {
                    reader.dispose()
                }
            }
        }.getOrNull() ?: return null
        if (decoded.colorModel.colorSpace.type != ColorSpace.TYPE_GRAY) return decoded
        // Java's ImageIO treats grayscale PNGs as linear CS_GRAY and gamma-boosts them on getRGB()/drawImage()
        // (e.g. vanilla stone.png avg 125.5 becomes ~186). Copy raw sRGB gray samples directly into TYPE_INT_ARGB.
        val w = decoded.width
        val h = decoded.height
        val raster = decoded.raster
        val hasAlpha = decoded.colorModel.hasAlpha() && raster.numBands >= 2
        val is16Bit = raster.transferType == DataBuffer.TYPE_USHORT
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val gRaw = raster.getSample(x, y, 0)
                val gray = (if (is16Bit) gRaw ushr 8 else gRaw).coerceIn(0, 255)
                val alpha = if (hasAlpha) {
                    val aRaw = raster.getSample(x, y, 1)
                    (if (is16Bit) aRaw ushr 8 else aRaw).coerceIn(0, 255)
                } else 255
                out.setRGB(x, y, (alpha shl 24) or (gray shl 16) or (gray shl 8) or gray)
            }
        }
        return out
    }

    /** Reads and caches a JSON object from the highest-priority source (tolerating trailing commas). */
    fun json(entryPath: String): JsonObject? {
        if (jsonCache.containsKey(entryPath)) return jsonCache[entryPath]
        val parsed = bytes(entryPath)?.let(::parseJsonObject)
        jsonCache[entryPath] = parsed
        return parsed
    }

    /** Reads [entryPath] from every active overlay and root of every loaded source in priority order (overlay packs before vanilla). */
    fun allJsons(entryPath: String): List<JsonObject> = synchronized(lock) {
        val result = mutableListOf<JsonObject>()
        for (src in sources) for (raw in src.allBytes(entryPath)) parseJsonObject(raw)?.let { result.add(it) }
        result
    }

    /**
     * Resolves a namespaced texture id (`minecraft:item/diamond_sword` or `item/diamond_sword`) to its PNG,
     * falling back to atlas `paletted_permutations` synthesis (such as trimmed armor item overlays).
     */
    fun texture(id: String): BufferedImage? {
        val clean = id.removePrefix("#")
        val [ns, rawPath] = splitKey(clean)
        val path = rawPath.removeSuffix(".png")
        image("assets/$ns/textures/$path.png")?.let { return it }
        val canonical = "$ns:$path"
        val spec = palettedTextures[canonical] ?: return null
        val cacheKey = "paletted:$canonical"
        if (imageCache.containsKey(cacheKey)) return imageCache[cacheKey]
        val rendered = synthesizePalettedTexture(spec)
        imageCache[cacheKey] = rendered
        return rendered
    }

    private fun loadPalettedTexturesLocked(): Map<String, PalettedSpec> {
        val result = HashMap<String, PalettedSpec>()
        for (atlasPath in PALETTED_ATLASES) {
            for (src in sources) for (raw in src.allBytes(atlasPath)) {
                val doc = parseJsonObject(raw) ?: continue
                val entries = doc["sources"] as? JsonArray ?: continue
                for (elem in entries) {
                    val obj = elem as? JsonObject ?: continue
                    if (obj["type"]?.jsonPrimitive?.content?.removePrefix("minecraft:") != "paletted_permutations") continue
                    val paletteKey = obj["palette_key"]?.jsonPrimitive?.content?.let(::normalizeKey) ?: continue
                    val separator = obj["separator"]?.jsonPrimitive?.content ?: "_"
                    val baseTextures = obj["textures"] as? JsonArray ?: continue
                    val permutations = obj["permutations"] as? JsonObject ?: continue
                    for (texElem in baseTextures) {
                        val texId = (texElem as? JsonPrimitive)?.content?.let(::normalizeKey) ?: continue
                        for ([suffix, permElem] in permutations) {
                            if (result.size >= MAX_PALETTED_TEXTURES) return result
                            val permId = (permElem as? JsonPrimitive)?.content?.let(::normalizeKey) ?: continue
                            result.putIfAbsent("$texId$separator$suffix", PalettedSpec(texId, paletteKey, permId))
                        }
                    }
                }
            }
        }
        return result
    }

    private fun resolvePaletteImage(paletteId: String): BufferedImage? {
        val [ns, rawPath] = splitKey(paletteId)
        val path = rawPath.removeSuffix(".png")
        // Minecraft 26.3+ stores palettes under textures/palettes/; 1.20-26.2 stores them directly under textures/.
        return image("assets/$ns/textures/palettes/$path.png") ?: image("assets/$ns/textures/$path.png")
    }

    private fun synthesizePalettedTexture(spec: PalettedSpec): BufferedImage? {
        val [baseNs, baseRawPath] = splitKey(spec.baseTexture)
        val base = image("assets/$baseNs/textures/${baseRawPath.removeSuffix(".png")}.png") ?: return null
        val keyImg = resolvePaletteImage(spec.paletteKey) ?: return null
        val permImg = resolvePaletteImage(spec.permutationPalette) ?: return null
        val keyPixels = palettePixels(keyImg)
        val permPixels = palettePixels(permImg)
        if (keyPixels.isEmpty() || keyPixels.size != permPixels.size) return null

        val mapping = HashMap<Int, Int>(keyPixels.size * 2)
        for (i in keyPixels.indices) {
            val keyArgb = keyPixels[i]
            if (((keyArgb ushr 24) and 0xFF) != 0) mapping[keyArgb or OPAQUE_ALPHA] = permPixels[i]
        }
        val out = BufferedImage(base.width, base.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until base.height) {
            for (x in 0 until base.width) {
                val argb = base.getRGB(x, y)
                val alpha = (argb ushr 24) and 0xFF
                if (alpha == 0) continue
                val opaqueKey = argb or OPAQUE_ALPHA
                val mapped = mapping[opaqueKey] ?: opaqueKey
                val mappedAlpha = (mapped ushr 24) and 0xFF
                val outAlpha = (alpha * mappedAlpha) / 255
                out.setRGB(x, y, (outAlpha shl 24) or (mapped and 0xFFFFFF))
            }
        }
        return out
    }

    private fun palettePixels(img: BufferedImage): IntArray {
        val out = IntArray(img.width * img.height)
        var i = 0
        for (y in 0 until img.height) for (x in 0 until img.width) out[i++] = img.getRGB(x, y)
        return out
    }

    /** Resolves a font bitmap texture id (`minecraft:font/ascii.png` or `font/ascii.png`) to its PNG. */
    fun fontImage(fileId: String): BufferedImage? {
        val [ns, rawPath] = splitKey(fileId)
        val path = if (rawPath.endsWith(".png")) rawPath else "$rawPath.png"
        return image("assets/$ns/textures/$path")
    }

    /** Loads all `space` and `bitmap` glyphs for [fontKey], expanding `reference` providers across loaded sources. */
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
                            val adv = (value as? JsonPrimitive)?.doubleOrNull?.roundToInt() ?: continue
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
     * Resolves all model entries for [item] from 1.21.4+/26.x `assets/<ns>/items/<path>.json` (evaluating `select`,
     * `condition`, `range_dispatch`, `composite`, `special`, and `tints`), or falls back to legacy
     * `assets/<ns>/models/item/<path>.json` `overrides` and direct model lookup.
     */
    fun resolveItemModels(item: ItemSnapshot): List<SelectedModel> {
        val [ns, path] = splitKey(item.itemModelKey)
        val itemDef = json("assets/$ns/items/$path.json")
        if (itemDef != null) {
            val selected = mutableListOf<SelectedModel>()
            walkItemDefinition(itemDef["model"] ?: itemDef, item, selected, depth = 0)
            if (selected.isNotEmpty()) return selected
        }
        // Fallback: legacy models/item/<path>.json with `overrides`, or direct model path (e.g. `nexo:item/foo`).
        val defaultTints = if (item.tintColor != null) [item.tintColor] else []
        val directCandidate = if ('/' in path && json("assets/$ns/models/$path.json") != null) "$ns:$path" else "$ns:item/$path"
        val [mNs, mPath] = splitKey(directCandidate)
        val modelJson = json("assets/$mNs/models/$mPath.json")
        val legacyOverride = modelJson?.let { matchLegacyOverrides(it, item) }
        val chosen = legacyOverride ?: directCandidate
        return [SelectedModel(chosen, defaultTints)]
    }

    /**
     * Loads and folds a Minecraft model and its parent chain (`textures`, `elements`, `display.gui`, `gui_light`,
     * `builtin/generated`). Cached per asset reload.
     */
    fun loadBakedModel(modelKey: String): BakedModel? = loadBakedModelInternal(modelKey, depth = 0)

    private fun loadBakedModelInternal(modelKey: String, depth: Int): BakedModel? {
        if (depth > 16) return null
        val [ns, path] = splitKey(modelKey)
        if (ns == "minecraft" && path == "builtin/generated") return BakedModel(builtin = "generated")
        if (ns == "minecraft" && (path == "builtin/entity" || path == "builtin/missing")) return BakedModel(builtin = "entity")
        val canonical = "$ns:$path"
        if (modelCache.containsKey(canonical)) return modelCache[canonical]
        val obj = json("assets/$ns/models/$path.json")
        if (obj == null) {
            modelCache[canonical] = null
            return null
        }
        val parentKey = obj["parent"]?.jsonPrimitive?.content
        val parent = if (parentKey != null) loadBakedModelInternal(parentKey, depth + 1) ?: BakedModel() else BakedModel()

        val mergedTextures = LinkedHashMap<String, TextureRef>(parent.textures)
        (obj["textures"] as? JsonObject)?.forEach { [k, v] ->
            parseTextureRef(v)?.let { mergedTextures[k] = it }
        }
        val elements = (obj["elements"] as? JsonArray) ?: parent.elements
        val guiDisplay = ((obj["display"] as? JsonObject)?.get("gui") as? JsonObject) ?: parent.guiDisplay
        val guiLight = obj["gui_light"]?.jsonPrimitive?.content ?: parent.guiLight
        val builtin = parent.builtin

        val built = BakedModel(
            textures = mergedTextures,
            elements = elements,
            guiDisplay = guiDisplay,
            guiLight = guiLight,
            builtin = builtin,
        )
        modelCache[canonical] = built
        return built
    }

    /**
     * Legacy helper resolving a single simplified [ResolvedModel] (`Flat` or `Cube`) for callers and tests.
     */
    fun resolveItemModel(itemModelKey: String, customModelData: Double? = null): ResolvedModel? {
        val synthetic = ItemSnapshot(
            materialKey = itemModelKey,
            itemModelKey = itemModelKey,
            customModelData = customModelData,
            amount = 1,
            displayName = Component.empty(),
            tooltipLines = [],
            hideTooltip = false,
            accentColor = Color.WHITE,
            tintColor = null,
            enchanted = false,
            damage = 0,
            maxDamage = 0,
        )
        val first = resolveItemModels(synthetic).firstOrNull() ?: return null
        return resolveModelChain(first.modelKey)
    }

    private fun walkItemDefinition(node: JsonElement?, item: ItemSnapshot, out: MutableList<SelectedModel>, depth: Int) {
        if (depth > 32 || out.size >= MAX_ITEM_MODELS || node !is JsonObject) return
        when (node["type"]?.jsonPrimitive?.content?.removePrefix("minecraft:") ?: "model") {
            "model" -> {
                val model = node["model"]?.jsonPrimitive?.content ?: return
                val tints = (node["tints"] as? JsonArray)?.map { resolveTint(it, item) }.orEmpty()
                out.add(SelectedModel(model, tints, node["transformation"] as? JsonObject))
            }
            "composite" -> (node["models"] as? JsonArray)?.forEach { walkItemDefinition(it, item, out, depth + 1) }
            "condition" -> walkItemDefinition(if (evalCondition(node, item)) node["on_true"] else node["on_false"], item, out, depth + 1)
            "select" -> walkItemDefinition(evalSelect(node, item), item, out, depth + 1)
            "range_dispatch" -> walkItemDefinition(evalRange(node, item), item, out, depth + 1)
            "special" -> {
                val base = node["base"]?.jsonPrimitive?.content ?: return
                out.add(SelectedModel(base, []))
            }
            else -> {
                val model = node["model"]?.jsonPrimitive?.content
                if (model != null) out.add(SelectedModel(model, []))
                else walkItemDefinition(node["fallback"], item, out, depth + 1)
            }
        }
    }

    private fun evalCondition(node: JsonObject, item: ItemSnapshot): Boolean {
        return when (node["property"]?.jsonPrimitive?.content?.removePrefix("minecraft:")) {
            "custom_model_data" -> {
                val index = node["index"]?.jsonPrimitive?.intOrNull ?: 0
                item.customModelDataFull.flags.getOrNull(index) == true
            }
            "damaged" -> item.maxDamage > 0 && item.damage > 0
            "broken" -> item.maxDamage > 0 && item.damage >= item.maxDamage - 1
            "has_component" -> {
                val wanted = node["component"]?.jsonPrimitive?.content?.removePrefix("minecraft:") ?: return false
                item.componentKeys.any { it.removePrefix("minecraft:") == wanted }
            }
            else -> false
        }
    }

    private fun evalSelect(node: JsonObject, item: ItemSnapshot): JsonElement? {
        val value: String? = when (node["property"]?.jsonPrimitive?.content?.removePrefix("minecraft:")) {
            "display_context" -> "gui"
            "custom_model_data" -> {
                val index = node["index"]?.jsonPrimitive?.intOrNull ?: 0
                item.customModelDataFull.strings.getOrNull(index)
            }
            "main_hand" -> "right"
            "trim_material" -> item.trimMaterial
            else -> null
        }
        if (value != null) {
            val bareVal = value.removePrefix("minecraft:")
            val cases = node["cases"] as? JsonArray
            if (cases != null) {
                for (entry in cases) {
                    val obj = entry as? JsonObject ?: continue
                    val whenElem = obj["when"] ?: continue
                    val matches = when (whenElem) {
                        is JsonArray -> whenElem.any { (it as? JsonPrimitive)?.content?.removePrefix("minecraft:") == bareVal }
                        is JsonPrimitive -> whenElem.content.removePrefix("minecraft:") == bareVal
                        else -> false
                    }
                    if (matches) return obj["model"]
                }
            }
        }
        return node["fallback"]
    }

    private fun evalRange(node: JsonObject, item: ItemSnapshot): JsonElement? {
        val value = evalRangeValue(node, item)
        if (value != null) {
            val entries = node["entries"] as? JsonArray
            var bestThreshold = Double.NEGATIVE_INFINITY
            var bestModel: JsonElement? = null
            entries?.forEach { entry ->
                val eObj = entry as? JsonObject ?: return@forEach
                val threshold = eObj["threshold"]?.jsonPrimitive?.doubleOrNull ?: return@forEach
                if (value >= threshold && threshold >= bestThreshold) {
                    bestThreshold = threshold
                    bestModel = eObj["model"]
                }
            }
            if (bestModel != null) return bestModel
        }
        return node["fallback"]
    }

    private fun evalRangeValue(node: JsonObject, item: ItemSnapshot): Double? {
        val scale = node["scale"]?.jsonPrimitive?.doubleOrNull ?: 1.0
        return when (node["property"]?.jsonPrimitive?.content?.removePrefix("minecraft:")) {
            "custom_model_data" -> {
                val index = node["index"]?.jsonPrimitive?.intOrNull ?: 0
                val raw = item.customModelDataFull.floats.getOrNull(index) ?: return null
                raw * scale
            }
            "damage" -> {
                val normalize = node["normalize"]?.jsonPrimitive?.booleanOrNull ?: true
                val base = if (normalize) {
                    if (item.maxDamage > 0) item.damage.toDouble() / item.maxDamage.toDouble() else 0.0
                } else {
                    item.damage.toDouble()
                }
                base * scale
            }
            "count" -> {
                val normalize = node["normalize"]?.jsonPrimitive?.booleanOrNull ?: true
                val max = item.maxStackSize.coerceAtLeast(1)
                val base = if (normalize) item.amount.toDouble() / max.toDouble() else item.amount.toDouble()
                base * scale
            }
            "cooldown", "use_duration", "time", "compass", "crossbow/pull", "bundle/fullness", "use_cycle" -> 0.0
            else -> null
        }
    }

    private fun resolveTint(elem: JsonElement, item: ItemSnapshot): Color? {
        val obj = elem as? JsonObject ?: return null
        val fallback = parseTintColor(obj["default"])
        return when (obj["type"]?.jsonPrimitive?.content?.removePrefix("minecraft:")) {
            "constant" -> parseTintColor(obj["value"]) ?: Color.WHITE
            "dye" -> item.dyedColor ?: fallback
            "potion" -> item.potionColor ?: fallback
            "firework" -> item.fireworkColor ?: fallback
            "custom_model_data" -> {
                val index = obj["index"]?.jsonPrimitive?.intOrNull ?: 0
                item.customModelDataFull.colors.getOrNull(index) ?: fallback
            }
            "grass" -> fallback ?: Color(0x91BD59)
            "foliage" -> fallback ?: Color(0x77AB2F)
            else -> fallback
        }
    }

    private fun parseTintColor(elem: JsonElement?): Color? = when (elem) {
        is JsonPrimitive -> elem.intOrNull?.let { Color(it and 0xFFFFFF) }
        is JsonArray -> if (elem.size >= 3) {
            val r = ((elem[0].jsonPrimitive.doubleOrNull ?: 1.0) * 255.0).roundToInt().coerceIn(0, 255)
            val g = ((elem[1].jsonPrimitive.doubleOrNull ?: 1.0) * 255.0).roundToInt().coerceIn(0, 255)
            val b = ((elem[2].jsonPrimitive.doubleOrNull ?: 1.0) * 255.0).roundToInt().coerceIn(0, 255)
            Color(r, g, b)
        } else null
        else -> null
    }

    private fun matchLegacyOverrides(modelJson: JsonObject, item: ItemSnapshot): String? {
        val overrides = modelJson["overrides"] as? JsonArray ?: return null
        if (overrides.isEmpty()) return null
        val cmd = item.customModelDataFull.floats.firstOrNull() ?: 0.0
        val damageRatio = if (item.maxDamage > 0) item.damage.toDouble() / item.maxDamage.toDouble() else 0.0
        val values = mapOf(
            "custom_model_data" to cmd,
            "damaged"           to if (item.maxDamage > 0 && item.damage > 0) 1.0 else 0.0,
            "damage"            to damageRatio,
            "pull"       to 0.0,
            "pulling"    to 0.0,
            "blocking"   to 0.0,
            "cast"       to 0.0,
            "charged"    to 0.0,
            "firework"   to 0.0,
            "lefthanded" to 0.0,
            "time"       to 0.0,
            "angle"      to 0.0,
            "trim_type"  to (item.trimMaterial?.let { LEGACY_TRIMS[it.removePrefix("minecraft:").lowercase()] } ?: 0.0),
        )
        var matched: String? = null
        for (entry in overrides) {
            val obj = entry as? JsonObject ?: continue
            val pred = obj["predicate"] as? JsonObject ?: continue
            val model = obj["model"]?.jsonPrimitive?.content ?: continue
            var ok = true
            for ([rawKey, threshElem] in pred) {
                val threshold = (threshElem as? JsonPrimitive)?.doubleOrNull ?: continue
                val actual = values[rawKey.removePrefix("minecraft:")]
                if (actual == null || actual < threshold) {
                    ok = false
                    break
                }
            }
            if (ok) matched = model
        }
        return matched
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
                val tex = parseTextureRef(v)?.value
                if (k !in textures && tex != null) textures[k] = tex
            }
            val parent = obj["parent"]?.jsonPrimitive?.content
            if (parent != null && (parent.removePrefix("minecraft:").startsWith("block/"))) {
                isBlock = true
            }
            current = parent
        }
        if (textures.isEmpty()) return null
        val resolved = LinkedHashMap<String, String>()
        for ([k, v] in textures) {
            var value = v
            var hops = 0
            while (value.startsWith("#") && hops++ < 8) value = textures[value.substring(1)] ?: break
            if (!value.startsWith("#")) resolved[k] = value
        }
        val layers = (0..4).mapNotNull { resolved["layer$it"] }
        if (layers.isNotEmpty()) return ResolvedModel.Flat(layers)
        if (isBlock) {
            val top = resolved["top"] ?: resolved["up"] ?: resolved["end"] ?: resolved["all"] ?: resolved["particle"]
            val left = resolved["front"] ?: resolved["north"] ?: resolved["side"] ?: resolved["all"] ?: top
            val right = resolved["side"] ?: resolved["east"] ?: resolved["south"] ?: left ?: top
            if (top != null && left != null && right != null) return ResolvedModel.Cube(top, left, right)
        }
        val fallback = resolved["particle"] ?: resolved.values.firstOrNull() ?: return null
        return ResolvedModel.Flat([fallback])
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
                val digest = MessageDigest.getInstance("SHA-1")
                Files.newInputStream(tmp).use { input ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read < 0) break
                        digest.update(buf, 0, read)
                    }
                }
                val actualSha1 = digest.digest().joinToString("") { "%02x".format(it) }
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
            sources.forEach { try { it.close() } catch (_: Throwable) {} }
            sources.clear()
            imageCache.clear()
            jsonCache.clear()
            modelCache.clear()
            palettedTextures = emptyMap()
            fontCache = null
        }
    }

    /** One selected model entry from `assets/<ns>/items/<path>.json` (or legacy `overrides`). */
    data class SelectedModel(
        val modelKey: String,
        val tints: List<Color?>,
        val transformation: JsonObject? = null,
    )

    /** A texture value inside a model's `textures` map (plain string or 1.21.4+ `{ sprite, force_translucent }`). */
    data class TextureRef(val value: String, val forceTranslucent: Boolean = false)

    /** A model with its full parent chain folded in (`textures`, `elements`, `display.gui`, `gui_light`, `builtin`). */
    data class BakedModel(
        val textures: Map<String, TextureRef> = emptyMap(),
        val elements: JsonArray? = null,
        val guiDisplay: JsonObject? = null,
        val guiLight: String? = null,
        val builtin: String? = null,
    ) {
        fun resolveTexture(reference: String): TextureRef? {
            var current: TextureRef? = TextureRef(reference)
            var hops = 0
            while (current != null && current.value.startsWith("#") && hops++ < 12) {
                current = textures[current.value.substring(1)]
            }
            return current?.takeUnless { it.value.startsWith("#") }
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
        private const val DEFAULT_VERSION = "26.4.1"
        private const val VERSION_MANIFEST_URL = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
        private const val MAX_IMAGE_CACHE = 512
        private const val MAX_JSON_CACHE = 1024
        internal const val MAX_PACK_ENTRY_BYTES = 16L * 1024 * 1024
        internal const val MAX_IMAGE_DIMENSION = 4096
        internal const val MAX_IMAGE_PIXELS = 16_777_216L
        internal const val MAX_ITEM_MODELS = 64
        private const val MAX_PALETTED_TEXTURES = 2048
        private const val OPAQUE_ALPHA = 0xFF shl 24
        private val PALETTED_ATLASES: List<String> = ["assets/minecraft/atlases/items.json", "assets/minecraft/atlases/blocks.json"]
        private val JSON = Json { ignoreUnknownKeys = true }
        private val FORMAT_ARG = Regex("%%|%(\\d+)\\\$s|%s")
        private val TRAILING_COMMA = Regex(",(\\s*[\\]}])")
        private val VERSION_PATTERN = Regex("(\\d+)\\.(\\d+)(?:\\.(\\d+))?")
        private val LEGACY_TRIMS = mapOf(
            "quartz"    to 0.1,
            "iron"      to 0.2,
            "netherite" to 0.3,
            "redstone"  to 0.4,
            "copper"    to 0.5,
            "gold"      to 0.6,
            "emerald"   to 0.7,
            "diamond"   to 0.8,
            "lapis"     to 0.9,
            "amethyst"  to 1.0,
        )

        fun splitKey(key: String): Pair<String, String> {
            val colon = key.indexOf(':')
            return if (colon < 0) "minecraft" to key else key.substring(0, colon) to key.substring(colon + 1)
        }

        fun normalizeKey(key: String): String {
            val [ns, path] = splitKey(key)
            return "$ns:$path"
        }

        internal fun packFormatForVersion(mcVersion: String): Int {
            val match = VERSION_PATTERN.find(mcVersion) ?: return 104
            val major = match.groupValues[1].toIntOrNull() ?: return 104
            val minor = match.groupValues[2].toIntOrNull() ?: 0
            val patch = match.groupValues[3].toIntOrNull() ?: 0
            return when {
                major > 26 || (major == 26 && minor >= 4) -> 104
                major == 26 && minor == 3 -> 97
                major == 26 && minor == 2 -> 90
                major == 26 -> 84
                major == 1 && minor == 21 && patch >= 11 -> 75
                major == 1 && minor == 21 && patch >= 9 -> 69
                major == 1 && minor == 21 && patch >= 6 -> 63
                major == 1 && minor == 21 && patch == 5 -> 55
                major == 1 && minor == 21 && patch == 4 -> 46
                major == 1 && minor == 21 && patch >= 2 -> 42
                major == 1 && minor == 21 -> 34
                major == 1 && minor == 20 && patch >= 5 -> 32
                major == 1 && minor == 20 && patch >= 2 -> 18
                else -> 15
            }
        }

        internal fun parseActiveOverlays(mcmetaBytes: ByteArray?, packFormat: Int): List<String> {
            if (mcmetaBytes == null) return []
            val root = parseJsonObject(mcmetaBytes) ?: return []
            val entries = (root["overlays"] as? JsonObject)?.get("entries") as? JsonArray ?: return []
            val active = mutableListOf<String>()
            for (elem in entries) {
                val obj = elem as? JsonObject ?: continue
                val dir = obj["directory"]?.jsonPrimitive?.content?.trim('/')?.takeIf { it.isNotEmpty() } ?: continue
                if (matchesFormatRange(obj, packFormat)) active.add(dir)
            }
            return active.asReversed()
        }

        private fun matchesFormatRange(spec: JsonObject, packFormat: Int): Boolean {
            val hasMinMax = "min_format" in spec || "max_format" in spec
            if (hasMinMax) {
                val min = parseFormatBound(spec["min_format"]) ?: Double.NEGATIVE_INFINITY
                val max = parseFormatBound(spec["max_format"]) ?: Double.POSITIVE_INFINITY
                return packFormat >= min && packFormat <= max
            }
            val f = spec["formats"] ?: spec["supported_formats"] ?: return false
            return when (f) {
                is JsonPrimitive -> f.doubleOrNull?.let { packFormat.toDouble() == it } == true
                is JsonArray -> if (f.size >= 2) {
                    val min = (f[0] as? JsonPrimitive)?.doubleOrNull ?: return false
                    val max = (f[1] as? JsonPrimitive)?.doubleOrNull ?: return false
                    packFormat >= min && packFormat <= max
                } else false
                is JsonObject -> {
                    val min = (f["min_inclusive"] as? JsonPrimitive)?.doubleOrNull ?: Double.NEGATIVE_INFINITY
                    val max = (f["max_inclusive"] as? JsonPrimitive)?.doubleOrNull ?: Double.POSITIVE_INFINITY
                    packFormat >= min && packFormat <= max
                }
            }
        }

        private fun parseFormatBound(elem: JsonElement?): Double? = when (elem) {
            is JsonPrimitive -> elem.doubleOrNull
            is JsonArray -> {
                val major = (elem.getOrNull(0) as? JsonPrimitive)?.doubleOrNull ?: return null
                val minor = (elem.getOrNull(1) as? JsonPrimitive)?.doubleOrNull ?: 0.0
                major + minor / 1000.0
            }
            else -> null
        }

        private fun parseTextureRef(elem: JsonElement): TextureRef? = when (elem) {
            is JsonPrimitive -> TextureRef(elem.content)
            is JsonObject -> {
                val sprite = elem["sprite"]?.jsonPrimitive?.content ?: return null
                val translucent = elem["force_translucent"]?.jsonPrimitive?.booleanOrNull == true
                TextureRef(sprite, translucent)
            }
            else -> null
        }

        internal fun parseJsonObject(raw: ByteArray): JsonObject? {
            val text = String(raw, Charsets.UTF_8)
            return runCatching { JSON.parseToJsonElement(text).jsonObject }.getOrElse {
                val repaired = TRAILING_COMMA.replace(text, "$1")
                if (repaired == text) null else runCatching { JSON.parseToJsonElement(repaired).jsonObject }.getOrNull()
            }
        }
    }
}
