package com.subhashh.lumen.data.edit

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Everything the photo editor changes, as numbers: nothing here touches pixels, so the preview and
 * the saved file are drawn from the same description and always match.
 *
 * The photo is flipped, then turned by quarter turns, then straightened. Straightening turns it
 * about its centre and zooms in just enough that no empty corner shows; what is left is the
 * *frame*. [crop] is the part of the frame that is kept.
 */
data class PhotoEdit(
    /** Clockwise quarter turns, 0 to 3. */
    val quarterTurns: Int = 0,
    /** Mirrored left to right, before the turns. */
    val flipped: Boolean = false,
    /** Degrees clockwise, between -[MaxStraighten] and [MaxStraighten]. */
    val straighten: Float = 0f,
    val crop: CropRect = CropRect.Full,
    /** Only the ones that were moved. */
    val adjustments: Map<Adjustment, Float> = emptyMap(),
    val filter: PhotoFilter = PhotoFilter.None,
    /** How much of the filter, 0 to 1. */
    val filterStrength: Float = 1f,
    /** Colour Mixer: hue, saturation and luminance per colour band, -1 to 1; only the moved ones. */
    val mixer: Map<MixerKey, Float> = emptyMap(),
    /** Point curves per channel, sorted by x; a channel left straight isn't here. */
    val curves: Map<CurveChannel, List<CurvePoint>> = emptyMap(),
    /** Fit: the cropped photo on a canvas of a set shape, the rest filled; null for none. */
    val padding: Padding? = null,
    /** Parts of the photo with sliders of their own, at most [EditMask.Max]. */
    val masks: List<EditMask> = emptyList(),
    /** Faces, text and areas covered for sharing, at most [Redaction.Max]; saved as a copy only. */
    val redactions: List<Redaction> = emptyList(),
    /** Text over the finished picture, at most [TextOverlay.Max]. */
    val texts: List<TextOverlay> = emptyList(),
) {
    val isRedacted: Boolean get() = redactions.isNotEmpty()

    val isUnchanged: Boolean get() = this == PhotoEdit()

    fun level(adjustment: Adjustment): Float = adjustments[adjustment] ?: 0f

    fun with(adjustment: Adjustment, value: Float): PhotoEdit {
        val clamped = value.coerceIn(adjustment.min, 1f)
        return copy(adjustments = if (clamped == 0f) adjustments - adjustment else adjustments + (adjustment to clamped))
    }

    fun level(key: MixerKey): Float = mixer[key] ?: 0f

    fun with(key: MixerKey, value: Float): PhotoEdit {
        val clamped = value.coerceIn(-1f, 1f)
        return copy(mixer = if (clamped == 0f) mixer - key else mixer + (key to clamped))
    }

    /** [channel]'s curve, ends included; a straight line when it was never moved. */
    fun curve(channel: CurveChannel): List<CurvePoint> = curves[channel] ?: ToneCurve.Straight

    /** [channel]'s curve set to [points] (sorted here); a straight line is forgotten. */
    fun with(channel: CurveChannel, points: List<CurvePoint>): PhotoEdit {
        val sorted = points.map { CurvePoint(it.x.coerceIn(0f, 1f), it.y.coerceIn(0f, 1f)) }.sortedBy { it.x }
        return copy(curves = if (ToneCurve.isStraight(sorted)) curves - channel else curves + (channel to sorted))
    }

    /** A quarter turn to the left of what is on screen; the crop turns with it. */
    fun rotatedLeft(): PhotoEdit = copy(
        quarterTurns = (quarterTurns + 3) % 4,
        crop = CropRect(crop.top, 1f - crop.right, crop.bottom, 1f - crop.left),
    )

    /** What is on screen, mirrored left to right. A flip undoes the turns' direction, so they swap. */
    fun flippedHorizontally(): PhotoEdit = copy(
        flipped = !flipped,
        quarterTurns = (4 - quarterTurns) % 4,
        straighten = -straighten,
        crop = CropRect(1f - crop.right, crop.top, 1f - crop.left, crop.bottom),
    )

    /** How much straightening zooms in, for a turned photo [width] by [height]. 1 when level. */
    fun straightenScale(width: Float, height: Float): Float {
        if (straighten == 0f || width <= 0f || height <= 0f) return 1f
        val angle = Math.toRadians(abs(straighten).toDouble())
        return (cos(angle) + max(width / height, height / width) * sin(angle)).toFloat()
    }

    /** The frame's size in the source's pixels, for a source [sourceWidth] by [sourceHeight]. */
    fun frameSize(sourceWidth: Float, sourceHeight: Float): Pair<Float, Float> {
        val turned = quarterTurns % 2 == 1
        val width = if (turned) sourceHeight else sourceWidth
        val height = if (turned) sourceWidth else sourceHeight
        val scale = straightenScale(width, height)
        return width / scale to height / scale
    }

    /** The cropped photo's size (without [padding]'s canvas): the crop at the source's own sharpness, never enlarged. */
    fun outputSize(sourceWidth: Int, sourceHeight: Int): Pair<Int, Int> {
        val (width, height) = frameSize(sourceWidth.toFloat(), sourceHeight.toFloat())
        return max(1, (crop.width * width).roundToInt()) to max(1, (crop.height * height).roundToInt())
    }

    /**
     * The look's colour change as a 4×5 matrix (Android's layout: red, green, blue and alpha rows,
     * the fifth column added on a 0–255 scale), applied after the sliders, curves and mixer
     * ([EditColor]); null when there's none. Only the older Brightness slider now; filters are
     * colour tables ([Looks]).
     */
    fun colorMatrix(): FloatArray? {
        if (Adjustment.entries.none { it.inMatrix && level(it) != 0f }) return null
        var matrix = Identity
        fun then(next: FloatArray) { matrix = concat(next, matrix) }
        level(Adjustment.Brightness).let { if (it != 0f) then(offset(it * 64f)) }
        return matrix
    }

    /**
     * Only the colours: no turn, flip, straightening, crop or masks (for presets and pasting onto
     * other photos; a preset tapped on keeps the photo's own masks).
     */
    fun colorsOnly(): PhotoEdit = PhotoEdit(adjustments = adjustments, filter = filter, filterStrength = filterStrength, mixer = mixer, curves = curves)

    /** [other]'s colours on this edit's geometry. */
    fun withColorsOf(other: PhotoEdit): PhotoEdit = copy(
        adjustments = other.adjustments, filter = other.filter, filterStrength = other.filterStrength,
        mixer = other.mixer, curves = other.curves,
    )

    /**
     * The edit as one line of text, for keeping it when Android recreates the screen (dark mode
     * switched, font size changed). [decode] reads it back.
     */
    fun encode(): String = listOf(
        "7",
        quarterTurns.toString(),
        if (flipped) "1" else "0",
        straighten.toString(),
        listOf(crop.left, crop.top, crop.right, crop.bottom).joinToString(","),
        filter.name,
        adjustments.entries.joinToString(",") { (adjustment, value) -> "${adjustment.name}=$value" },
        mixer.entries.joinToString(",") { (key, value) -> "${key.band.name}.${key.channel.name}=$value" },
        curves.entries.joinToString(";") { (channel, points) -> "${channel.name}:" + points.joinToString(" ") { "${it.x},${it.y}" } },
        filterStrength.toString(),
        padding?.encode().orEmpty(),
        masks.joinToString("/") { it.encode() },
        redactions.joinToString("/") { it.encode() },
        texts.joinToString("/") { it.encode() },
    ).joinToString("|")

    companion object {
        const val MaxStraighten = 45f

        /** An edit from [encode] (this version or the first); null if [text] isn't one. */
        fun decode(text: String): PhotoEdit? = runCatching {
            val parts = text.split("|")
            val known = (parts.size == 7 && parts[0] == "1") || (parts.size == 9 && parts[0] == "2") || (parts.size == 10 && parts[0] == "3") || (parts.size == 11 && parts[0] == "4") || (parts.size == 12 && parts[0] == "5") || (parts.size == 13 && parts[0] == "6") || (parts.size == 14 && parts[0] == "7")
            if (!known) return null
            val crop = parts[4].split(",").map { it.toFloat() }
            PhotoEdit(
                quarterTurns = parts[1].toInt().mod(4),
                flipped = parts[2] == "1",
                straighten = parts[3].toFloat().coerceIn(-MaxStraighten, MaxStraighten),
                crop = CropRect(crop[0], crop[1], crop[2], crop[3]),
                adjustments = if (parts[6].isEmpty()) emptyMap() else parts[6].split(",").associate { entry ->
                    val (name, value) = entry.split("=")
                    val adjustment = Adjustment.valueOf(name)
                    adjustment to value.toFloat().coerceIn(adjustment.min, 1f)
                },
                filter = PhotoFilter.named(parts[5]),
                filterStrength = if (parts.size >= 10) parts[9].toFloat().coerceIn(0f, 1f) else 1f,
                padding = if (parts.size >= 11 && parts[10].isNotEmpty()) Padding.decode(parts[10]) else null,
                masks = if (parts.size >= 12 && parts[11].isNotEmpty()) parts[11].split("/").mapNotNull(EditMask::decode).take(EditMask.Max) else emptyList(),
                redactions = if (parts.size >= 13 && parts[12].isNotEmpty()) parts[12].split("/").mapNotNull(Redaction::decode).take(Redaction.Max) else emptyList(),
                texts = if (parts.size >= 14 && parts[13].isNotEmpty()) parts[13].split("/").mapNotNull(TextOverlay::decode).take(TextOverlay.Max) else emptyList(),
                mixer = if (parts.size < 9 || parts[7].isEmpty()) emptyMap() else parts[7].split(",").associate { entry ->
                    val (name, value) = entry.split("=")
                    val (band, channel) = name.split(".")
                    MixerKey(ColorBand.valueOf(band), MixerChannel.valueOf(channel)) to value.toFloat().coerceIn(-1f, 1f)
                },
                curves = if (parts.size < 9 || parts[8].isEmpty()) emptyMap() else parts[8].split(";").associate { entry ->
                    val (channel, points) = entry.split(":")
                    CurveChannel.valueOf(channel) to points.split(" ").map { point ->
                        val (x, y) = point.split(",").map { it.toFloat().coerceIn(0f, 1f) }
                        CurvePoint(x, y)
                    }.sortedBy { it.x }
                },
            )
        }.getOrNull()

        private val Identity = floatArrayOf(
            1f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )

        internal fun gain(red: Float, green: Float = red, blue: Float = red) = floatArrayOf(
            red, 0f, 0f, 0f, 0f,
            0f, green, 0f, 0f, 0f,
            0f, 0f, blue, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )

        internal fun offset(amount: Float) = floatArrayOf(
            1f, 0f, 0f, 0f, amount,
            0f, 1f, 0f, 0f, amount,
            0f, 0f, 1f, 0f, amount,
            0f, 0f, 0f, 1f, 0f,
        )

        /** Stretches away from (or squeezes towards) mid grey. */
        internal fun contrast(scale: Float): FloatArray {
            val shift = 127.5f * (1f - scale)
            return floatArrayOf(
                scale, 0f, 0f, 0f, shift,
                0f, scale, 0f, 0f, shift,
                0f, 0f, scale, 0f, shift,
                0f, 0f, 0f, 1f, 0f,
            )
        }

        /** 0 is grey, 1 leaves colours alone, more is stronger. Rec. 709 brightness weights. */
        internal fun saturation(amount: Float): FloatArray {
            val r = 0.2126f * (1f - amount)
            val g = 0.7152f * (1f - amount)
            val b = 0.0722f * (1f - amount)
            return floatArrayOf(
                r + amount, g, b, 0f, 0f,
                r, g + amount, b, 0f, 0f,
                r, g, b + amount, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            )
        }

        /** The matrix that does [first], then [second]. */
        internal fun concat(second: FloatArray, first: FloatArray): FloatArray {
            val out = FloatArray(20)
            for (row in 0 until 4) {
                for (column in 0 until 5) {
                    var sum = 0f
                    for (k in 0 until 4) sum += second[row * 5 + k] * first[k * 5 + column]
                    if (column == 4) sum += second[row * 5 + 4]
                    out[row * 5 + column] = sum
                }
            }
            return out
        }
    }
}

/**
 * The sliders. All run -1 to 1 with 0 as "unchanged", except those whose [min] is 0. What each
 * does is in [EditColor] (and the GPU shader that mirrors it).
 */
enum class Adjustment(val min: Float = -1f, /** Part of [PhotoEdit.colorMatrix]; the rest are in [EditColor]. */ val inMatrix: Boolean = false) {
    // Light
    Exposure, Brilliance, Highlights, Shadows, Contrast, Whites, Blacks,
    /** From the first editor; no slider now, but edits saved with it still open as they were. */
    Brightness(inMatrix = true),
    // Colour (Warmth is shown as Temperature)
    Warmth, Tint, Vibrance, Saturation,
    // Detail
    Clarity, Texture, Sharpen(min = 0f), NoiseReduction(min = 0f),
    // Effects
    Vignette(min = 0f), Grain(min = 0f), GrainSize(min = 0f),
}

/** The sliders grouped as the editor shows them, in order. */
enum class AdjustGroup(val adjustments: List<Adjustment>) {
    Light(listOf(Adjustment.Exposure, Adjustment.Brilliance, Adjustment.Highlights, Adjustment.Shadows, Adjustment.Contrast, Adjustment.Whites, Adjustment.Blacks)),
    Colour(listOf(Adjustment.Warmth, Adjustment.Tint, Adjustment.Vibrance, Adjustment.Saturation)),
    Detail(listOf(Adjustment.Clarity, Adjustment.Texture, Adjustment.Sharpen, Adjustment.NoiseReduction)),
    Effects(listOf(Adjustment.Vignette, Adjustment.Grain, Adjustment.GrainSize)),
}

/** The Colour Mixer's bands, by the hue they centre on (degrees). */
enum class ColorBand(val hue: Float) {
    Red(0f), Orange(30f), Yellow(60f), Green(120f), Aqua(180f), Blue(240f), Purple(270f), Magenta(300f),
}

enum class MixerChannel { Hue, Saturation, Luminance }

data class MixerKey(val band: ColorBand, val channel: MixerChannel)

/** Rgb moves all three channels together, before each one's own curve. */
enum class CurveChannel { Rgb, Red, Green, Blue }

/** A point on a curve: input [x] to output [y], both 0 to 1 (sRGB-encoded values). */
data class CurvePoint(val x: Float, val y: Float)

/** One-tap looks: each a colour table ([Looks]) applied last, at [PhotoEdit.filterStrength]. */
enum class PhotoFilter {
    None, Vivid, VividWarm, VividCool, Dramatic, Film, Portrait, Cinema, Fade, Golden, Mono, Noir, Sepia;

    companion object {
        /** A filter by its saved name; the first editor's Warm and Cool open as their nearest. */
        fun named(name: String): PhotoFilter = when (name) {
            "Warm" -> Golden
            "Cool" -> VividCool
            else -> entries.firstOrNull { it.name == name } ?: None
        }
    }
}

/** Where a drag on the crop box started. */
enum class CropHandle(val left: Boolean = false, val top: Boolean = false, val right: Boolean = false, val bottom: Boolean = false) {
    TopLeft(left = true, top = true), TopRight(top = true, right = true),
    BottomLeft(left = true, bottom = true), BottomRight(right = true, bottom = true),
    Left(left = true), Top(top = true), Right(right = true), Bottom(bottom = true),
    /** Inside the box: it moves whole. */
    Move;

    val isCorner: Boolean get() = (left || right) && (top || bottom)
}

/** A box inside the frame, each side as a fraction (0 to 1) of the frame's width or height. */
data class CropRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    /**
     * This box after [handle] was dragged by ([dx], [dy]) fractions of the frame. It never leaves
     * the frame or gets smaller than [minSize]. With [aspect] (width over height, in these
     * fractions) the shape is kept: a corner grows from the opposite corner, a side from the
     * middle of the opposite side.
     */
    fun dragged(handle: CropHandle, dx: Float, dy: Float, aspect: Float? = null, minSize: Float = 0.08f): CropRect {
        if (handle == CropHandle.Move) {
            val x = dx.coerceIn(-left, 1f - right)
            val y = dy.coerceIn(-top, 1f - bottom)
            return CropRect(left + x, top + y, right + x, bottom + y)
        }
        if (aspect == null) {
            return CropRect(
                left = if (handle.left) (left + dx).coerceIn(0f, right - minSize) else left,
                top = if (handle.top) (top + dy).coerceIn(0f, bottom - minSize) else top,
                right = if (handle.right) (right + dx).coerceIn(left + minSize, 1f) else right,
                bottom = if (handle.bottom) (bottom + dy).coerceIn(top + minSize, 1f) else bottom,
            )
        }
        // Smallest allowed box of this shape; never bigger than the frame can hold.
        val minWidth = min(max(minSize, minSize * aspect), min(1f, aspect))
        if (handle.isCorner) {
            val anchorX = if (handle.left) right else left
            val anchorY = if (handle.top) bottom else top
            val roomX = if (handle.left) anchorX else 1f - anchorX
            val roomY = if (handle.top) anchorY else 1f - anchorY
            val wantedWidth = if (handle.left) width - dx else width + dx
            val wantedHeight = if (handle.top) height - dy else height + dy
            // Follows whichever way the finger went further.
            val w = max(wantedWidth, wantedHeight * aspect)
                .coerceAtLeast(minWidth)
                .coerceAtMost(min(roomX, roomY * aspect))
            val h = w / aspect
            return CropRect(
                left = if (handle.left) anchorX - w else anchorX,
                top = if (handle.top) anchorY - h else anchorY,
                right = if (handle.left) anchorX else anchorX + w,
                bottom = if (handle.top) anchorY else anchorY + h,
            )
        }
        return if (handle.left || handle.right) {
            val anchorX = if (handle.left) right else left
            val roomX = if (handle.left) anchorX else 1f - anchorX
            val middle = (top + bottom) / 2f
            val w = (if (handle.left) width - dx else width + dx)
                .coerceAtLeast(minWidth)
                .coerceAtMost(min(roomX, 2f * min(middle, 1f - middle) * aspect))
            val h = w / aspect
            CropRect(if (handle.left) anchorX - w else anchorX, middle - h / 2f, if (handle.left) anchorX else anchorX + w, middle + h / 2f)
        } else {
            val anchorY = if (handle.top) bottom else top
            val roomY = if (handle.top) anchorY else 1f - anchorY
            val middle = (left + right) / 2f
            val h = (if (handle.top) height - dy else height + dy)
                .coerceAtLeast(minWidth / aspect)
                .coerceAtMost(min(roomY, 2f * min(middle, 1f - middle) / aspect))
            val w = h * aspect
            CropRect(middle - w / 2f, if (handle.top) anchorY - h else anchorY, middle + w / 2f, if (handle.top) anchorY else anchorY + h)
        }
    }

    companion object {
        val Full = CropRect(0f, 0f, 1f, 1f)

        /** The biggest box of [aspect] (width over height, in frame fractions), in the middle. */
        fun centered(aspect: Float): CropRect {
            val width = min(1f, aspect)
            val height = width / aspect
            return CropRect(0.5f - width / 2f, 0.5f - height / 2f, 0.5f + width / 2f, 0.5f + height / 2f)
        }
    }
}

/** The shapes offered under Crop. [ratio] is the longer side over the shorter; null is any shape. */
enum class CropShape(val ratio: Float?) {
    Free(null), Original(null), Square(1f), FourThree(4f / 3f), ThreeTwo(3f / 2f), SixteenNine(16f / 9f);

    /**
     * The shape as width over height in frame fractions, for a frame [frameWidth] by [frameHeight]
     * (any unit). Tall frames get the tall version (3:4 for 4:3), like the photo itself.
     */
    fun aspect(frameWidth: Float, frameHeight: Float, tall: Boolean = frameHeight > frameWidth): Float? = when (this) {
        Free -> null
        Original -> 1f
        else -> {
            val pixels = if (tall) 1f / ratio!! else ratio!!
            pixels * frameHeight / frameWidth
        }
    }
}
