package com.subhashh.lumen.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.ParcelFileDescriptor
import coil3.BitmapImage
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.ContentMetadata
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.decode.ImageSource
import coil3.decode.StaticImageDecoder
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.size.Dimension
import coil3.size.Size
import coil3.toAndroidUri
import com.subhashh.lumen.data.edit.RawDecoder
import java.io.File
import kotlin.math.roundToInt

/**
 * Camera RAW photos the right way up. Android's decoder shows a RAW file as the sensor saw it: the
 * turn the camera wrote down (EXIF orientation) is ignored, so portraits lay on their side.
 */
object RawStill {

    /**
     * What's left to turn after Android decoded a [width]×[height] picture from a RAW file with
     * this EXIF [orientation]. Sensors are wider than tall, so a picture that should end up on its
     * side but came out tall was turned already (some cameras' previews carry their own orientation).
     */
    fun turnLeft(width: Int, height: Int, orientation: Int): Int {
        val sideways = orientation in ExifInterface.ORIENTATION_TRANSPOSE..ExifInterface.ORIENTATION_ROTATE_270
        return if (sideways && height > width) ExifInterface.ORIENTATION_NORMAL else orientation
    }

    /** [bitmap], as decoded by Android, turned (and mirrored) as [orientation] says. */
    fun upright(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (turnLeft(bitmap.width, bitmap.height, orientation)) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.setRotate(270f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    /** The RAW file at [uri], upright, no longer than [maxSide]; for Lumen AI, which reads outside Coil. */
    fun decode(context: Context, uri: Uri, maxSide: Int): Bitmap {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            val scale = maxSide.toFloat() / maxOf(info.size.width, info.size.height)
            if (scale < 1f) {
                decoder.setTargetSize(
                    (info.size.width * scale).roundToInt().coerceAtLeast(1),
                    (info.size.height * scale).roundToInt().coerceAtLeast(1),
                )
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        return upright(bitmap, orientation(context.contentResolver.openFileDescriptor(uri, "r")))
    }

    internal fun orientation(source: ImageSource, context: Context): Int {
        val metadata = source.metadata
        val file = source.fileOrNull()
        return when {
            metadata is ContentMetadata -> orientation(runCatching { context.contentResolver.openFileDescriptor(metadata.uri.toAndroidUri(), "r") }.getOrNull())
            file != null -> orientation(runCatching { ParcelFileDescriptor.open(File(file.toString()), ParcelFileDescriptor.MODE_READ_ONLY) }.getOrNull())
            // Encrypted Hidden: only in memory.
            else -> runCatching { source.source().peek().inputStream().use { orientation(ExifInterface(it)) } }
                .getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        }
    }

    private fun orientation(file: ParcelFileDescriptor?): Int =
        runCatching { file?.use { orientation(ExifInterface(it.fileDescriptor)) } }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

    private fun orientation(exif: ExifInterface) =
        exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
}

/** RAW files through Android's decoder, then turned upright ([RawStill]). */
class RawStillDecoder(private val inner: Decoder, private val orientation: Int) : Decoder {

    override suspend fun decode(): DecodeResult? {
        val result = inner.decode() ?: return null
        val bitmap = (result.image as? BitmapImage)?.bitmap ?: return result
        return DecodeResult(RawStill.upright(bitmap, orientation).asImage(), result.isSampled)
    }

    class Factory : Decoder.Factory {
        private val static = StaticImageDecoder.Factory()

        override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder? {
            if (!RawDecoder.isRaw(result.mimeType.orEmpty(), "")) return null
            // Before the decoder takes the source.
            val orientation = RawStill.orientation(result.source, options.context)
            // The size asked for is the upright one: by its longer side it fits either way round.
            val width = options.size.width
            val height = options.size.height
            val square = if (width is Dimension.Pixels && height is Dimension.Pixels) {
                maxOf(width.px, height.px).let { Size(it, it) }
            } else {
                options.size
            }
            return static.create(result, options.copy(size = square), imageLoader)?.let { RawStillDecoder(it, orientation) }
        }
    }
}
