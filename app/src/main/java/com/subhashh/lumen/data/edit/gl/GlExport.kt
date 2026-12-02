package com.subhashh.lumen.data.edit.gl

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.Gainmap
import android.graphics.Matrix
import android.graphics.Rect
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.exifinterface.media.ExifInterface
import com.subhashh.lumen.data.MediaItem
import com.subhashh.lumen.data.edit.AiMasks
import com.subhashh.lumen.data.edit.EditAiMasks
import com.subhashh.lumen.data.edit.EditColor
import com.subhashh.lumen.data.edit.MaskUniforms
import com.subhashh.lumen.data.edit.Padding
import com.subhashh.lumen.data.edit.PaddingBackdrop
import com.subhashh.lumen.data.edit.PhotoEdit
import com.subhashh.lumen.data.edit.Redaction
import com.subhashh.lumen.data.edit.Redactor
import com.subhashh.lumen.data.edit.PhotoEditRenderer
import com.subhashh.lumen.data.edit.PhotoEditSaver
import com.subhashh.lumen.data.edit.RawDecoder
import java.io.Closeable
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Saves an edit on the GPU at the photo's full size, a tile at a time, so a 50 MP photo never
 * needs its whole picture in GPU memory. Only the finished picture is whole, as an 8-bit bitmap
 * for the encoder; if memory is short, it is made smaller to fit.
 */
object GlExport {

    /**
     * [item] with [edit], ready to compress, with its Ultra HDR gain map attached where it has one.
     * Throws if the GPU path can't do it; the caller then uses the CPU renderer.
     */
    suspend fun render(context: Context, item: MediaItem, edit: PhotoEdit, ai: AiMasks? = null): Bitmap {
        val budget = pixelBudget(context)
        // The masks' model masks: the editor's own (the same the preview showed), else made now.
        val masks = ai ?: EditAiMasks.of(context, item, edit)
        // Fit's fill, from a small copy drawn on the CPU, as the preview makes it.
        val backdrop = if (edit.padding == null) null else {
            val small = PhotoEditSaver.decode(context, item, PaddingBackdrop.SourceSide)
            small?.let { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { PaddingBackdrop.of(it, edit) }.also { _ -> it.recycle() } }
        }
        // Pixelated and blurred faces, worked out once from the whole photo so every tile paints the same.
        val covers = if (edit.redactions.none { it.safeFill != Redaction.Fill.Solid }) null else {
            val whole = PhotoEditSaver.decode(context, item, CoverSide) ?: error("Couldn't read the photo for its redactions")
            try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    Redactor.covers(whole, edit.redactions, Affine(a = 1.0 / whole.width, e = 1.0 / whole.height))
                }
            } finally {
                whole.recycle()
            }
        }
        EditSource.open(context, item).use { source ->
            val gl = GlThread.open("LumenEditExport")
            try {
                val out = gl.run { renderTiles(source, edit, budget, backdrop, masks, covers) }
                // Not with Fit: the fill around the photo has no HDR brightness to carry.
                // Nor with redactions: the gain map is a picture of the photo too.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && edit.padding == null && !edit.isRedacted) {
                    runCatching { source.gainmap(edit, out.width, out.height) }
                        .onFailure { Log.w(Tag, "Gain map not carried over", it) }
                        .getOrNull()?.let { out.gainmap = it }
                }
                return out
            } finally {
                gl.close()
            }
        }
    }

    private fun renderTiles(source: EditSource, edit: PhotoEdit, budget: Long, backdrop: PaddingBackdrop?, ai: AiMasks?, covers: List<Redactor.Cover?>?): Bitmap {
        val program = EditProgram()
        try {
            program.setAiMasks(ai)
            val maskUniforms = MaskUniforms.of(edit.masks)
            val maxTexture = EditProgram.maxTextureSize()
            val tileSize = min(TileSize, maxTexture)
            val uprightWidth = source.uprightWidth.toDouble()
            val uprightHeight = source.uprightHeight.toDouble()
            var (width, height) = edit.outputSize(source.uprightWidth, source.uprightHeight)
            val padding = edit.padding?.takeIf { backdrop != null }
            // The whole canvas counts against memory: Fit makes it bigger than the photo.
            val canvasPixels = padding?.layout(width, height)?.let { it.width.toLong() * it.height } ?: (width.toLong() * height)
            if (canvasPixels > budget) {
                val shrink = sqrt(budget.toDouble() / canvasPixels)
                width = max(1, (width * shrink).roundToInt())
                height = max(1, (height * shrink).roundToInt())
                Log.i(Tag, "Saving at ${width}×$height to fit in memory")
            }
            val toOutput = source.toUpright.then(Affine.of(edit, uprightWidth, uprightHeight, edit.crop, width.toDouble(), height.toDouble()))
            val fromOutput = toOutput.inverted()
            var sample = Tiles.sampleSize(toOutput.scale)
            val colors = EditColor.params(edit)
            val box = floatArrayOf(0f, 0f, width.toFloat(), height.toFloat())
            val diagonal = kotlin.math.hypot(uprightWidth, uprightHeight)
            val longest = max(uprightWidth, uprightHeight)
            val photoShape = floatArrayOf((uprightWidth / longest).toFloat(), (uprightHeight / longest).toFloat())
            val rawToPhoto = source.toUpright.scaled(1.0 / uprightWidth, 1.0 / uprightHeight)
            // Clarity and noise reduction read neighbours this far away (stored pixels).
            val reach = max(kotlin.math.ceil(EditProgram.Frame.reach(edit) * diagonal).toInt(), EditProgram.Frame.minReach(edit))

            val layout = padding?.layout(width, height) ?: Padding.Layout(width, height, 0, 0)
            val out = Bitmap.createBitmap(layout.width, layout.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            for (tile in Tiles.of(width, height, tileSize)) {
                // The stored pixels this tile needs, with a margin for filtering.
                var region = fromOutput.bounds(tile.left.toDouble(), tile.top.toDouble(), tile.right.toDouble(), tile.bottom.toDouble())
                    .expanded(2 * sample + 2 + reach)
                    .clamped(source.rawWidth, source.rawHeight)
                if (region.isEmpty) continue
                while (max(region.width, region.height) / sample > maxTexture) sample *= 2
                // Starting on a multiple of 64 decoded pixels lines every tile's mipmaps (the blurs)
                // up with the whole picture's, so tiles join without seams.
                val align = MipAlign * sample
                region = PixelBox((region.left / align) * align, (region.top / align) * align, region.right, region.bottom)
                var decoded = source.decode(region, sample)
                val decodedToRaw = Affine(a = region.width.toDouble() / decoded.width, c = region.left.toDouble(), e = region.height.toDouble() / decoded.height, f = region.top.toDouble())
                if (edit.isRedacted) {
                    // Covered as read, before the GPU sees the tile.
                    if (!decoded.isMutable || decoded.config != Bitmap.Config.ARGB_8888) {
                        val copy = decoded.copy(Bitmap.Config.ARGB_8888, true)
                        decoded.recycle()
                        decoded = copy
                    }
                    Redactor.apply(decoded, edit.redactions, decodedToRaw.then(rawToPhoto), covers)
                }
                val texture = program.upload(decoded)
                decoded.recycle()
                try {
                    val tileToTexture = Affine(c = tile.left.toDouble(), f = tile.top.toDouble())
                        .then(fromOutput)
                        .then(decodedToRaw.inverted())
                    val frame = EditProgram.Frame.of(
                        edit, colors,
                        targetToSource = tileToTexture,
                        box = floatArrayOf(-tile.left.toFloat(), -tile.top.toFloat(), box[2], box[3]),
                        imageDiag = (diagonal / sample).toFloat(),
                        finished = true,
                        texOrigin = floatArrayOf(region.left.toFloat() / sample, region.top.toFloat() / sample),
                        sourceToPhoto = decodedToRaw.then(rawToPhoto),
                        photoShape = photoShape,
                        masks = maskUniforms,
                    )
                    val drawn = program.drawToBitmap(texture, frame, tile.width, tile.height)
                    canvas.drawBitmap(drawn, (layout.left + tile.left).toFloat(), (layout.top + tile.top).toFloat(), null)
                    drawn.recycle()
                } finally {
                    texture.release()
                }
            }
            backdrop?.takeIf { padding != null }?.paint(canvas, out.width.toFloat(), out.height.toFloat(), behind = true)
            return out
        } finally {
            program.release()
        }
    }

    /**
     * Pixels the finished picture may have: a third of the memory Android says is free, at 4 bytes
     * a pixel, and never more than 100 MP.
     */
    private fun pixelBudget(context: Context): Long {
        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        return min(MaxPixels, info.availMem / 3 / 4)
    }

    private const val Tag = "GlExport"
    private const val TileSize = 2048
    /** The whole photo is read this big to work out pixelated and blurred faces. */
    private const val CoverSide = 2048
    private const val MipAlign = 64
    private const val MaxPixels = 100_000_000L
}

/**
 * The photo being saved, read a part at a time. JPEG, PNG, WebP and HEIF go through Android's
 * region decoder (stored pixels, turned by the EXIF orientation in [toUpright]). Other formats
 * (AVIF, JPEG XL, RAW) are decoded whole, upright, as large as [FallbackMaxSide].
 */
internal class EditSource private constructor(
    private val context: Context,
    private val item: MediaItem,
    val rawWidth: Int,
    val rawHeight: Int,
    private val orientation: Int,
    private val regions: BitmapRegionDecoder?,
    private val whole: Bitmap?,
) : Closeable {
    val uprightWidth get() = if (Affine.swapsSides(orientation)) rawHeight else rawWidth
    val uprightHeight get() = if (Affine.swapsSides(orientation)) rawWidth else rawHeight
    val toUpright = Affine.exifOrientation(orientation, rawWidth.toDouble(), rawHeight.toDouble())

    /** [box] of the stored pixels, at 1/[sample] size, as an sRGB ARGB_8888 bitmap. */
    fun decode(box: PixelBox, sample: Int): Bitmap {
        val decoded = if (regions != null) {
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
            }
            checkNotNull(regions.decodeRegion(Rect(box.left, box.top, box.right, box.bottom), options)) { "Couldn't read part of ${item.name}" }
        } else {
            // A copy, never the whole picture itself: the caller recycles what it gets.
            val part = Bitmap.createBitmap(whole!!, box.left, box.top, box.width, box.height)
                .let { if (it === whole) whole.copy(Bitmap.Config.ARGB_8888, false) else it }
            if (sample > 1) Bitmap.createScaledBitmap(part, max(1, box.width / sample), max(1, box.height / sample), true).also { if (it !== part) part.recycle() }
            else part
        }
        return uploadable(decoded)
    }

    /** The photo's gain map, cropped and turned like the picture, for a [width]×[height] result. */
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun gainmap(edit: PhotoEdit, width: Int, height: Int): Gainmap? {
        if (whole != null) {
            val map = whole.gainmap ?: return null
            return PhotoEditRenderer.editedGainmap(map, PhotoEditRenderer.drawableGainmap(map.gainmapContents), whole.width, edit, width, height)
        }
        // Read whole at up to ~16 MP: its gain map comes along, at the same fraction of its size.
        var sample = 1
        while (rawWidth.toLong() * rawHeight / (sample.toLong() * sample) > GainmapBasePixels) sample *= 2
        val base = context.contentResolver.openInputStream(item.uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        try {
            val map = base.gainmap ?: return null
            val contents = PhotoEditRenderer.drawableGainmap(map.gainmapContents)
            val upright = if (orientation in 2..8) {
                val turn = Affine.exifOrientation(orientation, contents.width.toDouble(), contents.height.toDouble())
                Bitmap.createBitmap(contents, 0, 0, contents.width, contents.height, Matrix().apply { setValues(turn.toMatrixValues()) }, true)
                    .also { if (it !== contents && contents !== map.gainmapContents) contents.recycle() }
            } else {
                contents
            }
            return PhotoEditRenderer.editedGainmap(map, upright, uprightWidth, edit, width, height)
        } finally {
            base.recycle()
        }
    }

    override fun close() {
        regions?.recycle()
        whole?.recycle()
    }

    companion object {
        private val RegionTypes = setOf("image/jpeg", "image/png", "image/webp", "image/heic", "image/heif")
        private const val FallbackMaxSide = 8192
        private const val RawMaxSide = 16384
        private const val GainmapBasePixels = 16_000_000L

        suspend fun open(context: Context, item: MediaItem): EditSource {
            if (item.mimeType in RegionTypes) {
                val opened = runCatching {
                    val resolver = context.contentResolver
                    val decoder = checkNotNull(resolver.openInputStream(item.uri)).use { input ->
                        @Suppress("DEPRECATION")
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) BitmapRegionDecoder.newInstance(input)
                        else BitmapRegionDecoder.newInstance(input, false)
                    }
                    checkNotNull(decoder)
                    val orientation = runCatching {
                        resolver.openInputStream(item.uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }
                    }.getOrNull() ?: 1
                    EditSource(context, item, decoder.width, decoder.height, orientation, decoder, null)
                }
                opened.exceptionOrNull()?.let { Log.w("GlExport", "No region decoder for ${item.name}; decoding it whole", it) }
                opened.getOrNull()?.let { return it }
            }
            // RAW developed at 16 bits, as large as memory allows (RawDecoder picks half size if not).
            val whole = (if (RawDecoder.isRaw(item)) RawDecoder.decode(context, item, RawMaxSide) else null)
                ?: PhotoEditSaver.decode(context, item, FallbackMaxSide)
                ?: error("Couldn't read ${item.name}")
            return EditSource(context, item, whole.width, whole.height, 1, null, uploadable(whole))
        }

        /**
         * [bitmap] as the GPU path uploads it: sRGB ARGB_8888, or linear RGBA_F16 (a developed RAW)
         * as it is; anything else is converted to the first.
         */
        private fun uploadable(bitmap: Bitmap): Bitmap {
            val srgb = ColorSpace.get(ColorSpace.Named.SRGB)
            if (bitmap.config == Bitmap.Config.ARGB_8888 && (bitmap.colorSpace == null || bitmap.colorSpace == srgb)) return bitmap
            if (EditProgram.isLinearHalf(bitmap)) return bitmap
            val out = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888, true, srgb)
            Canvas(out).drawBitmap(bitmap, 0f, 0f, null)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && bitmap.hasGainmap()) out.gainmap = bitmap.gainmap
            bitmap.recycle()
            return out
        }
    }
}
