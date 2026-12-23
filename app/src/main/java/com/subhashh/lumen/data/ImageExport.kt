package com.subhashh.lumen.data

import com.subhashh.lumen.R
import androidx.annotation.StringRes
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import androidx.exifinterface.media.ExifInterface
import android.os.Build
import android.provider.MediaStore
import coil3.BitmapImage
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.size.Scale
import coil3.size.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/** Resize / Convert: new copies of photos at another size or in another format. Originals are never touched. */
object ImageExport {

    /** How big the copy is. Named sizes cap the longer side and never enlarge. */
    enum class Target(@StringRes val label: Int, val suffix: String, val longSide: Int?, val percent: Int?) {
        Original(R.string.data_export_original, "copy", null, null),
        UHD(R.string.data_export_4k, "4k", 3840, null),
        FullHD(R.string.data_export_1080p, "1080p", 1920, null),
        HD(R.string.data_export_720p, "720p", 1280, null),
        Half(R.string.data_export_50, "50", null, 50),
        Quarter(R.string.data_export_25, "25", null, 25),
    }

    enum class Format(@StringRes val label: Int, val mime: String?, val extension: String?) {
        Same(R.string.data_export_same, null, null),
        Jpeg(R.string.data_export_jpeg, "image/jpeg", "jpg"),
        Png(R.string.data_export_png, "image/png", "png"),
        Webp(R.string.data_export_webp, "image/webp", "webp"),
    }

    enum class Quality(@StringRes val label: Int, val value: Int) { High(R.string.data_detail_high, 95), Medium(R.string.data_size_medium, 85), Small(R.string.data_size_small, 70) }

    /** Formats Lumen can write; anything else (HEIC, AVIF, RAW…) becomes JPEG under "Same as Original". */
    private val Writable = mapOf("image/jpeg" to Format.Jpeg, "image/png" to Format.Png, "image/webp" to Format.Webp)

    data class Result(val saved: Int, val failed: Int, val folders: Set<String>)

    /** Saves a resized / converted copy of each photo next to it (or in Pictures/Resized). */
    suspend fun export(
        context: Context,
        items: List<MediaItem>,
        target: Target,
        format: Format,
        quality: Quality,
    ): Result = withContext(Dispatchers.IO) {
        var saved = 0
        var failed = 0
        val folders = HashSet<String>()
        for (item in items) {
            val out = if (format == Format.Same) Writable[item.mimeType] ?: Format.Jpeg else format
            val folder = runCatching { save(context, item, target, out, quality) }.getOrNull()
            if (folder != null) {
                saved++
                folders += folder
            } else {
                failed++
            }
        }
        Result(saved, failed, folders)
    }

    /** One copy; returns the folder it went into, or null on failure. */
    private suspend fun save(context: Context, item: MediaItem, target: Target, format: Format, quality: Quality): String? {
        val bitmap = decode(context, item, target) ?: return null
        val base = item.name.substringBeforeLast('.', item.name)
        val sameType = format.mime == item.mimeType
        // IMG_1_1080p.jpg; a straight conversion keeps the name (IMG_1.jpg from IMG_1.heic).
        val name = when {
            target != Target.Original -> "${base}_${target.suffix}.${format.extension}"
            sameType -> "${base}_copy.${format.extension}"
            else -> "$base.${format.extension}"
        }
        // Next to the original if MediaStore lets us add files there, else Pictures/Resized.
        for ((folder, volume) in listOf(item.relativePath to item.volume, "Pictures/Resized/" to MediaStore.VOLUME_EXTERNAL_PRIMARY)) {
            val uri = runCatching {
                context.contentResolver.insert(
                    MediaStore.Images.Media.getContentUri(volume),
                    ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                        put(MediaStore.MediaColumns.MIME_TYPE, format.mime)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
                        // Keeps the copy beside its original in the timeline.
                        put(MediaStore.MediaColumns.DATE_TAKEN, item.takenAt)
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    },
                )
            }.getOrNull() ?: continue
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    bitmap.compress(compressFormat(format), quality.value, stream)
                } == true
            }.getOrDefault(false)
            if (ok && format == Format.Jpeg) copyExif(context, item, uri)
            if (!ok) {
                context.contentResolver.delete(uri, null, null)
                return null
            }
            context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            return folder
        }
        return null
    }

    /** Decoded through Coil, so every format Lumen can show (HEIC, AVIF, RAW…) can be converted. */
    private suspend fun decode(context: Context, item: MediaItem, target: Target): Bitmap? {
        val longest = max(item.width, item.height).takeIf { it > 0 }
        val cap = when {
            target.longSide != null -> longest?.let { minOf(it, target.longSide) } ?: target.longSide
            target.percent != null -> longest?.let { (it * target.percent / 100f).roundToInt() }
            else -> null
        }
        val request = ImageRequest.Builder(context)
            .data(item.uri)
            .apply { if (cap != null) size(cap, cap).scale(Scale.FIT) else size(Size.ORIGINAL) }
            .allowHardware(false)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .build()
        return (SingletonImageLoader.get(context).execute(request).image as? BitmapImage)?.bitmap
    }

    @Suppress("DEPRECATION")
    private fun compressFormat(format: Format): Bitmap.CompressFormat = when (format) {
        Format.Png -> Bitmap.CompressFormat.PNG
        Format.Webp -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        else -> Bitmap.CompressFormat.JPEG
    }

    /** Camera, date and location carry over to JPEG copies; the pixels are already upright, so orientation resets. */
    private fun copyExif(context: Context, item: MediaItem, uri: android.net.Uri) {
        runCatching {
            val source = context.contentResolver.openInputStream(item.uri)?.use { ExifInterface(it) }
            context.contentResolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                val exif = ExifInterface(pfd.fileDescriptor)
                if (source != null) {
                    for (tag in CopiedTags) source.getAttribute(tag)?.let { exif.setAttribute(tag, it) }
                }
                stampDate(exif, item.takenAt)
                exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
                exif.saveAttributes()
            }
        }
    }

    /**
     * Dates [exif] to [takenAt], unless it already says when and in which time zone. The zone
     * matters: given a date without one, MediaStore guesses it from the file's modified time, and
     * a copy made later than its photo lands minutes or hours away from it in the library.
     */
    internal fun stampDate(exif: ExifInterface, takenAt: Long) {
        if (exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) != null &&
            exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL) != null
        ) return
        // The camera's own date without a time zone: keep its wall clock, and add the offset that
        // puts it at [takenAt] (rewriting it in today's zone moved the time of day).
        val wall = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.let { text ->
            runCatching { java.time.LocalDateTime.parse(text.trim(), java.time.format.DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")) }.getOrNull()
        }
        if (wall != null) {
            val seconds = wall.toEpochSecond(java.time.ZoneOffset.UTC) - takenAt / 1000
            // A real offset: within ±14 h, in quarter hours. Otherwise the instant is from elsewhere.
            if (kotlin.math.abs(seconds) <= 14 * 3600 && seconds % 900 == 0L) {
                exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, java.time.ZoneOffset.ofTotalSeconds(seconds.toInt()).id.let { if (it == "Z") "+00:00" else it })
                return
            }
        }
        val date = Date(takenAt)
        exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(date))
        // "+05:30"; the pattern writes UTC as "Z", which EXIF doesn't have.
        val offset = SimpleDateFormat("XXX", Locale.US).format(date)
        exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, if (offset == "Z") "+00:00" else offset)
    }

    /**
     * Everything about how and where a photo was taken, and who took it. Left out on purpose: the
     * orientation and sizes (the copy's pixels are new), thumbnails, the original's unique id and
     * software, and maker notes (camera-specific, often tied to the original's layout).
     */
    /**
     * Whether [tag] says where the photo was taken, who took or owns it, which camera or lens took
     * it (serial numbers), or carries someone's caption: left out of redacted copies, made to share.
     */
    internal fun isPersonalTag(tag: String): Boolean = tag.startsWith("GPS") || tag in PersonalTags

    private val PersonalTags = setOf(
        ExifInterface.TAG_ARTIST, ExifInterface.TAG_CAMERA_OWNER_NAME,
        ExifInterface.TAG_BODY_SERIAL_NUMBER, ExifInterface.TAG_LENS_SERIAL_NUMBER,
        ExifInterface.TAG_IMAGE_DESCRIPTION, ExifInterface.TAG_USER_COMMENT,
    )

    internal val CopiedTags = listOf(
        // When
        ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED, ExifInterface.TAG_DATETIME,
        ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_DIGITIZED, ExifInterface.TAG_OFFSET_TIME,
        ExifInterface.TAG_SUBSEC_TIME, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
        // Camera and lens
        ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_BODY_SERIAL_NUMBER,
        ExifInterface.TAG_LENS_MAKE, ExifInterface.TAG_LENS_MODEL, ExifInterface.TAG_LENS_SPECIFICATION,
        ExifInterface.TAG_LENS_SERIAL_NUMBER,
        // Exposure
        ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_APERTURE_VALUE, ExifInterface.TAG_MAX_APERTURE_VALUE,
        ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_SHUTTER_SPEED_VALUE, ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
        ExifInterface.TAG_EXPOSURE_PROGRAM, ExifInterface.TAG_EXPOSURE_MODE, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
        ExifInterface.TAG_BRIGHTNESS_VALUE, ExifInterface.TAG_METERING_MODE, ExifInterface.TAG_FLASH,
        ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_LIGHT_SOURCE, ExifInterface.TAG_SCENE_CAPTURE_TYPE,
        ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, ExifInterface.TAG_DIGITAL_ZOOM_RATIO,
        ExifInterface.TAG_SUBJECT_DISTANCE, ExifInterface.TAG_SUBJECT_DISTANCE_RANGE,
        // Place
        ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_IMG_DIRECTION, ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
        ExifInterface.TAG_GPS_SPEED, ExifInterface.TAG_GPS_SPEED_REF,
        ExifInterface.TAG_GPS_PROCESSING_METHOD, ExifInterface.TAG_GPS_MAP_DATUM, ExifInterface.TAG_GPS_DOP,
        ExifInterface.TAG_GPS_H_POSITIONING_ERROR,
        // Who and what
        ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT, ExifInterface.TAG_CAMERA_OWNER_NAME,
        ExifInterface.TAG_IMAGE_DESCRIPTION, ExifInterface.TAG_USER_COMMENT,
    )
}
