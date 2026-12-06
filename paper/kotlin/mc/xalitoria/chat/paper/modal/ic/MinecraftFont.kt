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

/**
 * Renders Adventure [Component] lines in Minecraft's pixel font using `assets/minecraft/textures/font/ascii.png`,
 * with a crisp Java2D fallback for non-ASCII characters (and when vanilla assets have not loaded yet).
 */
class MinecraftFont(
    private val asciiSheet: BufferedImage?,
    private val translator: (String, List<String>) -> String = { key, _ -> key },
) {
    private val cellSize: Int = asciiSheet?.let { it.width / 16 } ?: 8
    private val glyphWidths: IntArray = IntArray(256) { index -> measureAsciiGlyph(index) }

    /** Contiguous span of characters sharing a single color and decoration style for bitmap rendering. */
    data class StyledRun(
        val text: String,
        val color: Color,
        val bold: Boolean,
        val italic: Boolean,
        val underlined: Boolean,
        val strikethrough: Boolean,
    )

    /** Flattens a [Component] tree into styled text runs, resolving [TranslatableComponent]s via [translator]. */
    fun flatten(component: Component, defaultColor: Color = Color.WHITE): List<StyledRun> {
        val runs = mutableListOf<StyledRun>()
        collect(component, Style.empty(), defaultColor, runs)
        return runs
    }

    /** Flattens a [Component] to plain English text using the same translation table. */
    fun plainText(component: Component): String = flatten(component).joinToString("") { it.text }

    /** Pixel width of [component] at [scale] (1 = vanilla 8px glyph height). */
    fun measure(component: Component, scale: Int = 2, defaultColor: Color = Color.WHITE): Int =
        measureRuns(flatten(component, defaultColor), scale)

    fun measureRuns(runs: List<StyledRun>, scale: Int = 2): Int {
        var total = 0
        for (run in runs) {
            for (ch in run.text) {
                total += charAdvance(ch, run.bold) * scale
            }
        }
        return total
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
        for (run in runs) {
            val shadowColor = Color(run.color.red / 4, run.color.green / 4, run.color.blue / 4, run.color.alpha)
            val runStart = cursorX
            for (ch in run.text) {
                val adv = charAdvance(ch, run.bold) * scale
                if (ch != ' ') {
                    if (shadow) drawChar(g, ch, cursorX + scale, y + scale, scale, shadowColor, run.bold, run.italic)
                    drawChar(g, ch, cursorX, y, scale, run.color, run.bold, run.italic)
                }
                cursorX += adv
            }
            val span = cursorX - runStart
            if (span > 0) {
                if (run.underlined) {
                    if (shadow) {
                        g.color = shadowColor
                        g.fillRect(runStart + scale, y + 8 * scale + scale, span, scale)
                    }
                    g.color = run.color
                    g.fillRect(runStart, y + 8 * scale, span, scale)
                }
                if (run.strikethrough) {
                    if (shadow) {
                        g.color = shadowColor
                        g.fillRect(runStart + scale, y + 3 * scale + scale, span, scale)
                    }
                    g.color = run.color
                    g.fillRect(runStart, y + 3 * scale, span, scale)
                }
            }
        }
        return cursorX - x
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
            if (current.isNotEmpty()) {
                lines.add([StyledRun(current.toString(), defaultColor, bold = false, italic = false, underlined = false, strikethrough = false)])
            }
        }
        return lines
    }

    private fun collect(component: Component, inherited: Style, defaultColor: Color, out: MutableList<StyledRun>) {
        val style = component.style().merge(inherited, Style.Merge.Strategy.IF_ABSENT_ON_TARGET)
        val color = style.color()?.let { Color(it.value()) } ?: defaultColor
        val bold = style.decoration(TextDecoration.BOLD) == TextDecoration.State.TRUE
        val italic = style.decoration(TextDecoration.ITALIC) == TextDecoration.State.TRUE
        val underlined = style.decoration(TextDecoration.UNDERLINED) == TextDecoration.State.TRUE
        val strikethrough = style.decoration(TextDecoration.STRIKETHROUGH) == TextDecoration.State.TRUE

        val text = when (component) {
            is TextComponent -> component.content()
            is TranslatableComponent -> {
                val args = component.arguments().map { plainText(it.asComponent()) }
                val translated = translator(component.key(), args)
                if (translated == component.key() && component.fallback() != null) component.fallback()!! else translated
            }
            else -> ""
        }
        if (text.isNotEmpty()) {
            out.add(StyledRun(text, color, bold, italic, underlined, strikethrough))
        }
        for (child in component.children()) {
            collect(child, style, defaultColor, out)
        }
    }

    private fun charAdvance(ch: Char, bold: Boolean): Int {
        if (ch == ' ') return 4
        val code = ch.code
        val base = if (asciiSheet != null && code in 32..126) glyphWidths[code] + 1 else 6
        return if (bold) base + 1 else base
    }

    private fun drawChar(
        g: Graphics2D,
        ch: Char,
        x: Int,
        y: Int,
        scale: Int,
        color: Color,
        bold: Boolean,
        italic: Boolean,
    ) {
        val sheet = asciiSheet
        val code = ch.code
        if (sheet != null && code in 32..126) {
            drawBitmapGlyph(g, sheet, code, x, y, scale, color, italic)
            if (bold) drawBitmapGlyph(g, sheet, code, x + scale, y, scale, color, italic)
            return
        }
        // Fallback for non-ASCII characters (stars, symbols, accented Unicode) or before assets load.
        val prevFont = g.font
        val prevHint = g.getRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING)
        val style = (if (bold) Font.BOLD else Font.PLAIN) or (if (italic) Font.ITALIC else Font.PLAIN)
        g.font = Font(Font.MONOSPACED, style, 8 * scale)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = color
        g.drawString(ch.toString(), x, y + 7 * scale)
        g.font = prevFont
        if (prevHint != null) g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, prevHint)
    }

    private fun drawBitmapGlyph(
        g: Graphics2D,
        sheet: BufferedImage,
        code: Int,
        x: Int,
        y: Int,
        scale: Int,
        color: Color,
        italic: Boolean,
    ) {
        val col = code % 16
        val row = code / 16
        val srcX = col * cellSize
        val srcY = row * cellSize
        val step = (cellSize / 8).coerceAtLeast(1)
        g.color = color
        for (py in 0 until 8) {
            val skew = if (italic) ((7 - py) / 4) * scale else 0
            for (px in 0 until 8) {
                val argb = sheet.getRGB(srcX + px * step, srcY + py * step)
                if ((argb ushr 24) > 127) {
                    g.fillRect(x + px * scale + skew, y + py * scale, scale, scale)
                }
            }
        }
    }

    private fun measureAsciiGlyph(code: Int): Int {
        val sheet = asciiSheet ?: return 5
        if (code !in 32..126) return 5
        if (code == 32) return 3
        val col = code % 16
        val row = code / 16
        val srcX = col * cellSize
        val srcY = row * cellSize
        val step = (cellSize / 8).coerceAtLeast(1)
        for (px in 7 downTo 0) {
            for (py in 0 until 8) {
                if ((sheet.getRGB(srcX + px * step, srcY + py * step) ushr 24) > 127) {
                    return px + 1
                }
            }
        }
        return 3
    }

    companion object {
        val NAMED_COMMON = Color(NamedTextColor.WHITE.value())
    }
}
