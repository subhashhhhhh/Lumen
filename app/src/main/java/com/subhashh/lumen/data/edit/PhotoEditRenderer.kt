package com.subhashh.lumen.data.edit

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.Gainmap
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.exifinterface.media.ExifInterface
import coil3.BitmapImage
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.size.Scale
import coil3.size.Size
import com.subhashh.lumen.data.ImageExport
import com.subhashh.lumen.data.MediaFiles
import com.subhashh.lumen.data.MediaItem
import com.subhashh.lumen.data.edit.gl.GlExport
import com.subhashh.lumen.data.vault.Vault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/** Draws a [PhotoEdit]. The editor's preview and the saved file both come from [draw]. */
object PhotoEditRenderer {

    /** The paint that carries [edit]'s colours. Make it once per edit, not once per frame. */
    fun paint(edit: PhotoEdit): Paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
        colorFilter = edit.colorMatrix()?.let(::ColorMatrixColorFilter)
    }

    /**
     * Draws the [region] of [edit]'s frame into a box [width] by [height] at the canvas's origin.
     * [source] may be any size: a small preview copy gives the same picture as the original.
     * [finished] adds what belongs to the final picture only (the vignette), which the crop view
     * leaves off since it shows more than the picture.
     */
    fun draw(
        canvas: Canvas,
        source: Bitmap,
        edit: PhotoEdit,
        region: CropRect,
        width: Float,
        height: Float,
        paint: Paint,
        finished: Boolean,
    ) {
        val (frameWidth, frameHeight) = edit.frameSize(source.width.toFloat(), source.height.toFloat())
        val matrix = Matrix().apply {
            // The source's centre to the origin, flip, turn, then onto the frame's centre.
            postTranslate(-source.width / 2f, -source.height / 2f)
            if (edit.flipped) postScale(-1f, 1f)
            postRotate(90f * edit.quarterTurns + edit.straighten)
            postTranslate(frameWidth / 2f, frameHeight / 2f)
            // The region of the frame, stretched over the box.
            postTranslate(-region.left * frameWidth, -region.top * frameHeight)
            postScale(width / (region.width * frameWidth), height / (region.height * frameHeight))
        }
        canvas.save()
        canvas.clipRect(0f, 0f, width, height)
        canvas.drawBitmap(source, matrix, paint)
        if (finished) drawVignette(canvas, edit, width, height)
        canvas.restore()
    }

    private fun drawVignette(canvas: Canvas, edit: PhotoEdit, width: Float, height: Float) {
        val vignette = edit.level(Adjustment.Vignette)
        if (vignette <= 0f) return
        val radius = hypot(width, height) / 2f
        val dark = Paint().apply {
            shader = RadialGradient(
                width / 2f, height / 2f, radius,
                intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb((vignette * 215).toInt(), 0, 0, 0)),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, width, height, dark)
    }

    /**
     * [EditColor]'s per-pixel steps over a whole picture, on the CPU. For the fallback save only:
     * slow on big photos, and without the local effects (clarity, sharpening, grain…).
     */
    private fun applyColors(bitmap: Bitmap, params: EditColor.Params, masks: Masks? = null) {
        val toLinear = FloatArray(256) { EditColor.toLinear(it / 255f) }
        val row = IntArray(bitmap.width)
        val weights = FloatArray(masks?.list?.size ?: 0)
        for (y in 0 until bitmap.height) {
            bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
            for (x in row.indices) {
                val c = row[x]
                val a = c ushr 24
                if (a == 0) continue
                var p = params
                if (masks != null) {
                    // Where this pixel is in the upright photo, and the masks there.
                    val px = masks.toPhoto.mapX(x + 0.5, y + 0.5).toFloat()
                    val py = masks.toPhoto.mapY(x + 0.5, y + 0.5).toFloat()
                    var any = false
                    for (i in weights.indices) {
                        weights[i] = MaskUniforms.weight(masks.list[i], px, py, masks.shapeX, masks.shapeY, masks.ai)
                        if (weights[i] > 0f) any = true
                    }
                    if (any) p = MaskUniforms.local(params, masks.list, weights)
                }
                val out = EditColor.pixel(p, toLinear[(c shr 16) and 0xFF], toLinear[(c shr 8) and 0xFF], toLinear[c and 0xFF])
                row[x] = (a shl 24) or ((out[0] * 255f + 0.5f).toInt() shl 16) or ((out[1] * 255f + 0.5f).toInt() shl 8) or (out[2] * 255f + 0.5f).toInt()
            }
            bitmap.setPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
        }
    }

    /**
     * [source] with [edit] applied, cropped, at the source's own sharpness. An Ultra HDR photo's
     * gain map is cropped and turned the same way, so the saved JPEG stays Ultra HDR.
     */
    fun render(source: Bitmap, edit: PhotoEdit, ai: AiMasks? = null): Bitmap {
        if (edit.isRedacted) {
            // Covered first, on a copy, so no later step (Fit's backdrop included) sees what's under them.
            val covered = redacted(source, edit.redactions)
            try {
                return render(covered, edit.copy(redactions = emptyList()), ai)
            } finally {
                covered.recycle()
            }
        }
        val padding = edit.padding ?: return renderPhoto(source, edit, ai)
        val backdrop = PaddingBackdrop.of(source, edit) ?: return renderPhoto(source, edit, ai)
        return padded(renderPhoto(source, edit, ai), padding, backdrop)
    }

    /**
     * A copy of [source] (upright, any size) with [redactions] covered, without its HDR gain map:
     * the gain map is a picture of the photo too, so a redacted photo is saved without one.
     */
    fun redacted(source: Bitmap, redactions: List<Redaction>): Bitmap {
        val copy = source.copy(Bitmap.Config.ARGB_8888, true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && copy.hasGainmap()) copy.gainmap = null
        Redactor.apply(copy, redactions, com.subhashh.lumen.data.edit.gl.Affine(a = 1.0 / source.width, e = 1.0 / source.height))
        return copy
    }

    /** An edit's masks on the CPU: output pixel to upright photo fractions, and the photo's shape. */
    private class Masks(val list: List<EditMask>, val toPhoto: com.subhashh.lumen.data.edit.gl.Affine, val shapeX: Float, val shapeY: Float, val ai: AiMasks?)

    /**
     * [photo] (recycled here) on [padding]'s canvas: drawn at its own size, its corners rounded,
     * then [backdrop] painted behind it.
     */
    internal fun padded(photo: Bitmap, padding: Padding, backdrop: PaddingBackdrop): Bitmap {
        val layout = padding.layout(photo.width, photo.height)
        val out = Bitmap.createBitmap(layout.width, layout.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val left = layout.left.toFloat()
        val top = layout.top.toFloat()
        val radius = padding.cornerRadius(photo.width.toFloat(), photo.height.toFloat())
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        if (radius > 0f) {
            paint.shader = android.graphics.BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply { setTranslate(left, top) })
            }
            canvas.drawRoundRect(android.graphics.RectF(left, top, left + photo.width, top + photo.height), radius, radius, paint)
        } else {
            canvas.drawBitmap(photo, left, top, paint)
        }
        backdrop.paint(canvas, layout.width.toFloat(), layout.height.toFloat(), behind = true)
        photo.recycle()
        return out
    }

    /** [render] without Fit's canvas: the cropped, edited photo. */
    private fun renderPhoto(source: Bitmap, edit: PhotoEdit, ai: AiMasks? = null): Bitmap {
        val (width, height) = edit.outputSize(source.width, source.height)
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        // Geometry first, then the colours pixel by pixel (getPixels gives unpremultiplied
        // colours), then the vignette, as the GPU path does.
        val canvas = Canvas(out)
        draw(canvas, source, edit, edit.crop, width.toFloat(), height.toFloat(), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG), finished = false)
        val masks = edit.masks.takeIf { it.isNotEmpty() }?.let { list ->
            val w = source.width.toDouble()
            val h = source.height.toDouble()
            val longest = max(source.width, source.height).toFloat()
            Masks(
                list.take(EditMask.Max),
                com.subhashh.lumen.data.edit.gl.Affine.of(edit, w, h, edit.crop, width.toDouble(), height.toDouble()).inverted().scaled(1.0 / w, 1.0 / h),
                source.width / longest, source.height / longest, ai,
            )
        }
        applyColors(out, EditColor.params(edit), masks)
        drawVignette(canvas, edit, width.toFloat(), height.toFloat())
        // Not with Fit: the fill around the photo has no HDR brightness to carry.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && source.hasGainmap() && edit.padding == null) {
            // Without it the photo is saved as plain SDR, as before.
            runCatching { editedGainmap(source, edit, width, height) }.getOrNull()?.let { out.gainmap = it }
        }
        return out
    }

    /** [source]'s gain map with [edit]'s geometry, for a picture [width]×[height]. */
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun editedGainmap(source: Bitmap, edit: PhotoEdit, width: Int, height: Int): Gainmap? {
        val original = source.gainmap ?: return null
        val contents = drawableGainmap(original.gainmapContents)
        return editedGainmap(original, contents, source.width, edit, width, height)
            .also { if (contents !== original.gainmapContents) contents.recycle() }
    }

    /**
     * [original]'s gain map with [edit]'s crop, turns, flip and straightening, for a picture
     * [width]×[height]. [upright] is its picture, upright, covering the whole photo, which is
     * [uprightWidth] pixels wide: the result keeps the gain map's own share of the size. Colours
     * aren't touched: the gain map says how much brighter each part gets on an HDR screen, which
     * the colour sliders don't change.
     */
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    internal fun editedGainmap(original: Gainmap, upright: Bitmap, uprightWidth: Int, edit: PhotoEdit, width: Int, height: Int): Gainmap {
        val scale = upright.width.toFloat() / uprightWidth
        val mapWidth = max(1, (width * scale).roundToInt())
        val mapHeight = max(1, (height * scale).roundToInt())
        val mapped = Bitmap.createBitmap(mapWidth, mapHeight, Bitmap.Config.ARGB_8888)
        draw(
            Canvas(mapped), upright, edit, edit.crop, mapWidth.toFloat(), mapHeight.toFloat(),
            Paint(Paint.FILTER_BITMAP_FLAG), finished = false,
        )
        return Gainmap(mapped).apply {
            original.ratioMin.let { setRatioMin(it[0], it[1], it[2]) }
            original.ratioMax.let { setRatioMax(it[0], it[1], it[2]) }
            original.gamma.let { setGamma(it[0], it[1], it[2]) }
            original.epsilonSdr.let { setEpsilonSdr(it[0], it[1], it[2]) }
            original.epsilonHdr.let { setEpsilonHdr(it[0], it[1], it[2]) }
            displayRatioForFullHdr = original.displayRatioForFullHdr
            minDisplayRatioForHdrTransition = original.minDisplayRatioForHdrTransition
        }
    }

    /**
     * A gain map's picture in a form a Canvas can draw. Single-channel ones (ALPHA_8) become grey
     * ARGB pictures: all three channels carrying the same gain means the same.
     */
    internal fun drawableGainmap(contents: Bitmap): Bitmap {
        if (contents.config != Bitmap.Config.ALPHA_8) return contents
        val alpha = contents
        val bytes = java.nio.ByteBuffer.allocate(alpha.rowBytes * alpha.height)
        alpha.copyPixelsToBuffer(bytes)
        val pixels = IntArray(alpha.width * alpha.height)
        val array = bytes.array()
        for (y in 0 until alpha.height) {
            for (x in 0 until alpha.width) {
                val v = array[y * alpha.rowBytes + x].toInt() and 0xFF
                pixels[y * alpha.width + x] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
            }
        }
        return Bitmap.createBitmap(pixels, alpha.width, alpha.height, Bitmap.Config.ARGB_8888)
    }
}

/** Saves an edited photo: as a new file beside the original, or over it. */
object PhotoEditSaver {
    /** For work that outlives the screen that started it (Paste Edit on many photos). */
    val work = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main)


    private data class Output(val mime: String, val extension: String, val format: Bitmap.CompressFormat, val quality: Int = Quality)

    /** The original's own format where Android can write it; a lossless original stays lossless. */
    private fun output(context: Context, item: MediaItem): Output = when (item.mimeType) {
        "image/png" -> Output("image/png", "png", Bitmap.CompressFormat.PNG, 100)
        "image/webp" -> {
            val lossless = runCatching {
                context.contentResolver.openInputStream(item.uri)?.use(EditFormats::isLosslessWebp)
            }.getOrNull() == true
            if (lossless) Output("image/webp", "webp", Bitmap.CompressFormat.WEBP_LOSSLESS, 100)
            else Output("image/webp", "webp", Bitmap.CompressFormat.WEBP_LOSSY)
        }
        // Everything Android can't write (HEIC, AVIF, JPEG XL, RAW…) is saved as JPEG.
        else -> Output("image/jpeg", "jpg", Bitmap.CompressFormat.JPEG)
    }

    /** Whether the edit can be written back into [item]'s own file: only the formats Android can write. */
    fun canReplace(item: MediaItem): Boolean =
        item.mimeType in setOf("image/jpeg", "image/png", "image/webp") && item.uri.scheme == "content"

    /** Photos the editor opens: anything Lumen shows as a still picture, outside Hidden's vault. */
    fun canEdit(item: MediaItem): Boolean =
        !item.isVideo && item.mimeType != "image/gif" && item.mimeType != "image/svg+xml" && !Vault.isVault(item)

    /**
     * [item]'s pixels, upright, no longer than [maxSide] on the long side (never enlarged), as a
     * bitmap that can be drawn anywhere. Through Coil, so every format Lumen shows can be edited.
     */
    suspend fun decode(context: Context, item: MediaItem, maxSide: Int): Bitmap? {
        // Camera RAW: developed by LibRaw at 16 bits when it's there (see RawDecoder).
        if (RawDecoder.isRaw(item)) RawDecoder.decode(context, item, maxSide)?.let { return it }
        val longest = max(item.width, item.height)
        val request = ImageRequest.Builder(context)
            .data(item.uri)
            .apply {
                // Only ever scaled down. A photo whose size MediaStore doesn't know (JPEG XL) comes whole.
                if (longest > maxSide) size(maxSide, maxSide).scale(Scale.FIT) else size(Size.ORIGINAL)
            }
            .allowHardware(false)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .build()
        return (SingletonImageLoader.get(context).execute(request).image as? BitmapImage)?.bitmap
    }

    /**
     * A new photo next to [item] (or in Pictures/Edited), named after it, made from [source] (its
     * kept original, when the edit was made from that). Returns whether it was saved.
     */
    suspend fun saveCopy(context: Context, item: MediaItem, edit: PhotoEdit, source: MediaItem = item, ai: AiMasks? = null): Boolean = withContext(Dispatchers.IO + NonCancellable) {
        val output = output(context, item)
        val file = encode(context, source, edit, output, ai) ?: return@withContext false
        try {
            val name = "${item.name.substringBeforeLast('.', item.name)}_edited.${output.extension}"
            val resolver = context.contentResolver
            // Next to the original if MediaStore lets Lumen add files there, else Pictures/Edited.
            for ((folder, volume) in listOf(item.relativePath to item.volume, "Pictures/Edited/" to MediaStore.VOLUME_EXTERNAL_PRIMARY)) {
                val uri = runCatching {
                    resolver.insert(
                        MediaStore.Images.Media.getContentUri(volume),
                        ContentValues().apply {
                            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                            put(MediaStore.MediaColumns.MIME_TYPE, output.mime)
                            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
                            // Keeps the copy beside its original in the timeline.
                            put(MediaStore.MediaColumns.DATE_TAKEN, item.takenAt)
                            put(MediaStore.MediaColumns.IS_PENDING, 1)
                        },
                    )
                }.getOrNull() ?: continue
                val ok = runCatching {
                    resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } } != null
                }.getOrDefault(false)
                if (!ok) {
                    resolver.delete(uri, null, null)
                    return@withContext false
                }
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                // For Copy Edit on the copy later.
                runCatching { EditRecipes.savedCopy(context, android.content.ContentUris.parseId(uri), edit) }
                return@withContext true
            }
            false
        } finally {
            file.delete()
        }
    }

    /**
     * Paste Edit: [colors] onto each of [items], keeping each one's own crop and turn (and
     * starting from its kept original when it has one). As new copies, or over the photos when
     * [replace] (the caller holds write access; formats that can't be replaced get a copy).
     * Returns how many worked.
     */
    suspend fun paste(context: Context, items: List<MediaItem>, colors: PhotoEdit, replace: Boolean): Int {
        var done = 0
        for (item in items) {
            if (!canEdit(item)) continue
            val opening = withContext(Dispatchers.IO) { runCatching { EditOriginals.opening(context, item) }.getOrNull() }
                ?: EditOriginals.Opening(item, PhotoEdit(), hasOriginal = false)
            val edit = opening.edit.withColorsOf(colors)
            val ok = if (replace && canReplace(item)) replace(context, item, edit, opening) else saveCopy(context, item, edit, opening.source)
            if (ok) done++
        }
        return done
    }

    /**
     * Writes the edit over [item]'s own file. The caller must hold write access to it.
     *
     * The new picture is fully made first. The original is then kept in Lumen's storage (the first
     * time only: see [EditOriginals]) and written over through [SafeOverwrite], so a failure, a
     * full disk or Lumen being killed part-way leaves the original as it was. Once started, the
     * write finishes even if the editor closes.
     */
    suspend fun replace(
        context: Context,
        item: MediaItem,
        edit: PhotoEdit,
        opening: EditOriginals.Opening = EditOriginals.Opening(item, PhotoEdit(), hasOriginal = false),
        ai: AiMasks? = null,
    ): Boolean = withContext(Dispatchers.IO + NonCancellable) {
        // Redacted photos are saved as copies only: Replace keeps the original (for Revert, and
        // Photo Edits backups), so what was covered would still be on the phone and in backups.
        if (!canReplace(item) || edit.isRedacted) return@withContext false
        // From the original when the edit was made from it: saving again never loses quality.
        val file = encode(context, opening.source, edit, output(context, item), ai) ?: return@withContext false
        try {
            val written = runCatching {
                SafeOverwrite.replace(context, SafeOverwrite.ContentTarget(context.contentResolver, item.uri), file) { original ->
                    EditOriginals.keep(context, item, original)
                }
            }
            written.exceptionOrNull()?.let { android.util.Log.e("PhotoEditSaver", "Replace failed for ${item.name}", it) }
            // MediaStore reads the new size and modified time, which also refreshes every cached
            // image. After a failure too: the file is back as it was, but rewritten.
            runCatching { MediaFiles.rescan(context, item) }
            if (written.isSuccess) {
                // The first save keeps the original, so this edit is from it too.
                val fromOriginal = opening.fromOriginal || !opening.hasOriginal
                val (modified, size) = MediaFiles.stat(context, item) ?: (null to null)
                runCatching { EditOriginals.saved(context, item, edit, fromOriginal, modified, size) }
                    .onFailure { android.util.Log.w("PhotoEditSaver", "Edit not kept for ${item.name}", it) }
            }
            written.isSuccess
        } finally {
            file.delete()
        }
    }

    /**
     * Puts [item]'s kept original back over it (Revert), then lets the original go. The caller
     * must hold write access. Returns whether it worked; the photo is as it was if not.
     */
    suspend fun revert(context: Context, item: MediaItem): Boolean = withContext(Dispatchers.IO + NonCancellable) {
        val original = EditOriginals.original(context, item) ?: return@withContext false
        val written = runCatching {
            SafeOverwrite.replace(context, SafeOverwrite.ContentTarget(context.contentResolver, item.uri), original)
        }
        written.exceptionOrNull()?.let { android.util.Log.e("PhotoEditSaver", "Revert failed for ${item.name}", it) }
        runCatching { MediaFiles.rescan(context, item) }
        if (written.isSuccess) EditOriginals.forget(context, item.id)
        written.isSuccess
    }

    /** The edited picture as a finished file in Lumen's cache, EXIF included; null if it couldn't be made. */
    private suspend fun encode(context: Context, item: MediaItem, edit: PhotoEdit, output: Output, ai: AiMasks?): File? {
        val edited = rendered(context, item, edit, ai) ?: return null
        val file = File.createTempFile("edit", ".${output.extension}", context.cacheDir)
        val ok = runCatching {
            file.outputStream().use { check(edited.compress(output.format, output.quality, it)) }
            val width = edited.width
            val height = edited.height
            val ultraHdr = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && edited.hasGainmap() &&
                output.format == Bitmap.CompressFormat.JPEG
            edited.recycle()
            copyExif(context, item, file, width, height, keepXmp = !ultraHdr && !edit.isRedacted, keepPersonal = !edit.isRedacted)
        }.isSuccess
        if (!ok) {
            edited.recycle()
            file.delete()
        }
        return file.takeIf { ok }
    }

    /**
     * The edited picture: on the GPU at full size ([GlExport]); on the CPU at up to [MaxSide] if
     * the GPU path can't (no OpenGL ES 3, a format it can't read, too little memory).
     */
    private suspend fun rendered(context: Context, item: MediaItem, edit: PhotoEdit, ai: AiMasks?): Bitmap? {
        val picture = runCatching { GlExport.render(context, item, edit, ai) }
            .onFailure { android.util.Log.w("PhotoEditSaver", "GPU save failed for ${item.name}; saving on the CPU", it) }
            .getOrNull() ?: run {
                val source = runCatching { decode(context, item, MaxSide) }.getOrNull() ?: return null
                val masks = ai ?: runCatching { if (EditAiMasks.needed(edit)) EditAiMasks.of(context, source, edit) else null }.getOrNull()
                runCatching { PhotoEditRenderer.render(source, edit, masks) }.also { source.recycle() }.getOrNull()
            } ?: return null
        // Text last, over the finished picture, as the preview draws it.
        if (edit.texts.isNotEmpty()) {
            val canvas = android.graphics.Canvas(picture)
            TextOverlays.draw(context, canvas, edit.texts, picture.width, picture.height)
        }
        return picture
    }

    /**
     * Camera, lens, exposure, date, place and the photographer's own fields carry over, and the
     * original's XMP (ratings, captions from other apps) unless it describes parts the edit drops.
     * [keepXmp] is false for an Ultra HDR JPEG, whose own XMP describes its gain map. The pixels
     * are upright now, so the orientation resets.
     */
    private fun copyExif(context: Context, item: MediaItem, file: File, width: Int, height: Int, keepXmp: Boolean, keepPersonal: Boolean = true) {
        runCatching {
            val source = context.contentResolver.openInputStream(item.uri)?.use { ExifInterface(it) }
            val exif = ExifInterface(file)
            if (source != null) {
                // A redacted copy is for sharing: where it was taken, and who took it with which camera, stay behind.
                val tags = if (keepPersonal) ImageExport.CopiedTags else ImageExport.CopiedTags.filterNot(ImageExport::isPersonalTag)
                for (tag in tags) source.getAttribute(tag)?.let { exif.setAttribute(tag, it) }
                if (keepXmp) {
                    source.getAttribute(ExifInterface.TAG_XMP)?.takeIf(EditFormats::xmpCanCarryOver)
                        ?.let { exif.setAttribute(ExifInterface.TAG_XMP, it) }
                }
            }
            // Without a date of its own, a rescan would date the photo to the moment it was edited.
            ImageExport.stampDate(exif, item.takenAt)
            exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            exif.setAttribute(ExifInterface.TAG_PIXEL_X_DIMENSION, width.toString())
            exif.setAttribute(ExifInterface.TAG_PIXEL_Y_DIMENSION, height.toString())
            exif.saveAttributes()
        }
    }

    /**
     * The longest side an edit is saved at on the CPU, when the GPU path can't save it. Bigger
     * photos (50 MP phone cameras) are scaled to it: the original and the edited picture are both
     * in memory at once. The GPU path saves at full size.
     */
    const val MaxSide = 6144
    private const val Quality = 95
}
