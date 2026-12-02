package com.subhashh.lumen.data.edit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.util.Base64
import kotlin.math.max
import kotlin.math.min

/** The fonts text on photos can use: eight, shipped in the app (assets/fonts, OFL or Apache 2.0). */
enum class TextFont(val file: String, val weight: Int?) {
    Classic("InstrumentSans.ttf", 600),
    Strong("BebasNeue.ttf", null),
    Typewriter("CourierPrime-Bold.ttf", null),
    Neon("Pacifico.ttf", null),
    Handwriting("Caveat.ttf", 600),
    Serif("PlayfairDisplay.ttf", 600),
    Bubbly("Fredoka.ttf", 600),
    Marker("PermanentMarker.ttf", null),
}

/**
 * How the text sits on the photo: plain, with a soft shadow, on a box of its colour (the text
 * then black or white, whichever reads), or on a see-through dark box.
 */
enum class TextStyle { Plain, Shadow, Box, SoftBox }

enum class TextAlign { Left, Center, Right }

/**
 * Text on the photo, as Instagram and TikTok place it: over the finished picture (after crop and
 * Fit), so [x] and [y] (its centre) are fractions of the saved picture, [size] is the letters'
 * size as a fraction of the picture's shorter side, and [rotation] is degrees clockwise.
 */
data class TextOverlay(
    val text: String,
    val font: TextFont = TextFont.Classic,
    val color: Int = White,
    val style: TextStyle = TextStyle.Plain,
    val align: TextAlign = TextAlign.Center,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val size: Float = DefaultSize,
    val rotation: Float = 0f,
) {
    fun encode(): String = listOf(
        Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray(Charsets.UTF_8)),
        font.name, "%08x".format(color), style.name, align.name, x, y, size, rotation,
    ).joinToString(":")

    companion object {
        const val White = 0xFFFFFFFF.toInt()
        const val DefaultSize = 0.09f
        const val MinSize = 0.02f
        const val MaxSize = 0.4f
        /** As many as a recipe keeps. */
        const val Max = 30
        /** The longest text kept, in characters. */
        const val MaxLength = 500

        fun decode(encoded: String): TextOverlay? = runCatching {
            val p = encoded.split(":")
            if (p.size != 9) return null
            val numbers = p.subList(5, 9).map { it.toFloat().takeIf(Float::isFinite) ?: return null }
            TextOverlay(
                text = clip(String(Base64.getUrlDecoder().decode(p[0]), Charsets.UTF_8)),
                font = TextFont.valueOf(p[1]),
                color = p[2].toLong(16).toInt(),
                style = TextStyle.valueOf(p[3]),
                align = TextAlign.valueOf(p[4]),
                x = numbers[0].coerceIn(-0.5f, 1.5f),
                y = numbers[1].coerceIn(-0.5f, 1.5f),
                size = numbers[2].coerceIn(MinSize, MaxSize),
                rotation = numbers[3] % 360f,
            )
        }.getOrNull()

        /** [text] cut to [MaxLength] characters, never through the middle of an emoji. */
        fun clip(text: String): String {
            if (text.length <= MaxLength) return text
            val end = if (Character.isHighSurrogate(text[MaxLength - 1])) MaxLength - 1 else MaxLength
            return text.substring(0, end)
        }

        /** Black or white text on a box of [color], whichever reads better. */
        fun onColor(color: Int): Int {
            val r = (color shr 16) and 0xFF
            val g = (color shr 8) and 0xFF
            val b = color and 0xFF
            return if (0.2126 * r + 0.7152 * g + 0.0722 * b > 160) 0xFF000000.toInt() else White
        }
    }
}

/**
 * Draws [TextOverlay]s: the editor's preview and the saved photo go through the same code, so the
 * text lands in the same place at any size.
 */
object TextOverlays {
    private val cache = HashMap<TextFont, Typeface>()

    fun typeface(context: Context, font: TextFont): Typeface = synchronized(cache) {
        cache.getOrPut(font) {
            runCatching {
                Typeface.Builder(context.assets, "fonts/${font.file}")
                    .apply { font.weight?.let { setFontVariationSettings("'wght' $it") } }
                    .build()
            }.getOrNull() ?: Typeface.DEFAULT_BOLD
        }
    }

    /** [overlay] laid out for a [width]×[height] picture (not yet placed or turned). */
    fun layout(context: Context, overlay: TextOverlay, width: Int, height: Int): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = typeface(context, overlay.font)
            textSize = max(1f, overlay.size * min(width, height))
            color = when (overlay.style) {
                TextStyle.Box -> TextOverlay.onColor(overlay.color)
                else -> overlay.color or 0xFF000000.toInt()
            }
            if (overlay.style == TextStyle.Shadow) setShadowLayer(textSize * 0.12f, 0f, textSize * 0.04f, 0x99000000.toInt())
        }
        val text = overlay.text.ifEmpty { " " }
        // At most most of the picture's width, as narrow as its longest line.
        val widest = text.lines().maxOf { paint.measureText(it) }.toInt() + 1
        val wrap = max(1, min(widest, (width * 0.9f).toInt()))
        val alignment = when (overlay.align) {
            TextAlign.Left -> Layout.Alignment.ALIGN_NORMAL
            TextAlign.Center -> Layout.Alignment.ALIGN_CENTER
            TextAlign.Right -> Layout.Alignment.ALIGN_OPPOSITE
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, wrap).setAlignment(alignment).setIncludePad(false).build()
    }

    /** Padding around the text inside its box, as a share of the letters' size. */
    private const val BoxPadding = 0.28f

    /** [overlay]'s size on a [width]×[height] picture, box included: width, height in pixels. */
    fun bounds(context: Context, overlay: TextOverlay, width: Int, height: Int): Pair<Float, Float> {
        val layout = layout(context, overlay, width, height)
        val pad = BoxPadding * layout.paint.textSize
        return (layout.width + 2 * pad) to (layout.height + 2 * pad)
    }

    /** Draws [overlays] over a [width]×[height] picture on [canvas] (its top-left at 0, 0). */
    fun draw(context: Context, canvas: Canvas, overlays: List<TextOverlay>, width: Int, height: Int) {
        for (overlay in overlays) {
            if (overlay.text.isBlank()) continue
            val layout = layout(context, overlay, width, height)
            canvas.save()
            canvas.translate(overlay.x * width, overlay.y * height)
            canvas.rotate(overlay.rotation)
            canvas.translate(-layout.width / 2f, -layout.height / 2f)
            val textSize = layout.paint.textSize
            if (overlay.style == TextStyle.Box || overlay.style == TextStyle.SoftBox) {
                val pad = BoxPadding * textSize
                val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (overlay.style == TextStyle.Box) overlay.color or 0xFF000000.toInt() else 0x8C000000.toInt()
                }
                // A box behind each line, as Instagram draws it.
                for (line in 0 until layout.lineCount) {
                    val left = layout.getLineLeft(line)
                    val right = layout.getLineRight(line)
                    if (right - left < 1f) continue
                    val rect = RectF(left - pad, layout.getLineTop(line) - pad * 0.5f, right + pad, layout.getLineBottom(line) + pad * 0.5f)
                    canvas.drawRoundRect(rect, pad, pad, fill)
                }
            }
            layout.draw(canvas)
            canvas.restore()
        }
    }
}
