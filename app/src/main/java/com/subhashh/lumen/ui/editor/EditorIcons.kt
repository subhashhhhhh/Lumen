package com.subhashh.lumen.ui.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import com.subhashh.lumen.data.edit.Adjustment

/**
 * The photo editor's own icons, drawn in code (DESIGN.md: hand-drawn where a Fluent glyph doesn't
 * fit): round-capped strokes on a 24 grid, as in the approved mockups. [Icon] tints them.
 */
internal object EditorIcons {
    val Crop by stroke("M7 3v14h14M3 7h14v14")
    val Fit by stroke("M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM7.5 8h9v8h-9z")
    val Light by stroke("M12 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8M12 2.5v2.2M12 19.3v2.2M2.5 12h2.2M19.3 12h2.2M5.3 5.3l1.6 1.6M17.1 17.1l1.6 1.6M5.3 18.7l1.6-1.6M17.1 6.9l1.6-1.6")
    val Colour by stroke("M12 3.5c3.4 3.9 6 7.1 6 10.2a6 6 0 0 1-12 0c0-3.1 2.6-6.3 6-10.2z")
    val Curves by stroke("M7 3.5h10a3.5 3.5 0 0 1 3.5 3.5v10a3.5 3.5 0 0 1-3.5 3.5H7a3.5 3.5 0 0 1-3.5-3.5V7A3.5 3.5 0 0 1 7 3.5zM6.5 17.5c4.5 0 5-11 11-11")
    val Detail by stroke("M12 4l8.5 15.5h-17zM12 10v4.5")
    val Effects by stroke("M7 4.5h10a3.5 3.5 0 0 1 3.5 3.5v8a3.5 3.5 0 0 1-3.5 3.5H7a3.5 3.5 0 0 1-3.5-3.5V8A3.5 3.5 0 0 1 7 4.5zM12 8a5 4 0 1 0 0 8a5 4 0 1 0 0-8")
    val Filters by stroke("M9 5a5 5 0 1 0 0 10a5 5 0 1 0 0-10M15 5a5 5 0 1 0 0 10a5 5 0 1 0 0-10M12 10a5 5 0 1 0 0 10a5 5 0 1 0 0-10")
    val Close by stroke("M6.5 6.5l11 11M17.5 6.5l-11 11")
    val Check by stroke("M5.5 12.5l4.2 4.2L18.5 7.5", width = 2f)
    val Undo by stroke("M9 13.5L4.5 9L9 4.5M4.5 9h10a5 5 0 0 1 0 10H11")
    val Redo by stroke("M15 13.5L19.5 9L15 4.5M19.5 9h-10a5 5 0 0 0 0 10H13")
    val Compare by stroke("M6.5 4.5h11a3 3 0 0 1 3 3v9a3 3 0 0 1-3 3h-11a3 3 0 0 1-3-3v-9a3 3 0 0 1 3-3zM12 2.5v19")
    val Auto by stroke("M12 3.5l1.9 5l5 1.9l-5 1.9l-1.9 5l-1.9-5l-5-1.9l5-1.9zM18.5 15.5l0.7 1.8l1.8 0.7l-1.8 0.7l-0.7 1.8l-0.7-1.8l-1.8-0.7l1.8-0.7z")
    val Mixer by stroke("M12 3.5a8.5 8.5 0 1 0 0 17c1.2 0 1.8-0.8 1.8-1.7c0-1.3-1.1-1.7-1.1-2.8c0-1 0.8-1.6 1.8-1.6h2.4c2 0 3.6-1.6 3.6-3.6C20.5 6.8 16.7 3.5 12 3.5zM7.5 11.5a1 1 0 1 0 0 0.1M10 7.5a1 1 0 1 0 0 0.1M14.5 7.5a1 1 0 1 0 0 0.1")
    val Masks by stroke("M7 3.5h10a3.5 3.5 0 0 1 3.5 3.5v10a3.5 3.5 0 0 1-3.5 3.5H7a3.5 3.5 0 0 1-3.5-3.5V7A3.5 3.5 0 0 1 7 3.5zM12 7.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5M7.5 20.5c0.6-2.8 2.4-4.5 4.5-4.5s3.9 1.7 4.5 4.5")
    val Redact by stroke("M4.5 6.5h15M4.5 12h6M4.5 17.5h4M13 10.5h7v8h-7z")
    val Text by stroke("M5 7.5V5h14v2.5M12 5v14M9.5 19h5")
    val AlignLeft by stroke("M4.5 6h15M4.5 10h9M4.5 14h15M4.5 18h9")
    val AlignCenter by stroke("M4.5 6h15M7.5 10h9M4.5 14h15M7.5 18h9")
    val AlignRight by stroke("M4.5 6h15M10.5 10h9M4.5 14h15M10.5 18h9")
    val Feather by stroke("M12 4.5a7.5 7.5 0 1 0 0 15a7.5 7.5 0 1 0 0-15M12 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8M12 11a1 1 0 1 0 0 2a1 1 0 1 0 0-2")
    val Rotate by stroke("M4.5 9.5A8 8 0 1 1 6 16.5M4.5 4.5v5h5")
    val Flip by stroke("M12 3v18M9 6.5L4 17.5h5zM15 6.5l5 11h-5z")

    // Chips: what a button does, drawn small before its word.
    val Add by stroke("M12 5.5v13M5.5 12h13", width = 1.8f)
    val Pencil by stroke("M14.5 5.5l4 4L9 19H5v-4zM12.5 7.5l4 4")
    val Delete by stroke("M5 7h14M10 7V5h4v2M7 7l1 12.5h8L17 7M10.5 10.5v5.5M13.5 10.5v5.5")
    val Invert by stroke("M12 4.5a7.5 7.5 0 1 0 0 15a7.5 7.5 0 1 0 0-15M12 4.5v15M12 7.5h4.5M12 10.5h6.5M12 13.5h6.5M12 16.5h4.5")
    val None by stroke("M12 4.5a7.5 7.5 0 1 0 0 15a7.5 7.5 0 1 0 0-15M6.7 6.7l10.6 10.6")
    val Blur by stroke("M12 4.5a7.5 7.5 0 1 0 0 15a7.5 7.5 0 1 0 0-15M12 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8M12 11.2a0.8 0.8 0 1 0 0 1.6a0.8 0.8 0 1 0 0-1.6")
    val EdgeColour by stroke("M4.5 5.5h15v13h-15zM8.5 5.5v13M15.5 5.5v13")
    val Face by stroke("M12 4.5a7.5 7.5 0 1 0 0 15a7.5 7.5 0 1 0 0-15M9.5 10v0.6M14.5 10v0.6M9 14.2c1.7 1.6 4.3 1.6 6 0")
    val Lines by stroke("M5 7h14M5 12h14M5 17h9")
    val Number by stroke("M10 4.5l-2 15M16 4.5l-2 15M5.5 9h14M4.5 15h14")
    val Pixelate by stroke("M4.5 4.5h5v5h-5zM14.5 4.5h5v5h-5zM9.5 9.5h5v5h-5zM4.5 14.5h5v5h-5zM14.5 14.5h5v5h-5z")
    val Block by fill("M6.5 6.5h11a1.5 1.5 0 0 1 1.5 1.5v8a1.5 1.5 0 0 1-1.5 1.5h-11A1.5 1.5 0 0 1 5 16V8a1.5 1.5 0 0 1 1.5-1.5z")
    val Person by stroke("M12 4.5a3.2 3.2 0 1 0 0 6.4a3.2 3.2 0 1 0 0-6.4M5.5 19.5c0.8-3.6 3.4-5.8 6.5-5.8s5.7 2.2 6.5 5.8")
    val Scene by stroke("M4.5 4.5h15v15h-15zM12 8.5a2 2 0 1 0 0 4a2 2 0 1 0 0-4M8 19.5c0.6-2.7 2-4.2 4-4.2s3.4 1.5 4 4.2")
    val Cloud by stroke("M7.5 18h9.5a3.6 3.6 0 0 0 0.4-7.2a5.2 5.2 0 0 0-10-1.1A4.2 4.2 0 0 0 7.5 18z")
    val Radial by stroke("M12 4.5a7.5 7.5 0 1 0 0 15a7.5 7.5 0 1 0 0-15M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6")
    val Linear by stroke("M4.5 5h15M4.5 9.5h15M6.5 14h11M9 18.5h6")
    val Bookmark by stroke("M7 4.5h10v15l-5-3.6l-5 3.6z")
    val Copy by stroke("M9 8.5h10v11H9zM6 15.5H5V4.5h10v1")
    val Paste by stroke("M8.5 5.5H6v14h12v-14h-2.5M9 3.5h6v3.5H9z")
    private val FreeShape by stroke("M4.5 9V4.5H9M15 4.5h4.5V9M19.5 15v4.5H15M9 19.5H4.5V15")
    private val OriginalShape by stroke("M4.5 5.5h15v13h-15zM4.5 15.5l4.5-4.5l3.5 3.5l2-2l5 5M15.5 8.5a1 1 0 1 0 0 0.1")

    /** A crop shape: its outline at its ratio (turned for a tall photo). */
    fun shape(shape: com.subhashh.lumen.data.edit.CropShape, tall: Boolean): ImageVector = when (shape) {
        com.subhashh.lumen.data.edit.CropShape.Free -> FreeShape
        com.subhashh.lumen.data.edit.CropShape.Original -> OriginalShape
        com.subhashh.lumen.data.edit.CropShape.Square -> ratio(1f)
        com.subhashh.lumen.data.edit.CropShape.FourThree -> ratio(if (tall) 3f / 4f else 4f / 3f)
        com.subhashh.lumen.data.edit.CropShape.ThreeTwo -> ratio(if (tall) 2f / 3f else 3f / 2f)
        com.subhashh.lumen.data.edit.CropShape.SixteenNine -> ratio(if (tall) 9f / 16f else 16f / 9f)
    }

    /** A mask's kind. */
    fun area(area: com.subhashh.lumen.data.edit.MaskArea): ImageVector = when (area) {
        is com.subhashh.lumen.data.edit.MaskArea.Subject -> Person
        is com.subhashh.lumen.data.edit.MaskArea.Background -> Scene
        com.subhashh.lumen.data.edit.MaskArea.Sky -> Cloud
        is com.subhashh.lumen.data.edit.MaskArea.Radial -> Radial
        is com.subhashh.lumen.data.edit.MaskArea.Linear -> Linear
    }

    private val ratios = HashMap<Int, ImageVector>()

    /** A rounded box of [ratio] (width over height), as big as fits the icon. */
    fun ratio(ratio: Float): ImageVector = synchronized(ratios) {
        ratios.getOrPut((ratio * 1000).toInt()) {
            val side = 15f
            val w = if (ratio >= 1f) side else side * ratio
            val h = if (ratio >= 1f) side / ratio else side
            val x = 12f - w / 2f
            val y = 12f - h / 2f
            val r = 1.5f
            val path = "M${x + r} ${y}h${w - 2 * r}a$r $r 0 0 1 $r ${r}v${h - 2 * r}a$r $r 0 0 1-$r ${r}h-${w - 2 * r}a$r $r 0 0 1-$r-${r}v-${h - 2 * r}a$r $r 0 0 1 $r-${r}z"
            build(path)
        }
    }

    private val Exposure by stroke("M7 4h10a3 3 0 0 1 3 3v10a3 3 0 0 1-3 3H7a3 3 0 0 1-3-3V7a3 3 0 0 1 3-3zM5 19L19 5M7.5 8.5h3M9 7v3M13.5 15.5h3")
    private val Brilliance by stroke("M12 4.5a7.5 7.5 0 1 0 0 15a7.5 7.5 0 1 0 0-15M12 4.5v15M12 7l3-1.5M12 10l5-1.5M12 13l5.5-0.5M12 16l4 0.8")
    private val Highlights by stroke("M12 4.5a7.5 7.5 0 1 0 0 15a7.5 7.5 0 1 0 0-15M5 10h14M6 7.5h12M8.5 5.2h7")
    private val Shadows by stroke("M12 4.5a7.5 7.5 0 1 0 0 15a7.5 7.5 0 1 0 0-15M5 14h14M6 16.5h12M8.5 18.8h7")
    private val Contrast by stroke("M12 4.5a7.5 7.5 0 1 0 0 15a7.5 7.5 0 1 0 0-15M12 4.5v15M12 6l-4 2M12 9.5l-5.5 2M12 13l-5 2M12 16.5l-3 1.2")
    private val Whites by stroke("M12 4.5a7.5 7.5 0 1 0 0 15a7.5 7.5 0 1 0 0-15M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6")
    private val Blacks by stroke("M12 4.5a7.5 7.5 0 1 0 0 15a7.5 7.5 0 1 0 0-15M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6M12 10.5a1.5 1.5 0 1 0 0 3a1.5 1.5 0 1 0 0-3")
    private val Temperature by stroke("M10 4.5a2 2 0 0 1 4 0v9.2a4 4 0 1 1-4 0zM12 9v6.5M16.5 5.5h2.5M16.5 8.5h2.5")
    private val Tint by stroke("M12 3.5c3.4 3.9 6 7.1 6 10.2a6 6 0 0 1-12 0c0-3.1 2.6-6.3 6-10.2zM9 14a3 3 0 0 0 3 3")
    private val Vibrance by stroke("M12 3.5l2.2 5.3l5.3 2.2l-5.3 2.2L12 18.5l-2.2-5.3L4.5 11l5.3-2.2z")
    private val Saturation by stroke("M12 3.5c3.4 3.9 6 7.1 6 10.2a6 6 0 0 1-12 0c0-3.1 2.6-6.3 6-10.2zM6.5 13.5h11")
    private val Clarity by stroke("M12 4l8.5 15.5h-17zM12 9.5l4 7.5h-8z")
    private val Texture by stroke("M5 5h3v3H5zM10.5 5h3v3h-3zM16 5h3v3h-3zM5 10.5h3v3H5zM16 10.5h3v3h-3zM5 16h3v3H5zM10.5 16h3v3h-3zM16 16h3v3h-3z")
    private val Sharpen by stroke("M12 4l8.5 15.5h-17zM12 10v4.5")
    private val Noise by stroke("M6 7.5a1 1 0 1 0 0 0.1M11 6a1 1 0 1 0 0 0.1M17 7a1 1 0 1 0 0 0.1M8 12a1 1 0 1 0 0 0.1M14 11.5a1 1 0 1 0 0 0.1M18.5 13a1 1 0 1 0 0 0.1M6 17a1 1 0 1 0 0 0.1M11.5 17.5a1 1 0 1 0 0 0.1M16.5 18a1 1 0 1 0 0 0.1")
    private val Vignette by stroke("M7 4.5h10a3.5 3.5 0 0 1 3.5 3.5v8a3.5 3.5 0 0 1-3.5 3.5H7a3.5 3.5 0 0 1-3.5-3.5V8A3.5 3.5 0 0 1 7 4.5zM12 8a5 4 0 1 0 0 8a5 4 0 1 0 0-8")
    private val Grain by stroke("M7 7a0.8 0.8 0 1 0 0 0.1M12 6a0.8 0.8 0 1 0 0 0.1M17 7.5a0.8 0.8 0 1 0 0 0.1M9.5 11a0.8 0.8 0 1 0 0 0.1M15 12a0.8 0.8 0 1 0 0 0.1M7 15.5a0.8 0.8 0 1 0 0 0.1M12 17a0.8 0.8 0 1 0 0 0.1M17.5 16.5a0.8 0.8 0 1 0 0 0.1", width = 2.2f)
    private val GrainSize by stroke("M7 8a1.6 1.6 0 1 0 0 0.1M15.5 7a2.5 2.5 0 1 0 0 0.1M9 16a2.2 2.2 0 1 0 0 0.1M17 16.5a1.2 1.2 0 1 0 0 0.1")
    private val Brightness by stroke("M12 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8M12 3v2M12 19v2M3 12h2M19 12h2")

    fun of(adjustment: Adjustment): ImageVector = when (adjustment) {
        Adjustment.Exposure -> Exposure
        Adjustment.Brilliance -> Brilliance
        Adjustment.Highlights -> Highlights
        Adjustment.Shadows -> Shadows
        Adjustment.Contrast -> Contrast
        Adjustment.Whites -> Whites
        Adjustment.Blacks -> Blacks
        Adjustment.Brightness -> Brightness
        Adjustment.Warmth -> Temperature
        Adjustment.Tint -> Tint
        Adjustment.Vibrance -> Vibrance
        Adjustment.Saturation -> Saturation
        Adjustment.Clarity -> Clarity
        Adjustment.Texture -> Texture
        Adjustment.Sharpen -> Sharpen
        Adjustment.NoiseReduction -> Noise
        Adjustment.Vignette -> Vignette
        Adjustment.Grain -> Grain
        Adjustment.GrainSize -> GrainSize
    }

    private fun fill(path: String) = lazy {
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(pathData = addPathNodes(path), fill = SolidColor(Color.Black))
            .build()
    }

    private fun build(path: String, width: Float = 1.6f): ImageVector =
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = addPathNodes(path),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = width,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()

    private fun stroke(path: String, width: Float = 1.6f) = lazy {
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = addPathNodes(path),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = width,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()
    }
}
