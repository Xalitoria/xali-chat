package mc.xalitoria.chat.paper.modal.ic

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import mc.xalitoria.chat.paper.modal.ic.ItemDetails.BookSnapshot
import mc.xalitoria.chat.paper.modal.ic.ItemDetails.ContainerSnapshot
import mc.xalitoria.chat.paper.modal.ic.ItemDetails.InventorySnapshot
import mc.xalitoria.chat.paper.modal.ic.ItemDetails.ItemSnapshot
import mc.xalitoria.chat.paper.modal.ic.MinecraftAssets.ResolvedModel
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import java.awt.Color
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * Pure Java2D pixel-art renderer producing PNG bytes for Discord embeds: item icons (2D & isometric 3D cubes),
 * authentic Minecraft tooltips, container/ender chest GUIs, player inventory GUIs, and book pages.
 */
class MinecraftImages(private val assets: MinecraftAssets) {
    /** Renders an item icon (with tinting and enchantment glint) as a transparent PNG for an embed thumbnail. */
    fun renderItemIcon(item: ItemSnapshot, size: Int = 48): ByteArray = toPng(renderItemImage(item, size))

    /**
     * Renders an authentic Minecraft tooltip PNG for [lines], optionally appending a rendered [container] grid
     * underneath (for shulker boxes and bundles) and using a custom 1.21.4+ [tooltipStyle] if present in assets.
     */
    fun renderTooltip(
        lines: List<Component>,
        container: ContainerSnapshot? = null,
        scale: Int = 2,
        tooltipStyle: String? = null,
    ): ByteArray {
        val font = assets.font()
        val effectiveLines = when {
            lines.isEmpty() -> [Component.text("Item")]
            lines.size > MAX_TOOLTIP_LINES -> lines.take(MAX_TOOLTIP_LINES - 1) + listOf(Component.text("...", NamedTextColor.GRAY))
            else -> lines
        }
        val runs = effectiveLines.map { font.flatten(it) }
        val baseLineH = font.lineHeight(scale)
        val titleGap = if (runs.size > 1) 2 * scale else 0
        val pad = 6 * scale
        val textW = runs.maxOf { font.measureRuns(it, scale) }.coerceIn(32 * scale, (MAX_TOOLTIP_WIDTH - pad * 2).coerceAtLeast(32 * scale))

        // Compute per-line y positions respecting tall Nexo bitmap glyphs (height > 8 or ascent > 7).
        val lineYs = IntArray(runs.size)
        var cursorY = pad
        val maxContentBottom = MAX_TOOLTIP_HEIGHT - pad
        runs.forEachIndexed { index, line ->
            val [topOvershoot, bottomExtent] = font.measureVerticalBounds(line, scale)
            if (topOvershoot > 0) cursorY = minOf(cursorY + topOvershoot, maxContentBottom)
            lineYs[index] = cursorY
            val step = maxOf(baseLineH, bottomExtent + 2 * scale)
            val advance = if (index == runs.lastIndex) maxOf(8 * scale, bottomExtent) else step + if (index == 0) titleGap else 0
            cursorY = minOf(cursorY + advance, maxContentBottom)
        }
        val textH = (cursorY - pad).coerceAtLeast(8 * scale)

        val containerImg = container?.let { renderContainerImage(it, scale) }
        val gap = if (containerImg != null) 6 * scale else 0
        val innerW = maxOf(textW, containerImg?.width ?: 0)
        val innerH = textH + gap + (containerImg?.height ?: 0)
        val width = (innerW + pad * 2).coerceIn(1, MAX_TOOLTIP_WIDTH)
        val height = (innerH + pad * 2).coerceIn(1, MAX_TOOLTIP_HEIGHT)

        val img = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)
        drawTooltipFrame(g, width, height, scale, tooltipStyle)

        runs.forEachIndexed { index, line ->
            val lineY = lineYs[index]
            if (lineY < height - pad) font.drawRuns(g, line, pad, lineY, scale, shadow = true)
        }
        if (containerImg != null && pad + textH + gap < height) g.drawImage(containerImg, pad, pad + textH + gap, null)
        g.dispose()
        return toPng(img)
    }

    /** Renders a container GUI (ender chest, shulker box, chest) as a PNG. */
    fun renderContainerGui(container: ContainerSnapshot, scale: Int = 2): ByteArray =
        toPng(renderContainerImage(container, scale))

    /** Renders a player's inventory (armor, offhand, XP level, 3x9 storage, 1x9 hotbar) as a PNG. */
    fun renderPlayerInventoryGui(inv: InventorySnapshot, scale: Int = 2): ByteArray {
        val w = 176 * scale
        // Header (title + armor/offhand row) + 3 storage rows + 4px gap + 1 hotbar row + bottom pad
        val topH = 42 * scale
        val storageY = topH
        val hotbarY = storageY + 3 * 18 * scale + 4 * scale
        val h = hotbarY + 18 * scale + 8 * scale

        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        drawPanelBackground(g, w, h, scale)

        val font = assets.font()
        font.draw(g, Component.text(inv.title), 8 * scale, 6 * scale, scale, shadow = false, defaultColor = GUI_TEXT_COLOR)

        // Armor slots (4) + gap + Offhand slot (1) + XP badge on the right
        val equipY = 18 * scale
        for (i in 0 until 4) {
            val sx = (8 + i * 18) * scale
            drawSlotBackground(g, sx, equipY, scale)
            inv.armor[i]?.let { drawSlotItem(g, it, sx + scale, equipY + scale, scale) }
        }
        val offX = (8 + 4 * 18 + 8) * scale
        drawSlotBackground(g, offX, equipY, scale)
        inv.offhand?.let { drawSlotItem(g, it, offX + scale, equipY + scale, scale) }

        if (inv.xpLevel > 0) {
            val xpText = Component.text("Lv. ${inv.xpLevel}")
            val xpW = font.measure(xpText, scale)
            font.draw(g, xpText, w - 8 * scale - xpW, equipY + 5 * scale, scale, shadow = true, defaultColor = XP_GREEN)
        }

        // 3x9 storage grid
        for (row in 0 until 3) {
            for (col in 0 until 9) {
                val idx = row * 9 + col
                val sx = (8 + col * 18) * scale
                val sy = storageY + row * 18 * scale
                drawSlotBackground(g, sx, sy, scale)
                inv.storage[idx]?.let { drawSlotItem(g, it, sx + scale, sy + scale, scale) }
            }
        }

        // 1x9 hotbar
        for (col in 0 until 9) {
            val sx = (8 + col * 18) * scale
            drawSlotBackground(g, sx, hotbarY, scale)
            inv.hotbar[col]?.let { drawSlotItem(g, it, sx + scale, hotbarY + scale, scale) }
        }

        g.dispose()
        return toPng(img)
    }

    /** Renders a single page of a written or writable book as a PNG. */
    fun renderBookPage(book: BookSnapshot, pageIndex: Int, scale: Int = 2): ByteArray {
        val total = book.pages.size.coerceAtLeast(1)
        val clamped = pageIndex.coerceIn(0, total - 1)
        val content = book.pages.getOrNull(clamped) ?: Component.empty()

        val pageW = 146 * scale
        val pageH = 180 * scale
        val img = BufferedImage(pageW, pageH, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)

        val bookTex = assets.image("assets/minecraft/textures/gui/book.png")
        if (bookTex != null && bookTex.width >= 166 && bookTex.height >= 182) {
            // Vanilla book.png page sits at (20, 1) with size 146x180.
            g.drawImage(bookTex, 0, 0, pageW, pageH, 20, 1, 20 + 146, 1 + 180, null)
        } else {
            g.color = BOOK_BORDER
            g.fillRoundRect(0, 0, pageW, pageH, 6 * scale, 6 * scale)
            g.color = BOOK_PARCHMENT
            g.fillRoundRect(3 * scale, 3 * scale, pageW - 6 * scale, pageH - 6 * scale, 4 * scale, 4 * scale)
        }

        val font = assets.font()
        val header = Component.text("Page ${clamped + 1} of $total")
        val headerW = font.measure(header, scale)
        font.draw(g, header, pageW - 18 * scale - headerW, 14 * scale, scale, shadow = false, defaultColor = BOOK_INK)

        val wrapped = font.wrap(content, maxWidth = 114 * scale, scale = scale, defaultColor = BOOK_INK)
        var y = 28 * scale
        for (line in wrapped.take(14)) {
            font.drawRuns(g, line, 16 * scale, y, scale, shadow = false)
            y += font.lineHeight(scale)
        }

        g.dispose()
        return toPng(img)
    }

    private fun renderContainerImage(container: ContainerSnapshot, scale: Int): BufferedImage {
        val rows = container.rows.coerceIn(1, 6)
        val w = 176 * scale
        val h = (17 + rows * 18 + 7) * scale
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)

        val generic = assets.image("assets/minecraft/textures/gui/container/generic_54.png")
        if (generic != null && generic.width >= 176 && generic.height >= 222) {
            val topAndSlots = 17 + rows * 18
            g.drawImage(generic, 0, 0, w, topAndSlots * scale, 0, 0, 176, topAndSlots, null)
            g.drawImage(generic, 0, topAndSlots * scale, w, h, 0, 215, 176, 222, null)
        } else {
            drawPanelBackground(g, w, h, scale)
            for (row in 0 until rows) for (col in 0 until 9) {
                drawSlotBackground(g, (8 + col * 18) * scale, (17 + row * 18) * scale, scale)
            }
        }

        assets.font().draw(g, container.title, 8 * scale, 6 * scale, scale, shadow = false, defaultColor = GUI_TEXT_COLOR)

        for ([slot, item] in container.slots) {
            if (slot !in 0 until rows * 9) continue
            val col = slot % 9
            val row = slot / 9
            drawSlotItem(g, item, (8 + col * 18 + 1) * scale, (17 + row * 18 + 1) * scale, scale)
        }
        g.dispose()
        return img
    }

    private fun drawSlotItem(g: Graphics2D, item: ItemSnapshot, x: Int, y: Int, scale: Int) {
        val iconSize = 16 * scale
        val icon = renderItemImage(item, iconSize)
        g.drawImage(icon, x, y, iconSize, iconSize, null)

        // Durability bar
        if (item.maxDamage > 0 && item.damage > 0) {
            val ratio = ((item.maxDamage - item.damage).toFloat() / item.maxDamage.toFloat()).coerceIn(0f, 1f)
            val barW = (ratio * 13f).toInt() * scale
            val barX = x + 2 * scale
            val barY = y + 13 * scale
            g.color = Color.BLACK
            g.fillRect(barX, barY, 13 * scale, 2 * scale)
            g.color = Color.getHSBColor(ratio / 3f, 1f, 1f)
            g.fillRect(barX, barY, barW, scale)
        }

        // Stack count in bottom-right
        if (item.amount > 1) {
            val font = assets.font()
            val text = Component.text(item.amount.toString())
            val tw = font.measure(text, scale)
            font.draw(g, text, x + iconSize - tw + scale, y + iconSize - 7 * scale, scale, shadow = true, defaultColor = Color.WHITE)
        }
    }

    private fun renderItemImage(item: ItemSnapshot, size: Int): BufferedImage {
        val rendered = ItemModelRenderer.render(
            assets = assets,
            item = item,
            size = size,
            postProcess = if (item.enchanted) ::applyEnchantGlint else null,
        )
        if (rendered != null) return rendered

        val out = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g = out.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)

        val drawn = when (val resolved = assets.resolveItemModel(item.itemModelKey, item.customModelData)) {
            is ResolvedModel.Flat -> {
                var any = false
                resolved.layers.forEachIndexed { idx, id ->
                    val raw = assets.texture(id) ?: return@forEachIndexed
                    val frame = cropSquareFrame(raw)
                    g.drawImage(if (idx == 0 && item.tintColor != null) tintImage(frame, item.tintColor) else frame, 0, 0, size, size, null)
                    any = true
                }
                any
            }
            is ResolvedModel.Cube -> drawIsometricCube(g, resolved, size)
            null -> {
                // Direct texture fallback when item model JSON is absent
                val [ns, path] = MinecraftAssets.splitKey(item.materialKey)
                val tex = assets.image("assets/$ns/textures/item/$path.png")
                    ?: assets.image("assets/$ns/textures/block/$path.png")
                if (tex != null) {
                    val frame = cropSquareFrame(tex)
                    g.drawImage(if (item.tintColor != null) tintImage(frame, item.tintColor) else frame, 0, 0, size, size, null)
                    true
                } else false
            }
        }
        if (!drawn) drawMissingIcon(g, item, size)
        if (item.enchanted) applyEnchantGlint(out)
        g.dispose()
        return out
    }

    /** Renders a crisp isometric 3D block cube (top 100%, left 80%, right 60%) into a [size]x[size] icon. */
    private fun drawIsometricCube(g: Graphics2D, cube: ResolvedModel.Cube, size: Int): Boolean {
        val top = assets.texture(cube.top)?.let(::cropSquareFrame) ?: return false
        val left = assets.texture(cube.left)?.let(::cropSquareFrame) ?: top
        val right = assets.texture(cube.right)?.let(::cropSquareFrame) ?: left

        val cx = size / 2.0
        val cy = size / 2.0
        val rx = size * 0.42
        val ry = size * 0.22
        val h = size * 0.44

        // Top face: (0,0)->(cx, cy-2*ry), (1,0)->(cx+rx, cy-ry), (0,1)->(cx-rx, cy-ry)
        drawTexturedQuad(g, top, cx, cy - 2 * ry, rx, ry, -rx, ry)
        // Left face: (0,0)->(cx-rx, cy-ry), (1,0)->(cx, cy), (0,1)->(cx-rx, cy-ry+h)
        drawTexturedQuad(g, shadeImage(left, 0.80f), cx - rx, cy - ry, rx, ry, 0.0, h)
        // Right face: (0,0)->(cx, cy), (1,0)->(cx+rx, cy-ry), (0,1)->(cx, cy+h)
        drawTexturedQuad(g, shadeImage(right, 0.62f), cx, cy, rx, -ry, 0.0, h)
        return true
    }

    private fun drawTexturedQuad(
        g: Graphics2D,
        tex: BufferedImage,
        ox: Double,
        oy: Double,
        ux: Double,
        uy: Double,
        vx: Double,
        vy: Double,
    ) {
        val tw = tex.width.toDouble()
        val th = tex.height.toDouble()
        val prev = g.transform
        val at = AffineTransform(ux / tw, uy / tw, vx / th, vy / th, ox, oy)
        g.transform(at)
        g.drawImage(tex, 0, 0, null)
        g.transform = prev
    }

    /** Animated Minecraft textures stack vertical frames (16x256); crop to the top square frame. */
    private fun cropSquareFrame(tex: BufferedImage): BufferedImage =
        if (tex.height > tex.width && tex.width > 0) tex.getSubimage(0, 0, tex.width, tex.width) else tex

    private fun tintImage(src: BufferedImage, tint: Color): BufferedImage {
        val dst = BufferedImage(src.width, src.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until src.height) {
            for (x in 0 until src.width) {
                val argb = src.getRGB(x, y)
                val a = (argb ushr 24) and 0xFF
                if (a == 0) continue
                val r = (((argb ushr 16) and 0xFF) * tint.red) / 255
                val gr = (((argb ushr 8) and 0xFF) * tint.green) / 255
                val b = ((argb and 0xFF) * tint.blue) / 255
                dst.setRGB(x, y, (a shl 24) or (r shl 16) or (gr shl 8) or b)
            }
        }
        return dst
    }

    private fun shadeImage(src: BufferedImage, factor: Float): BufferedImage {
        val dst = BufferedImage(src.width, src.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until src.height) {
            for (x in 0 until src.width) {
                val argb = src.getRGB(x, y)
                val a = (argb ushr 24) and 0xFF
                if (a == 0) continue
                val r = (((argb ushr 16) and 0xFF) * factor).toInt().coerceIn(0, 255)
                val gr = (((argb ushr 8) and 0xFF) * factor).toInt().coerceIn(0, 255)
                val b = ((argb and 0xFF) * factor).toInt().coerceIn(0, 255)
                dst.setRGB(x, y, (a shl 24) or (r shl 16) or (gr shl 8) or b)
            }
        }
        return dst
    }

    /** Additive violet enchantment glint using vanilla `enchanted_glint_item.png` (or a smooth sinusoidal fallback). */
    private fun applyEnchantGlint(img: BufferedImage) {
        val w = img.width
        val h = img.height
        val glint = assets.image("assets/minecraft/textures/misc/enchanted_glint_item.png")
        if (glint != null && glint.width > 0 && glint.height > 0) {
            val angle = 10.0 * PI / 180.0
            val c = cos(angle)
            val s = sin(angle)
            val gw = glint.width
            val gh = glint.height
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val argb = img.getRGB(x, y)
                    val a = (argb ushr 24) and 0xFF
                    if (a < 16) continue
                    val u = (x + 0.5) / w
                    val v = (y + 0.5) / h
                    val gu = u * c - v * s
                    val gv = u * s + v * c
                    val fx = (gu - floor(gu)) * gw
                    val fy = (gv - floor(gv)) * gh
                    val x0 = ((floor(fx).toInt() % gw) + gw) % gw
                    val y0 = ((floor(fy).toInt() % gh) + gh) % gh
                    val x1 = (x0 + 1) % gw
                    val y1 = (y0 + 1) % gh
                    val tx = fx - floor(fx)
                    val ty = fy - floor(fy)
                    val g00 = glint.getRGB(x0, y0)
                    val g10 = glint.getRGB(x1, y0)
                    val g01 = glint.getRGB(x0, y1)
                    val g11 = glint.getRGB(x1, y1)
                    fun bilerp(shift: Int): Double {
                        val c00 = ((g00 ushr shift) and 0xFF).toDouble()
                        val c10 = ((g10 ushr shift) and 0xFF).toDouble()
                        val c01 = ((g01 ushr shift) and 0xFF).toDouble()
                        val c11 = ((g11 ushr shift) and 0xFF).toDouble()
                        val top = c00 + (c10 - c00) * tx
                        val bot = c01 + (c11 - c01) * tx
                        return top + (bot - top) * ty
                    }
                    val sr = (bilerp(16) / 255.0) * 0.65
                    val sg = (bilerp(8) / 255.0) * 0.65
                    val sb = (bilerp(0) / 255.0) * 0.65
                    val r = (((argb ushr 16) and 0xFF) + (sr * sr * 255.0).toInt()).coerceIn(0, 255)
                    val gr = (((argb ushr 8) and 0xFF) + (sg * sg * 255.0).toInt()).coerceIn(0, 255)
                    val b = ((argb and 0xFF) + (sb * sb * 255.0).toInt()).coerceIn(0, 255)
                    img.setRGB(x, y, (a shl 24) or (r shl 16) or (gr shl 8) or b)
                }
            }
            return
        }
        for (y in 0 until h) {
            for (x in 0 until w) {
                val argb = img.getRGB(x, y)
                val a = (argb ushr 24) and 0xFF
                if (a < 16) continue
                val wave = 0.5 + 0.5 * sin(((x + y).toDouble() / w.coerceAtLeast(1)) * PI * 3.0)
                val boost = (0.08 + 0.16 * wave).toFloat()
                val r = (((argb ushr 16) and 0xFF) * (1f - boost) + 175 * boost).toInt().coerceIn(0, 255)
                val gr = (((argb ushr 8) and 0xFF) * (1f - boost) + 85 * boost).toInt().coerceIn(0, 255)
                val b = ((argb and 0xFF) * (1f - boost) + 255 * boost).toInt().coerceIn(0, 255)
                img.setRGB(x, y, (a shl 24) or (r shl 16) or (gr shl 8) or b)
            }
        }
    }

    private fun drawMissingIcon(g: Graphics2D, item: ItemSnapshot, size: Int) {
        val pad = (size / 8).coerceAtLeast(1)
        g.color = Color(item.accentColor.red, item.accentColor.green, item.accentColor.blue, 210)
        g.fillRoundRect(pad, pad, size - pad * 2, size - pad * 2, pad * 2, pad * 2)
        g.color = Color(0, 0, 0, 90)
        g.drawRoundRect(pad, pad, size - pad * 2 - 1, size - pad * 2 - 1, pad * 2, pad * 2)
        val abbr = item.materialKey.substringAfter(':').split('_').take(2).mapNotNull { it.firstOrNull()?.uppercaseChar() }.joinToString("")
        val font = assets.font()
        val scale = (size / 24).coerceAtLeast(1)
        val comp = Component.text(abbr.ifEmpty { "?" })
        val tw = font.measure(comp, scale)
        font.draw(g, comp, (size - tw) / 2, (size - 8 * scale) / 2, scale, shadow = true, defaultColor = Color.WHITE)
    }

    private fun drawTooltipFrame(g: Graphics2D, w: Int, h: Int, s: Int, tooltipStyle: String? = null) {
        if (tooltipStyle != null) {
            val [ns, path] = MinecraftAssets.splitKey(tooltipStyle)
            val bgPath = "assets/$ns/textures/gui/sprites/tooltip/${path}_background.png"
            val framePath = "assets/$ns/textures/gui/sprites/tooltip/${path}_frame.png"
            val bg = assets.image(bgPath)
            val frame = assets.image(framePath)
            if (bg != null || frame != null) {
                if (bg != null) drawGuiSprite(g, bg, "$bgPath.mcmeta", w, h, s)
                if (frame != null) drawGuiSprite(g, frame, "$framePath.mcmeta", w, h, s)
                return
            }
        }
        // Authentic Minecraft tooltip silhouette (1px clipped corners, dark purple interior, purple gradient border).
        g.color = TOOLTIP_BG
        g.fillRect(s, 0, w - 2 * s, h)
        g.fillRect(0, s, w, h - 2 * s)

        g.paint = GradientPaint(0f, s.toFloat(), TOOLTIP_BORDER_TOP, 0f, (h - s).toFloat(), TOOLTIP_BORDER_BOTTOM)
        g.fillRect(s, s, w - 2 * s, s)
        g.fillRect(s, h - 2 * s, w - 2 * s, s)
        g.fillRect(s, s, s, h - 2 * s)
        g.fillRect(w - 2 * s, s, s, h - 2 * s)
    }

    private fun drawGuiSprite(g: Graphics2D, sprite: BufferedImage, mcmetaPath: String, w: Int, h: Int, s: Int) {
        val scaling = (assets.json(mcmetaPath)?.get("gui") as? JsonObject)?.get("scaling") as? JsonObject
        val type = scaling?.get("type")?.jsonPrimitive?.content
        if (type == "nine_slice") {
            val borderElem = scaling["border"]
            val left: Int
            val top: Int
            val right: Int
            val bottom: Int
            when (borderElem) {
                is JsonPrimitive -> {
                    val b = (borderElem.intOrNull ?: 0).coerceAtLeast(0)
                    left = b; top = b; right = b; bottom = b
                }
                is JsonObject -> {
                    left = (borderElem["left"]?.jsonPrimitive?.intOrNull ?: 0).coerceAtLeast(0)
                    top = (borderElem["top"]?.jsonPrimitive?.intOrNull ?: 0).coerceAtLeast(0)
                    right = (borderElem["right"]?.jsonPrimitive?.intOrNull ?: 0).coerceAtLeast(0)
                    bottom = (borderElem["bottom"]?.jsonPrimitive?.intOrNull ?: 0).coerceAtLeast(0)
                }
                else -> {
                    left = 0; top = 0; right = 0; bottom = 0
                }
            }
            val sw = sprite.width
            val sh = sprite.height
            if (left + right < sw && top + bottom < sh) {
                val dl = (left * s).coerceAtMost(w / 2)
                val dr = (right * s).coerceAtMost(w - dl)
                val dt = (top * s).coerceAtMost(h / 2)
                val db = (bottom * s).coerceAtMost(h - dt)
                val xs = intArrayOf(0, left, sw - right, sw)
                val ys = intArrayOf(0, top, sh - bottom, sh)
                val dx = intArrayOf(0, dl, w - dr, w)
                val dy = intArrayOf(0, dt, h - db, h)
                for (row in 0 until 3) {
                    if (dy[row + 1] <= dy[row] || ys[row + 1] <= ys[row]) continue
                    for (col in 0 until 3) {
                        if (dx[col + 1] <= dx[col] || xs[col + 1] <= xs[col]) continue
                        g.drawImage(sprite, dx[col], dy[row], dx[col + 1], dy[row + 1], xs[col], ys[row], xs[col + 1], ys[row + 1], null)
                    }
                }
                return
            }
        }
        g.drawImage(sprite, 0, 0, w, h, null)
    }

    private fun drawPanelBackground(g: Graphics2D, w: Int, h: Int, s: Int) {
        g.color = GUI_OUTER
        g.fillRect(s, 0, w - 2 * s, h)
        g.fillRect(0, s, w, h - 2 * s)

        g.color = GUI_BG
        g.fillRect(s, s, w - 2 * s, h - 2 * s)

        // Top-left white bevel
        g.color = Color.WHITE
        g.fillRect(s, s, w - 3 * s, 2 * s)
        g.fillRect(s, s, 2 * s, h - 3 * s)

        // Bottom-right dark gray bevel
        g.color = GUI_DARK
        g.fillRect(2 * s, h - 3 * s, w - 3 * s, 2 * s)
        g.fillRect(w - 3 * s, 2 * s, 2 * s, h - 3 * s)
    }

    private fun drawSlotBackground(g: Graphics2D, x: Int, y: Int, s: Int) {
        val size = 18 * s
        g.color = SLOT_BG
        g.fillRect(x, y, size, size)
        g.color = SLOT_DARK
        g.fillRect(x, y, size - s, s)
        g.fillRect(x, y, s, size - s)
        g.color = Color.WHITE
        g.fillRect(x + s, y + size - s, size - s, s)
        g.fillRect(x + size - s, y + s, s, size - s)
    }

    private fun toPng(img: BufferedImage): ByteArray {
        val out = ByteArrayOutputStream()
        ImageIO.write(img, "png", out)
        return out.toByteArray()
    }

    companion object {
        internal const val MAX_TOOLTIP_LINES = 48
        internal const val MAX_TOOLTIP_WIDTH = 1280
        internal const val MAX_TOOLTIP_HEIGHT = 2048
        private val TOOLTIP_BG = Color(16, 0, 16, 240)
        private val TOOLTIP_BORDER_TOP = Color(80, 0, 255, 110)
        private val TOOLTIP_BORDER_BOTTOM = Color(40, 0, 127, 110)
        private val GUI_OUTER = Color(0, 0, 0)
        private val GUI_BG = Color(198, 198, 198)
        private val GUI_DARK = Color(85, 85, 85)
        private val GUI_TEXT_COLOR = Color(64, 64, 64)
        private val SLOT_BG = Color(139, 139, 139)
        private val SLOT_DARK = Color(55, 55, 55)
        private val XP_GREEN = Color(128, 255, 32)
        private val BOOK_BORDER = Color(110, 74, 42)
        private val BOOK_PARCHMENT = Color(245, 232, 200)
        private val BOOK_INK = Color(30, 24, 18)
    }
}
