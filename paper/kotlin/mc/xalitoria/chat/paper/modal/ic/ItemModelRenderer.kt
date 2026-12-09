package mc.xalitoria.chat.paper.modal.ic

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import mc.xalitoria.chat.paper.modal.ic.ItemDetails.ItemSnapshot
import mc.xalitoria.chat.paper.modal.ic.MinecraftAssets.BakedModel
import java.awt.Color
import java.awt.image.BufferedImage
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Software 3D + 2D Minecraft GUI item model rasterizer (pure Kotlin, zero native/GPU dependencies).
 *
 * Bakes `elements` (Blockbench/Nexo 3D weapons, tools, hats, furniture, and vanilla 3D blocks) as well as flat
 * `layerN` sprites and `composite` multi-model items using Minecraft's exact `display.gui` transform, two-light GUI
 * shading (`ITEMS_3D` for `gui_light: "side"` and `ITEMS_FLAT` for `gui_light: "front"`), per-`tintindex` tinting,
 * and Z-buffered triangle rasterization.
 */
internal object ItemModelRenderer {
    // Exact Minecraft 26.3 Lighting.java vectors converted from GUI Y-down space to Y-up space.
    private val SIDE_LIGHT_0 = doubleArrayOf(-0.9334393, 0.2626947, -0.2443002)
    private val SIDE_LIGHT_1 = doubleArrayOf(-0.1035714, 0.9766068, 0.1884464)
    private val FLAT_LIGHT_0 = doubleArrayOf(-0.2225190, 0.1714986, 0.9597258)
    private val FLAT_LIGHT_1 = doubleArrayOf(-0.2150121, 0.9718253, 0.0965678)
    private const val AMBIENT = 0.4
    private const val DIFFUSE = 0.6

    private val DIRECTIONS: Map<String, DoubleArray> = mapOf(
        "down" to doubleArrayOf(0.0, -1.0, 0.0),
        "up" to doubleArrayOf(0.0, 1.0, 0.0),
        "north" to doubleArrayOf(0.0, 0.0, -1.0),
        "south" to doubleArrayOf(0.0, 0.0, 1.0),
        "west" to doubleArrayOf(-1.0, 0.0, 0.0),
        "east" to doubleArrayOf(1.0, 0.0, 0.0),
    )

    private val CORNERS: Map<String, Array<IntArray>> = mapOf(
        "down" to arrayOf(intArrayOf(0, 0, 1), intArrayOf(0, 0, 0), intArrayOf(1, 0, 0), intArrayOf(1, 0, 1)),
        "up" to arrayOf(intArrayOf(0, 1, 0), intArrayOf(0, 1, 1), intArrayOf(1, 1, 1), intArrayOf(1, 1, 0)),
        "north" to arrayOf(intArrayOf(1, 1, 0), intArrayOf(1, 0, 0), intArrayOf(0, 0, 0), intArrayOf(0, 1, 0)),
        "south" to arrayOf(intArrayOf(0, 1, 1), intArrayOf(0, 0, 1), intArrayOf(1, 0, 1), intArrayOf(1, 1, 1)),
        "west" to arrayOf(intArrayOf(0, 1, 0), intArrayOf(0, 0, 0), intArrayOf(0, 0, 1), intArrayOf(0, 1, 1)),
        "east" to arrayOf(intArrayOf(1, 1, 1), intArrayOf(1, 0, 1), intArrayOf(1, 0, 0), intArrayOf(1, 1, 0)),
    )

    private class Quad(
        val positions: Array<DoubleArray>,
        val uvs: Array<DoubleArray>,
        val normal: DoubleArray,
        val direction: String,
        val texture: String?,
        val translucent: Boolean,
        val tintIndex: Int,
        val shade: Boolean = true,
    )

    private class RenderLayer(
        val quads: List<Quad>,
        val display: JsonObject?,
        val guiLight: String?,
        val tints: List<Color?>,
        val is3d: Boolean,
    )

    private class Vertex(
        val x: Double,
        val y: Double,
        val z: Double,
        val u: Double,
        val v: Double,
    )

    private class PreparedQuad(
        val vertices: Array<Vertex>,
        val tex: BufferedImage?,
        val tint: Color?,
        val lit: Double,
        val translucent: Boolean,
    )

    /**
     * Renders [item] into a [size]x[size] transparent [BufferedImage], or returns null when no model or texture
     * could be resolved from [assets] (so the caller can fall back to direct texture or missing-icon rendering).
     */
    fun render(
        assets: MinecraftAssets,
        item: ItemSnapshot,
        size: Int,
        postProcess: ((BufferedImage) -> Unit)? = null,
    ): BufferedImage? {
        val selected = assets.resolveItemModels(item)
        if (selected.isEmpty()) return null

        val layers = mutableListOf<RenderLayer>()
        var hasAnyTexture = false
        for (entry in selected) {
            val baked = assets.loadBakedModel(entry.modelKey) ?: continue
            val isElements = baked.elements != null && baked.elements.isNotEmpty()
            val quads = when {
                isElements -> bakeElements(baked)
                hasFlatLayers(baked) -> bakeLayers(baked)
                else -> continue
            }
            if (quads.isEmpty()) continue
            val transformed = if (entry.transformation != null) transformQuads(quads, entry.transformation) else quads
            if (transformed.any { q -> q.texture != null && assets.texture(q.texture) != null }) {
                hasAnyTexture = true
            }
            val effectiveLight = baked.guiLight ?: if (isElements) "side" else "front"
            layers.add(RenderLayer(transformed, baked.guiDisplay, effectiveLight, entry.tints, is3d = isElements))
        }
        if (layers.isEmpty() || !hasAnyTexture) return null

        val oversample = if (size <= 64) 2 else 1
        val workSize = size * oversample
        val scale = workSize.toDouble() / 16.0

        val texCache = HashMap<String, BufferedImage?>()
        fun loadTex(id: String): BufferedImage? = texCache.getOrPut(id) {
            assets.texture(id)?.let(::cropSquareFrame)
        }

        val prepared = mutableListOf<PreparedQuad>()
        for (layer in layers) {
            val [matrix, dispScale, translation] = parseDisplayTransform(layer.display)
            val flat = layer.guiLight == "front"
            for (quad in layer.quads) {
                val normal = apply(matrix, quad.normal)
                if (normal[2] <= 1e-6) continue
                val lit = if (!quad.shade) {
                    1.0
                } else {
                    val litNormal = apply(matrix, DIRECTIONS[quad.direction] ?: quad.normal)
                    if (flat) mixLight(litNormal, FLAT_LIGHT_0, FLAT_LIGHT_1)
                    else mixLight(litNormal, SIDE_LIGHT_0, SIDE_LIGHT_1)
                }
                val tex = quad.texture?.let(::loadTex)
                val tint = if (quad.tintIndex >= 0) layer.tints.getOrNull(quad.tintIndex) else null
                val verts = Array(4) { i ->
                    val p = quad.positions[i]
                    val centred = doubleArrayOf(
                        (p[0] / 16.0 - 0.5) * dispScale[0],
                        (p[1] / 16.0 - 0.5) * dispScale[1],
                        (p[2] / 16.0 - 0.5) * dispScale[2],
                    )
                    val turned = apply(matrix, centred)
                    val tx = turned[0] + translation[0]
                    val ty = turned[1] + translation[1]
                    val tz = turned[2] + translation[2]
                    Vertex(
                        x = (8.0 + 16.0 * tx) * scale,
                        y = (8.0 - 16.0 * ty) * scale,
                        z = 16.0 * tz,
                        u = quad.uvs[i][0],
                        v = quad.uvs[i][1],
                    )
                }
                prepared.add(PreparedQuad(verts, tex, tint, lit, translucent = !layer.is3d || quad.translucent))
            }
        }
        if (prepared.isEmpty()) return null

        val pixels = FloatArray(workSize * workSize * 4)
        val depth = FloatArray(workSize * workSize) { Float.NEGATIVE_INFINITY }

        for (pq in prepared) {
            fillTriangle(pixels, depth, workSize, pq.vertices[0], pq.vertices[1], pq.vertices[2], pq.tex, pq.tint, pq.lit, pq.translucent)
            fillTriangle(pixels, depth, workSize, pq.vertices[0], pq.vertices[2], pq.vertices[3], pq.tex, pq.tint, pq.lit, pq.translucent)
        }

        val img = toBufferedImage(pixels, workSize, size, oversample)
        postProcess?.invoke(img)
        return img
    }

    private fun hasFlatLayers(model: BakedModel): Boolean =
        model.builtin == "generated" || model.textures.containsKey("layer0")

    private fun bakeLayers(model: BakedModel): List<Quad> {
        val quads = mutableListOf<Quad>()
        var layer = 0
        while (model.textures.containsKey("layer$layer")) {
            val resolved = model.resolveTexture("#layer$layer")
            val positions = CORNERS["south"]!!.map { c ->
                doubleArrayOf(if (c[0] != 0) 16.0 else 0.0, if (c[1] != 0) 16.0 else 0.0, 8.5)
            }.toTypedArray()
            val uvs = arrayOf(
                doubleArrayOf(0.0, 0.0),
                doubleArrayOf(0.0, 1.0),
                doubleArrayOf(1.0, 1.0),
                doubleArrayOf(1.0, 0.0),
            )
            quads.add(
                Quad(
                    positions = positions,
                    uvs = uvs,
                    normal = doubleArrayOf(0.0, 0.0, 1.0),
                    direction = "south",
                    texture = resolved?.value,
                    translucent = true,
                    tintIndex = layer,
                )
            )
            layer++
        }
        return quads
    }

    private fun bakeElements(model: BakedModel): List<Quad> {
        val elements = model.elements ?: return []
        val quads = mutableListOf<Quad>()
        for (elem in elements) {
            val obj = elem as? JsonObject ?: continue
            val from = vec3(obj["from"], 0.0)
            val to = vec3(obj["to"], 16.0)
            val shade = obj["shade"]?.jsonPrimitive?.booleanOrNull ?: true
            val rotObj = obj["rotation"] as? JsonObject
            val faces = obj["faces"] as? JsonObject ?: continue

            for ([faceName, faceElem] in faces) {
                val baseNormal = DIRECTIONS[faceName] ?: continue
                val corners = CORNERS[faceName] ?: continue
                val face = faceElem as? JsonObject ?: continue
                val uv = (face["uv"] as? JsonArray)?.let { arr ->
                    if (arr.size >= 4) doubleArrayOf(
                        arr[0].jsonPrimitive.doubleOrNull ?: 0.0,
                        arr[1].jsonPrimitive.doubleOrNull ?: 0.0,
                        arr[2].jsonPrimitive.doubleOrNull ?: 16.0,
                        arr[3].jsonPrimitive.doubleOrNull ?: 16.0,
                    ) else null
                } ?: defaultUv(from, to, faceName)

                val turn = ((face["rotation"]?.jsonPrimitive?.intOrNull ?: 0) / 90) % 4
                val uvs = Array(4) { i ->
                    val shifted = (i + turn + 4) % 4
                    val u = if (shifted == 0 || shifted == 1) uv[0] else uv[2]
                    val v = if (shifted == 0 || shifted == 3) uv[1] else uv[3]
                    doubleArrayOf(u / 16.0, v / 16.0)
                }

                var positions = Array(4) { i ->
                    val c = corners[i]
                    doubleArrayOf(
                        if (c[0] != 0) to[0] else from[0],
                        if (c[1] != 0) to[1] else from[1],
                        if (c[2] != 0) to[2] else from[2],
                    )
                }
                var normal = baseNormal
                if (rotObj != null) {
                    val angleDeg = rotObj["angle"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                    if (angleDeg != 0.0) {
                        val axis = rotObj["axis"]?.jsonPrimitive?.content ?: "y"
                        val origin = vec3(rotObj["origin"], 8.0)
                        val rescale = rotObj["rescale"]?.jsonPrimitive?.booleanOrNull == true
                        val rad = Math.toRadians(angleDeg)
                        val mat = axisMatrix(axis, rad)
                        val factor = if (rescale) 1.0 / cos(rad) else 1.0
                        val rScale = when (axis) {
                            "x" -> doubleArrayOf(1.0, factor, factor)
                            "y" -> doubleArrayOf(factor, 1.0, factor)
                            else -> doubleArrayOf(factor, factor, 1.0)
                        }
                        positions = Array(4) { i ->
                            val p = positions[i]
                            val local = doubleArrayOf(
                                (p[0] - origin[0]) * rScale[0],
                                (p[1] - origin[1]) * rScale[1],
                                (p[2] - origin[2]) * rScale[2],
                            )
                            val turned = apply(mat, local)
                            doubleArrayOf(turned[0] + origin[0], turned[1] + origin[1], turned[2] + origin[2])
                        }
                        normal = apply(mat, normal)
                    }
                }

                val texRef = face["texture"]?.jsonPrimitive?.content?.let { model.resolveTexture(it) }
                val tintIndex = face["tintindex"]?.jsonPrimitive?.intOrNull ?: -1
                quads.add(
                    Quad(
                        positions = positions,
                        uvs = uvs,
                        normal = normal,
                        direction = nearestDirection(normal),
                        texture = texRef?.value,
                        translucent = texRef?.forceTranslucent == true,
                        tintIndex = tintIndex,
                        shade = shade,
                    )
                )
            }
        }
        return quads
    }

    private fun transformQuads(quads: List<Quad>, t: JsonObject): List<Quad> {
        val left = quaternionMatrix(vec4(t["left_rotation"]))
        val right = quaternionMatrix(vec4(t["right_rotation"]))
        val scale = vec3(t["scale"], 1.0)
        val move = vec3(t["translation"], 0.0).let { doubleArrayOf(it[0] * 16.0, it[1] * 16.0, it[2] * 16.0) }
        return quads.map { q ->
            val newPos = Array(4) { i ->
                val r = apply(right, q.positions[i])
                val s = doubleArrayOf(r[0] * scale[0], r[1] * scale[1], r[2] * scale[2])
                val l = apply(left, s)
                doubleArrayOf(l[0] + move[0], l[1] + move[1], l[2] + move[2])
            }
            val newNormal = apply(left, apply(right, q.normal))
            Quad(newPos, q.uvs, newNormal, nearestDirection(newNormal), q.texture, q.translucent, q.tintIndex, q.shade)
        }
    }

    private fun fillTriangle(
        out: FloatArray,
        depth: FloatArray,
        size: Int,
        a: Vertex,
        b: Vertex,
        c: Vertex,
        tex: BufferedImage?,
        tint: Color?,
        lit: Double,
        translucent: Boolean,
    ) {
        val area = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)
        if (abs(area) < 1e-9) return
        val minX = max(0, floor(min(a.x, min(b.x, c.x))).toInt())
        val maxX = min(size - 1, ceil(max(a.x, max(b.x, c.x))).toInt())
        val minY = max(0, floor(min(a.y, min(b.y, c.y))).toInt())
        val maxY = min(size - 1, ceil(max(a.y, max(b.y, c.y))).toInt())
        if (minX > maxX || minY > maxY) return

        val sign = if (area > 0.0) 1.0 else -1.0
        val dx0 = (b.x - a.x) * sign
        val dy0 = (b.y - a.y) * sign
        val tl0 = dy0 < 0.0 || (dy0 == 0.0 && dx0 > 0.0)
        val dx1 = (c.x - b.x) * sign
        val dy1 = (c.y - b.y) * sign
        val tl1 = dy1 < 0.0 || (dy1 == 0.0 && dx1 > 0.0)
        val dx2 = (a.x - c.x) * sign
        val dy2 = (a.y - c.y) * sign
        val tl2 = dy2 < 0.0 || (dy2 == 0.0 && dx2 > 0.0)
        val signedInvArea = sign / area

        val tr = (tint?.red ?: 255) / 255.0
        val tg = (tint?.green ?: 255) / 255.0
        val tb = (tint?.blue ?: 255) / 255.0
        val tw = tex?.width ?: 0
        val th = tex?.height ?: 0

        for (y in minY..maxY) {
            val py = y + 0.5
            val rowOff = y * size
            for (x in minX..maxX) {
                val px = x + 0.5
                val e0 = dx0 * (py - a.y) - dy0 * (px - a.x)
                if (e0 < 0.0 || (e0 == 0.0 && !tl0)) continue
                val e1 = dx1 * (py - b.y) - dy1 * (px - b.x)
                if (e1 < 0.0 || (e1 == 0.0 && !tl1)) continue
                val e2 = dx2 * (py - c.y) - dy2 * (px - c.x)
                if (e2 < 0.0 || (e2 == 0.0 && !tl2)) continue

                val w0 = e1 * signedInvArea
                val w1 = e2 * signedInvArea
                val w2 = 1.0 - w0 - w1
                val z = (w0 * a.z + w1 * b.z + w2 * c.z).toFloat()
                val at = rowOff + x
                if (z < depth[at]) continue

                val r: Int
                val gr: Int
                val bl: Int
                var alpha: Int
                val u = w0 * a.u + w1 * b.u + w2 * c.u
                val v = w0 * a.v + w1 * b.v + w2 * c.v
                if (tex != null) {
                    val tx = floor(u * tw).toInt().coerceIn(0, tw - 1)
                    val ty = floor(v * th).toInt().coerceIn(0, th - 1)
                    val argb = tex.getRGB(tx, ty)
                    alpha = (argb ushr 24) and 0xFF
                    r = (argb ushr 16) and 0xFF
                    gr = (argb ushr 8) and 0xFF
                    bl = argb and 0xFF
                } else {
                    val dark = (floor(u * 2.0).toInt() + floor(v * 2.0).toInt()) % 2 == 0
                    r = if (dark) 0 else 248
                    gr = 0
                    bl = if (dark) 0 else 248
                    alpha = 255
                }

                if (!translucent) {
                    if (alpha < 128) continue
                    alpha = 255
                } else if (alpha < 16) {
                    continue
                }

                depth[at] = z
                val o = at * 4
                val sr = (r * tr * lit).toFloat()
                val sg = (gr * tg * lit).toFloat()
                val sb = (bl * tb * lit).toFloat()
                if (alpha >= 255) {
                    out[o] = sr
                    out[o + 1] = sg
                    out[o + 2] = sb
                    out[o + 3] = 255f
                } else {
                    val a1 = alpha / 255f
                    val a0 = out[o + 3] / 255f
                    val outA = a1 + a0 * (1f - a1)
                    if (outA > 0f) {
                        out[o] = (sr * a1 + out[o] * a0 * (1f - a1)) / outA
                        out[o + 1] = (sg * a1 + out[o + 1] * a0 * (1f - a1)) / outA
                        out[o + 2] = (sb * a1 + out[o + 2] * a0 * (1f - a1)) / outA
                        out[o + 3] = outA * 255f
                    }
                }
            }
        }
    }

    private fun toBufferedImage(pixels: FloatArray, workSize: Int, targetSize: Int, factor: Int): BufferedImage {
        val img = BufferedImage(targetSize, targetSize, BufferedImage.TYPE_INT_ARGB)
        val area = (factor * factor).toFloat()
        for (y in 0 until targetSize) {
            for (x in 0 until targetSize) {
                var r = 0f
                var g = 0f
                var b = 0f
                var a = 0f
                for (dy in 0 until factor) {
                    for (dx in 0 until factor) {
                        val i = ((y * factor + dy) * workSize + (x * factor + dx)) * 4
                        val alpha = pixels[i + 3]
                        r += pixels[i] * alpha
                        g += pixels[i + 1] * alpha
                        b += pixels[i + 2] * alpha
                        a += alpha
                    }
                }
                val outA = (a / area).toInt().coerceIn(0, 255)
                if (outA == 0) continue
                val outR = (r / a).toInt().coerceIn(0, 255)
                val outG = (g / a).toInt().coerceIn(0, 255)
                val outB = (b / a).toInt().coerceIn(0, 255)
                img.setRGB(x, y, (outA shl 24) or (outR shl 16) or (outG shl 8) or outB)
            }
        }
        return img
    }

    private fun parseDisplayTransform(display: JsonObject?): Triple<Array<DoubleArray>, DoubleArray, DoubleArray> {
        val rotDeg = vec3(display?.get("rotation"), 0.0)
        val mx = axisMatrix("x", Math.toRadians(rotDeg[0]))
        val my = axisMatrix("y", Math.toRadians(rotDeg[1]))
        val mz = axisMatrix("z", Math.toRadians(rotDeg[2]))
        val matrix = multiply(multiply(mx, my), mz)
        val scale = vec3(display?.get("scale"), 1.0).let {
            doubleArrayOf(it[0].coerceIn(-4.0, 4.0), it[1].coerceIn(-4.0, 4.0), it[2].coerceIn(-4.0, 4.0))
        }
        val trans = vec3(display?.get("translation"), 0.0).let {
            doubleArrayOf(
                it[0].coerceIn(-80.0, 80.0) / 16.0,
                it[1].coerceIn(-80.0, 80.0) / 16.0,
                it[2].coerceIn(-80.0, 80.0) / 16.0,
            )
        }
        return Triple(matrix, scale, trans)
    }

    private fun mixLight(n: DoubleArray, light0: DoubleArray, light1: DoubleArray): Double {
        val a = max(0.0, n[0] * light0[0] + n[1] * light0[1] + n[2] * light0[2])
        val b = max(0.0, n[0] * light1[0] + n[1] * light1[1] + n[2] * light1[2])
        return min(1.0, (a + b) * DIFFUSE + AMBIENT)
    }

    private fun defaultUv(from: DoubleArray, to: DoubleArray, face: String): DoubleArray = when (face) {
        "down" -> doubleArrayOf(from[0], 16.0 - to[2], to[0], 16.0 - from[2])
        "up" -> doubleArrayOf(from[0], from[2], to[0], to[2])
        "north" -> doubleArrayOf(16.0 - to[0], 16.0 - to[1], 16.0 - from[0], 16.0 - from[1])
        "south" -> doubleArrayOf(from[0], 16.0 - to[1], to[0], 16.0 - from[1])
        "west" -> doubleArrayOf(from[2], 16.0 - to[1], to[2], 16.0 - from[1])
        else -> doubleArrayOf(16.0 - to[2], 16.0 - to[1], 16.0 - from[2], 16.0 - from[1])
    }

    private fun nearestDirection(n: DoubleArray): String {
        var best = "up"
        var score = Double.NEGATIVE_INFINITY
        for ([name, d] in DIRECTIONS) {
            val dot = d[0] * n[0] + d[1] * n[1] + d[2] * n[2]
            if (dot > score + 1e-9) {
                best = name
                score = dot
            }
        }
        return best
    }

    private fun axisMatrix(axis: String, rad: Double): Array<DoubleArray> {
        val c = cos(rad)
        val s = sin(rad)
        return when (axis) {
            "x" -> arrayOf(doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, c, -s), doubleArrayOf(0.0, s, c))
            "y" -> arrayOf(doubleArrayOf(c, 0.0, s), doubleArrayOf(0.0, 1.0, 0.0), doubleArrayOf(-s, 0.0, c))
            else -> arrayOf(doubleArrayOf(c, -s, 0.0), doubleArrayOf(s, c, 0.0), doubleArrayOf(0.0, 0.0, 1.0))
        }
    }

    private fun quaternionMatrix(q: DoubleArray): Array<DoubleArray> {
        val norm = hypot(hypot(q[0], q[1]), hypot(q[2], q[3])).takeIf { it > 1e-9 } ?: 1.0
        val a = q[0] / norm
        val b = q[1] / norm
        val c = q[2] / norm
        val d = q[3] / norm
        return arrayOf(
            doubleArrayOf(1.0 - 2.0 * (b * b + c * c), 2.0 * (a * b - c * d), 2.0 * (a * c + b * d)),
            doubleArrayOf(2.0 * (a * b + c * d), 1.0 - 2.0 * (a * a + c * c), 2.0 * (b * c - a * d)),
            doubleArrayOf(2.0 * (a * c - b * d), 2.0 * (b * c + a * d), 1.0 - 2.0 * (a * a + b * b)),
        )
    }

    private fun multiply(a: Array<DoubleArray>, b: Array<DoubleArray>): Array<DoubleArray> = Array(3) { i ->
        DoubleArray(3) { j -> a[i][0] * b[0][j] + a[i][1] * b[1][j] + a[i][2] * b[2][j] }
    }

    private fun apply(m: Array<DoubleArray>, v: DoubleArray): DoubleArray = doubleArrayOf(
        m[0][0] * v[0] + m[0][1] * v[1] + m[0][2] * v[2],
        m[1][0] * v[0] + m[1][1] * v[1] + m[1][2] * v[2],
        m[2][0] * v[0] + m[2][1] * v[1] + m[2][2] * v[2],
    )

    private fun vec3(elem: JsonElement?, default: Double): DoubleArray {
        val arr = elem as? JsonArray ?: return doubleArrayOf(default, default, default)
        return doubleArrayOf(
            (arr.getOrNull(0) as? JsonPrimitive)?.doubleOrNull ?: default,
            (arr.getOrNull(1) as? JsonPrimitive)?.doubleOrNull ?: default,
            (arr.getOrNull(2) as? JsonPrimitive)?.doubleOrNull ?: default,
        )
    }

    private fun vec4(elem: JsonElement?): DoubleArray {
        val arr = elem as? JsonArray ?: return doubleArrayOf(0.0, 0.0, 0.0, 1.0)
        return doubleArrayOf(
            (arr.getOrNull(0) as? JsonPrimitive)?.doubleOrNull ?: 0.0,
            (arr.getOrNull(1) as? JsonPrimitive)?.doubleOrNull ?: 0.0,
            (arr.getOrNull(2) as? JsonPrimitive)?.doubleOrNull ?: 0.0,
            (arr.getOrNull(3) as? JsonPrimitive)?.doubleOrNull ?: 1.0,
        )
    }

    private fun cropSquareFrame(tex: BufferedImage): BufferedImage =
        if (tex.height > tex.width && tex.width > 0) tex.getSubimage(0, 0, tex.width, tex.width) else tex
}
