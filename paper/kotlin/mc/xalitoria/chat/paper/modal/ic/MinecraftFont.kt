package mc.xalitoria.chat.paper.modal.ic

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.text.TranslatableComponent
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.Style
import net.kyori.adventure.text.format.TextDecoration
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.util.Collections

/**
 * Renders Adventure [Component] lines in Minecraft's pixel font using loaded `assets/<ns>/font/<name>.json` bitmap and
 * space providers (such as `ascii.png`, `nonlatin_european.png`, `accented.png`, and resource-pack overlays), with a
 * built-in pure-bitmap fallback for ASCII/common symbols and a guarded Java2D fallback for remaining Unicode code points
 * that degrades cleanly to a missing-glyph box when system fonts or `fontconfig` are unavailable.
 */
class MinecraftFont(
    private val defaultGlyphs: Map<Int, Glyph> = emptyMap(),
    private val translator: (String, List<String>) -> String = { key, _ -> key },
    private val fontLoader: (String) -> Map<Int, Glyph> = { emptyMap() },
    private val allowAwtFallback: Boolean = true,
    private val awtStringDrawer: (Graphics2D, String, Int, Int) -> Unit = { g, text, x, y -> g.drawString(text, x, y) },
    private val componentPreprocessor: (Component) -> Component = { it },
) {
    private val customFonts: MutableMap<String, Map<Int, Glyph>> = Collections.synchronizedMap(object : LinkedHashMap<String, Map<Int, Glyph>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Map<Int, Glyph>>?): Boolean = size > MAX_CUSTOM_FONTS
    })

    constructor(
        asciiSheet: BufferedImage?,
        translator: (String, List<String>) -> String = { key, _ -> key },
    ) : this(
        defaultGlyphs = asciiSheet?.let(::asciiGlyphs).orEmpty(),
        translator = translator,
    )

    /** One resolved glyph from a Minecraft font provider. */
    sealed interface Glyph {
        /** Non-drawing advance (from a `space` font provider). */
        data class Space(val advance: Int) : Glyph

        /** Single cell inside a `bitmap` font texture sheet. */
        class Bitmap(
            val sheet: BufferedImage,
            val srcX: Int,
            val srcY: Int,
            val cellW: Int,
            val cellH: Int,
            val contentW: Int,
            val height: Int,
            val ascent: Int,
            val advance: Int,
        ) : Glyph
    }

    /** Contiguous span of characters sharing a single color, decoration style, font key, and optional shadow color. */
    data class StyledRun(
        val text: String,
        val color: Color,
        val bold: Boolean,
        val italic: Boolean,
        val underlined: Boolean,
        val strikethrough: Boolean,
        val font: String = DEFAULT_FONT,
        val shadowColor: Color? = null,
    )

    /** Flattens a [Component] tree into styled text runs, resolving [TranslatableComponent]s via [translator]. */
    fun flatten(component: Component, defaultColor: Color = Color.WHITE): List<StyledRun> {
        val runs = mutableListOf<StyledRun>()
        collect(componentPreprocessor(component), Style.empty(), defaultColor, runs, depth = 0, charBudget = IntArray(1))
        return runs
    }

    /** Flattens a [Component] to plain English text using the same translation table. */
    fun plainText(component: Component): String = flatten(component).joinToString("") { it.text }

    /** Pixel width of [component] at [scale] (1 = vanilla 8px glyph height). */
    fun measure(component: Component, scale: Int = 2, defaultColor: Color = Color.WHITE): Int =
        measureRuns(flatten(component, defaultColor), scale)

    fun measureRuns(runs: List<StyledRun>, scale: Int = 2): Int {
        var cursor = 0L
        var maxExtent = 0L
        for (run in runs) {
            val text = run.text
            var i = 0
            while (i < text.length) {
                val cp = text.codePointAt(i)
                i += Character.charCount(cp)
                cursor += glyphAdvance(resolveGlyph(run.font, cp), cp, run.bold).toLong() * scale
                if (cursor > maxExtent) maxExtent = cursor
            }
        }
        return maxOf(cursor, maxExtent).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    }

    /**
     * Vertical bounds `(topOvershoot, bottomExtent)` in pixels relative to a line's `y` at [scale].
     * Standard 8px glyphs return `(0, 8 * scale)`; tall Nexo bitmap glyphs (`height > 8` or `ascent > 7`) expand
     * either side so tooltips can add breathing room without clipping them.
     */
    fun measureVerticalBounds(runs: List<StyledRun>, scale: Int = 2): Pair<Int, Int> {
        var topOvershoot = 0
        var bottomExtent = 8 * scale
        val maxVert = MAX_GLYPH_VERTICAL_PX * scale
        for (run in runs) {
            val text = run.text
            var i = 0
            while (i < text.length) {
                val cp = text.codePointAt(i)
                i += Character.charCount(cp)
                val glyph = resolveGlyph(run.font, cp) as? Glyph.Bitmap ?: continue
                val top = ((glyph.ascent - 7) * scale).coerceAtMost(maxVert)
                val bottom = ((glyph.height - glyph.ascent + 7) * scale).coerceAtMost(maxVert)
                if (top > topOvershoot) topOvershoot = top
                if (bottom > bottomExtent) bottomExtent = bottom
            }
        }
        return topOvershoot to bottomExtent
    }

    /** Line height in pixels at [scale] (8px glyph + 2px spacing = 10px at scale 1). */
    fun lineHeight(scale: Int = 2): Int = 10 * scale

    /** Draws [component] onto [g] at `(x, y)` (top-left of glyph) with optional Minecraft drop shadow. */
    fun draw(
        g: Graphics2D,
        component: Component,
        x: Int,
        y: Int,
        scale: Int = 2,
        shadow: Boolean = true,
        defaultColor: Color = Color.WHITE,
    ): Int = drawRuns(g, flatten(component, defaultColor), x, y, scale, shadow)

    fun drawRuns(
        g: Graphics2D,
        runs: List<StyledRun>,
        x: Int,
        y: Int,
        scale: Int = 2,
        shadow: Boolean = true,
    ): Int {
        var cursorX = x
        var maxCursor = x
        for (run in runs) {
            val effectiveShadow = when {
                !shadow -> null
                run.shadowColor != null -> run.shadowColor.takeIf { it.alpha > 0 }
                else -> Color(run.color.red / 4, run.color.green / 4, run.color.blue / 4, run.color.alpha)
            }
            val runStart = cursorX
            val text = run.text
            var i = 0
            while (i < text.length) {
                val cp = text.codePointAt(i)
                i += Character.charCount(cp)
                val glyph = resolveGlyph(run.font, cp)
                val adv = glyphAdvance(glyph, cp, run.bold) * scale
                if (glyph !is Glyph.Space && !isZeroWidthCodePoint(cp) && !isWhitespaceCodePoint(cp)) {
                    if (effectiveShadow != null) drawCodePoint(g, glyph, cp, cursorX + scale, y + scale, scale, effectiveShadow, run.bold, run.italic)
                    drawCodePoint(g, glyph, cp, cursorX, y, scale, run.color, run.bold, run.italic)
                }
                cursorX += adv
                if (cursorX > maxCursor) maxCursor = cursorX
            }
            val span = (cursorX - runStart).coerceAtLeast(0)
            if (span > 0) {
                if (run.underlined) {
                    if (effectiveShadow != null) {
                        g.color = effectiveShadow
                        g.fillRect(runStart + scale, y + 8 * scale + scale, span, scale)
                    }
                    g.color = run.color
                    g.fillRect(runStart, y + 8 * scale, span, scale)
                }
                if (run.strikethrough) {
                    if (effectiveShadow != null) {
                        g.color = effectiveShadow
                        g.fillRect(runStart + scale, y + 3 * scale + scale, span, scale)
                    }
                    g.color = run.color
                    g.fillRect(runStart, y + 3 * scale, span, scale)
                }
            }
        }
        return (maxOf(cursorX, maxCursor) - x).coerceAtLeast(0)
    }

    /** Wraps plain/styled text into lines fitting within [maxWidth] pixels at [scale]. */
    fun wrap(component: Component, maxWidth: Int, scale: Int = 2, defaultColor: Color = Color.BLACK): List<List<StyledRun>> {
        val plain = plainText(component)
        val lines = mutableListOf<List<StyledRun>>()
        for (paragraph in plain.split('\n')) {
            if (paragraph.isEmpty()) {
                lines.add([])
                continue
            }
            var current = StringBuilder()
            for (word in paragraph.split(' ')) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                val run = StyledRun(candidate, defaultColor, bold = false, italic = false, underlined = false, strikethrough = false)
                if (measureRuns([run], scale) <= maxWidth || current.isEmpty()) {
                    current = StringBuilder(candidate)
                } else {
                    lines.add([StyledRun(current.toString(), defaultColor, bold = false, italic = false, underlined = false, strikethrough = false)])
                    current = StringBuilder(word)
                }
            }
            if (current.isNotEmpty()) lines.add([StyledRun(current.toString(), defaultColor, bold = false, italic = false, underlined = false, strikethrough = false)])
        }
        return lines
    }

    private fun collect(
        component: Component,
        inherited: Style,
        defaultColor: Color,
        out: MutableList<StyledRun>,
        depth: Int,
        charBudget: IntArray,
    ) {
        if (depth > MAX_COMPONENT_DEPTH || charBudget[0] >= MAX_FLATTEN_CHARS) return
        val style = component.style().merge(inherited, Style.Merge.Strategy.IF_ABSENT_ON_TARGET)
        val color = style.color()?.let { Color(it.value()) } ?: defaultColor
        val bold = style.decoration(TextDecoration.BOLD) == TextDecoration.State.TRUE
        val italic = style.decoration(TextDecoration.ITALIC) == TextDecoration.State.TRUE
        val underlined = style.decoration(TextDecoration.UNDERLINED) == TextDecoration.State.TRUE
        val strikethrough = style.decoration(TextDecoration.STRIKETHROUGH) == TextDecoration.State.TRUE
        val fontKey = style.font()?.asString() ?: DEFAULT_FONT
        val shadow = style.shadowColor()?.let { Color(it.red(), it.green(), it.blue(), it.alpha()) }

        val text = when (component) {
            is TextComponent -> component.content()
            is TranslatableComponent -> {
                val args = component.arguments().take(MAX_TRANSLATE_ARGS).map { arg ->
                    val argRuns = mutableListOf<StyledRun>()
                    collect(arg.asComponent(), Style.empty(), defaultColor, argRuns, depth + 1, IntArray(1))
                    argRuns.joinToString("") { it.text }.take(MAX_TRANSLATE_ARG_CHARS)
                }
                val translated = translator(component.key(), args)
                if (translated == component.key() && component.fallback() != null) component.fallback()!! else translated
            }
            else -> ""
        }
        val remaining = MAX_FLATTEN_CHARS - charBudget[0]
        if (text.isNotEmpty() && remaining > 0) {
            val clipped = if (text.length > remaining) text.substring(0, remaining) else text
            charBudget[0] += clipped.length
            appendLegacyRuns(clipped, color, bold, italic, underlined, strikethrough, fontKey, shadow, out)
        }
        for (child in component.children()) {
            if (charBudget[0] >= MAX_FLATTEN_CHARS) break
            collect(child, style, defaultColor, out, depth + 1, charBudget)
        }
    }

    /**
     * Splits [text] on legacy `§` formatting codes using Minecraft's `StringDecomposer.iterateFormatted` semantics:
     * valid color/style codes update the run style, Spigot `§x§R§R§G§G§B§B` hex sequences set an RGB color, and
     * unknown `§<char>` markers (such as AdvancedEnchantments' `§z`) or trailing `§` are consumed without drawing.
     */
    private fun appendLegacyRuns(
        text: String,
        baseColor: Color,
        baseBold: Boolean,
        baseItalic: Boolean,
        baseUnderlined: Boolean,
        baseStrikethrough: Boolean,
        fontKey: String,
        shadow: Color?,
        out: MutableList<StyledRun>,
    ) {
        if (SECTION !in text) {
            out.add(StyledRun(text, baseColor, baseBold, baseItalic, baseUnderlined, baseStrikethrough, fontKey, shadow))
            return
        }
        var curColor = baseColor
        var curBold = baseBold
        var curItalic = baseItalic
        var curUnderlined = baseUnderlined
        var curStrikethrough = baseStrikethrough
        val buf = StringBuilder(text.length)

        fun flush() {
            if (buf.isEmpty()) return
            out.add(StyledRun(buf.toString(), curColor, curBold, curItalic, curUnderlined, curStrikethrough, fontKey, shadow))
            buf.setLength(0)
        }

        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (ch != SECTION) {
                buf.append(ch)
                i++
                continue
            }
            if (i + 1 >= text.length) break
            val code = text[i + 1].lowercaseChar()
            if (code == 'x') {
                val hex = parseLegacyHex(text, i)
                if (hex != null) {
                    flush()
                    curColor = hex
                    curBold = false
                    curItalic = false
                    curUnderlined = false
                    curStrikethrough = false
                    i += 14
                    continue
                }
            }
            val nextCp = text.codePointAt(i + 1)
            i += 1 + Character.charCount(nextCp)
            val legacyColor = LEGACY_COLORS[code]
            when {
                legacyColor != null -> {
                    flush()
                    curColor = legacyColor
                    curBold = false
                    curItalic = false
                    curUnderlined = false
                    curStrikethrough = false
                }
                code == 'l' -> {
                    flush()
                    curBold = true
                }
                code == 'o' -> {
                    flush()
                    curItalic = true
                }
                code == 'n' -> {
                    flush()
                    curUnderlined = true
                }
                code == 'm' -> {
                    flush()
                    curStrikethrough = true
                }
                code == 'k' -> flush()
                code == 'r' -> {
                    flush()
                    curColor = baseColor
                    curBold = baseBold
                    curItalic = baseItalic
                    curUnderlined = baseUnderlined
                    curStrikethrough = baseStrikethrough
                }
            }
        }
        flush()
    }

    private fun resolveGlyph(fontKey: String, cp: Int): Glyph? {
        if (fontKey == DEFAULT_FONT) return defaultGlyphs[cp]
        val table = synchronized(customFonts) { customFonts[fontKey] }
            ?: fontLoader(fontKey).also { loaded -> synchronized(customFonts) { customFonts[fontKey] = loaded } }
        return table[cp] ?: if (table.isEmpty()) defaultGlyphs[cp] else null
    }

    private fun glyphAdvance(glyph: Glyph?, cp: Int, bold: Boolean): Int {
        if (glyph is Glyph.Space) return glyph.advance.coerceIn(-MAX_SPACE_ADVANCE, MAX_SPACE_ADVANCE)
        if (glyph is Glyph.Bitmap) return if (bold) glyph.advance + 1 else glyph.advance
        if (isZeroWidthCodePoint(cp)) return 0
        if (isWhitespaceCodePoint(cp)) return 4
        val fallback = PixelFallbackFont[cp]
        val base = fallback?.advance ?: PixelFallbackFont.MISSING.advance
        return if (bold) base + 1 else base
    }

    private fun drawCodePoint(
        g: Graphics2D,
        glyph: Glyph?,
        cp: Int,
        x: Int,
        y: Int,
        scale: Int,
        color: Color,
        bold: Boolean,
        italic: Boolean,
    ) {
        if (glyph is Glyph.Bitmap) {
            if (glyph.contentW > 0) {
                drawBitmapGlyph(g, glyph, x, y, scale, color, italic)
                if (bold) drawBitmapGlyph(g, glyph, x + scale, y, scale, color, italic)
            }
            return
        }
        val builtIn = PixelFallbackFont[cp]
        if (builtIn != null) return builtIn.draw(g, x, y, scale, color, bold, italic)
        if (allowAwtFallback && awtFontsAvailable && tryDrawAwt(g, cp, x, y, scale, color, bold, italic)) return
        PixelFallbackFont.MISSING.draw(g, x, y, scale, color, bold, italic)
    }

    private fun tryDrawAwt(
        g: Graphics2D,
        cp: Int,
        x: Int,
        y: Int,
        scale: Int,
        color: Color,
        bold: Boolean,
        italic: Boolean,
    ): Boolean {
        return try {
            val prevFont = g.font
            val prevHint = g.getRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING)
            val style = (if (bold) Font.BOLD else Font.PLAIN) or (if (italic) Font.ITALIC else Font.PLAIN)
            g.font = Font(Font.MONOSPACED, style, 8 * scale)
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.color = color
            awtStringDrawer(g, String(Character.toChars(cp)), x, y + 7 * scale)
            g.font = prevFont
            if (prevHint != null) g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, prevHint)
            true
        } catch (e: VirtualMachineError) {
            throw e
        } catch (_: Throwable) {
            // Headless Linux containers often lack fontconfig or system fonts (e.g. "Fontconfig head is null").
            // Latch the failure so subsequent glyphs skip AWT and draw the pixel missing-glyph box directly.
            awtFontsAvailable = false
            false
        }
    }

    private fun drawBitmapGlyph(
        g: Graphics2D,
        glyph: Glyph.Bitmap,
        x: Int,
        y: Int,
        scale: Int,
        color: Color,
        italic: Boolean,
    ) {
        val sheet = glyph.sheet
        val drawY = y + (7 - glyph.ascent) * scale
        if (glyph.cellH == glyph.height) {
            for (py in 0 until glyph.cellH) {
                val skew = if (italic) ((glyph.ascent - 1 - py) / 4) * scale else 0
                for (px in 0 until glyph.contentW) {
                    val argb = sheet.getRGB(glyph.srcX + px, glyph.srcY + py)
                    val alpha = (argb ushr 24) and 0xFF
                    if (alpha == 0) continue
                    g.color = multiplyColor(argb, alpha, color)
                    g.fillRect(x + px * scale + skew, drawY + py * scale, scale, scale)
                }
            }
            return
        }
        val ratio = glyph.height.toDouble() / glyph.cellH.toDouble()
        val outH = (glyph.height * scale).coerceAtLeast(1)
        val outW = (glyph.contentW * ratio * scale + 0.5).toInt().coerceAtLeast(1)
        for (oy in 0 until outH) {
            val sy = (oy * glyph.cellH) / outH
            val mcPy = oy / scale
            val skew = if (italic) ((glyph.ascent - 1 - mcPy) / 4) * scale else 0
            for (ox in 0 until outW) {
                val sx = (ox * glyph.contentW) / outW
                val argb = sheet.getRGB(glyph.srcX + sx, glyph.srcY + sy)
                val alpha = (argb ushr 24) and 0xFF
                if (alpha == 0) continue
                g.color = multiplyColor(argb, alpha, color)
                g.fillRect(x + ox + skew, drawY + oy, 1, 1)
            }
        }
    }

    private fun multiplyColor(argb: Int, alpha: Int, tint: Color): Color {
        if (argb == -1) return tint
        val r = (((argb ushr 16) and 0xFF) * tint.red) / 255
        val gr = (((argb ushr 8) and 0xFF) * tint.green) / 255
        val b = ((argb and 0xFF) * tint.blue) / 255
        val a = (alpha * tint.alpha) / 255
        return Color(r, gr, b, a)
    }

    companion object {
        const val DEFAULT_FONT = "minecraft:default"
        private const val SECTION = '\u00A7'
        private const val MAX_CUSTOM_FONTS = 64
        private const val MAX_COMPONENT_DEPTH = 16
        private const val MAX_FLATTEN_CHARS = 4096
        private const val MAX_TRANSLATE_ARGS = 32
        private const val MAX_TRANSLATE_ARG_CHARS = 512
        private const val MAX_SPACE_ADVANCE = 256
        private const val MAX_GLYPH_VERTICAL_PX = 64
        val NAMED_COMMON = Color(NamedTextColor.WHITE.value())
        private val LEGACY_COLORS: Map<Char, Color> = mapOf(
            '0' to Color(NamedTextColor.BLACK.value()),
            '1' to Color(NamedTextColor.DARK_BLUE.value()),
            '2' to Color(NamedTextColor.DARK_GREEN.value()),
            '3' to Color(NamedTextColor.DARK_AQUA.value()),
            '4' to Color(NamedTextColor.DARK_RED.value()),
            '5' to Color(NamedTextColor.DARK_PURPLE.value()),
            '6' to Color(NamedTextColor.GOLD.value()),
            '7' to Color(NamedTextColor.GRAY.value()),
            '8' to Color(NamedTextColor.DARK_GRAY.value()),
            '9' to Color(NamedTextColor.BLUE.value()),
            'a' to Color(NamedTextColor.GREEN.value()),
            'b' to Color(NamedTextColor.AQUA.value()),
            'c' to Color(NamedTextColor.RED.value()),
            'd' to Color(NamedTextColor.LIGHT_PURPLE.value()),
            'e' to Color(NamedTextColor.YELLOW.value()),
            'f' to Color(NamedTextColor.WHITE.value()),
        )

        private fun parseLegacyHex(text: String, start: Int): Color? {
            if (start + 13 >= text.length) return null
            var rgb = 0
            for (k in 0 until 6) {
                if (text[start + 2 + k * 2] != SECTION) return null
                val nibble = Character.digit(text[start + 3 + k * 2], 16)
                if (nibble < 0) return null
                rgb = (rgb shl 4) or nibble
            }
            return Color(rgb)
        }

        @Volatile
        internal var awtFontsAvailable: Boolean = true

        /** Builds a glyph map from a standalone 16x16 `ascii.png` sheet when no font JSON is present. */
        internal fun asciiGlyphs(sheet: BufferedImage): Map<Int, Glyph> {
            val cellW = sheet.width / 16
            val cellH = sheet.height / 16
            if (cellW <= 0 || cellH <= 0) return emptyMap()
            val scaleFactor = 8.0 / cellH.toDouble()
            val out = HashMap<Int, Glyph>(128)
            out[' '.code] = Glyph.Space(4)
            for (code in 33..126) {
                val col = code % 16
                val row = code / 16
                val srcX = col * cellW
                val srcY = row * cellH
                val contentW = measureContentWidth(sheet, srcX, srcY, cellW, cellH)
                val advance = (0.5 + contentW * scaleFactor).toInt() + 1
                out[code] = Glyph.Bitmap(sheet, srcX, srcY, cellW, cellH, contentW, height = 8, ascent = 7, advance = advance)
            }
            return out
        }

        internal fun measureContentWidth(sheet: BufferedImage, srcX: Int, srcY: Int, cellW: Int, cellH: Int): Int {
            for (px in (cellW - 1) downTo 0) for (py in 0 until cellH) {
                if ((sheet.getRGB(srcX + px, srcY + py) ushr 24) > 0) return px + 1
            }
            return 0
        }

        private fun isZeroWidthCodePoint(cp: Int): Boolean =
            cp < 0x20 ||
                cp == 0x00AD ||
                cp == 0x200B ||
                cp == 0x200C ||
                cp == 0x200D ||
                cp == 0xFEFF ||
                cp in 0xFE00..0xFE0F ||
                Character.getType(cp) == Character.FORMAT.toInt()

        private fun isWhitespaceCodePoint(cp: Int): Boolean =
            cp == 0x20 ||
                cp == 0x00A0 ||
                cp in 0x2000..0x200A ||
                cp == 0x202F ||
                cp == 0x205F ||
                cp == 0x3000
    }
}
