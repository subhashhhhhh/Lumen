package com.subhashh.lumen.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.LruCache
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import com.subhashh.lumen.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Immutable
data class GeoPoint(val latitude: Double, val longitude: Double)

@Immutable
data class CameraInfo(
    val device: String?,
    val lens: String?,
    val aperture: Double?,
    /** Seconds. */
    val exposure: Double?,
    val iso: Int?,
    val focalLengthMm: Double?,
    /** The same focal length on a 35 mm film camera: how wide or tight the shot is. */
    val focal35mm: Int? = null,
    /** Exposure compensation, in stops. */
    val exposureBias: Double? = null,
    val flashFired: Boolean? = null,
    val whiteBalanceManual: Boolean? = null,
)

/** What's inside a video file: its streams' formats. */
@Immutable
data class VideoInfo(
    /** "HEVC", "H.264", "AV1"… */
    val codec: String?,
    /** Bits per second, all streams. */
    val bitrate: Long?,
    /** "HDR10", "HLG", "Dolby Vision", or null for SDR. */
    val hdr: String?,
    /** Frames per second it was shot at, when that differs from playback (slow motion). */
    val captureFps: Float?,
    val audioCodec: String?,
    val audioChannels: Int?,
    val sampleRate: Int?,
)

@Immutable
data class MediaDetails(
    val fileName: String,
    val folder: String,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val mimeType: String,
    val camera: CameraInfo?,
    val location: GeoPoint?,
    /** False when GPS may exist but Android redacted it (ACCESS_MEDIA_LOCATION not granted). */
    val locationReadable: Boolean,
    val frameRate: Float?,
    /** The time zone the photo was taken in, from EXIF, e.g. "+02:00". */
    val offset: String? = null,
    /** Metres above sea level, from GPS. */
    val altitude: Double? = null,
    /** Compass direction the camera faced, degrees from north. */
    val direction: Double? = null,
    /** "Display P3", "sRGB", "BT.2020"… (photos). */
    val colorSpace: String? = null,
    /** Bits per colour channel, when more than 8 (photos). */
    val bitDepth: Int? = null,
    /** "Ultra HDR" for photos with a gain map. */
    val hdr: String? = null,
    /** A photo with a short video inside (Google and Samsung Motion Photos). */
    val motionPhoto: Boolean = false,
    /** What the file says about AI having made or changed it (its own labels only). */
    val ai: AiInfo? = null,
    val video: VideoInfo? = null,
    /** Where the file is, as a full path, and the storage it's on ("Internal storage", an SD card's name). */
    val path: String? = null,
    val volume: String? = null,
    /** Epoch milliseconds. */
    val dateAdded: Long? = null,
    val dateModified: Long? = null,
)

/** Reads per-item details on demand; too slow to do for every grid item. */
object MediaDetailsLoader {

    /** "Ultra HDR" when the photo has a gain map. Apart from [load]: finding out can mean decoding it. */
    suspend fun hdr(context: Context, item: MediaItem): String? = UltraHdr.fullHdrRatio(context, item)?.let { "Ultra HDR" }

    /** The last photos' details: the viewer reads them as each one settles, before anyone asks. */
    private val recent = LruCache<String, MediaDetails>(50)

    /** A file's version, where it is, and whether its location may be read: a change of any reads it again. */
    private fun key(context: Context, item: MediaItem) =
        "${item.uri}@${item.modified}:${item.relativePath}${item.name}:${canReadLocation(context)}"

    /** [load]'s answer when it's already there, to show from the first frame. */
    fun cached(context: Context, item: MediaItem): MediaDetails? =
        recent[key(context, item)]?.copy(hdr = UltraHdr.cached(item)?.let { "Ultra HDR" })

    /** Everything but [hdr]. Encrypted Hidden items are never kept. */
    suspend fun load(context: Context, item: MediaItem): MediaDetails {
        cached(context, item)?.let { return it }
        val key = key(context, item)
        return read(context, item).also { if (!com.subhashh.lumen.data.vault.Vault.isVault(item)) recent.put(key, it) }
    }

    /** Reads what the details sheet shows first, ahead of it opening. */
    suspend fun prepare(context: Context, item: MediaItem) {
        if (com.subhashh.lumen.data.vault.Vault.isVault(item)) return
        // The place names' table, read from the app on first use, takes a moment too.
        load(context, item).location?.let { withContext(Dispatchers.Default) { PlaceLookup.describe(context, it) } }
    }

    /** Where [item] was taken, and nothing else about it: for going through the whole library. Null when it doesn't say. */
    fun location(context: Context, item: MediaItem): GeoPoint? {
        val uri = if (ExternalMedia.isMediaStore(item.uri)) MediaStore.setRequireOriginal(item.uri) else item.uri
        val point = if (item.isVideo) {
            MediaMetadataRetriever().use { r ->
                r.setDataSource(context, uri)
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)?.let(::parseIso6709)
            }
        } else {
            readExif(context, uri)?.latLong?.let { GeoPoint(it[0], it[1]) }
        }
        // 0, 0 is what cameras write when they had no fix, not the Gulf of Guinea.
        return point?.takeIf { (it.latitude != 0.0 || it.longitude != 0.0) && it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0 }
    }

    internal fun canReadLocation(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED

    private suspend fun read(context: Context, item: MediaItem): MediaDetails = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var name = ""
        val folder = item.relativePath
        var size = 0L
        var width = 0
        var height = 0
        var orientation = 0
        var path: String? = null
        var volumeName: String? = null
        var dateAdded: Long? = null
        var dateModified: Long? = null
        if (item.uri.scheme == "content" && !ExternalMedia.isMediaStore(item.uri)) {
            // Opened from another app: only what that app's provider offers.
            resolver.query(item.uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    name = c.getString(0).orEmpty()
                    size = c.getLong(1)
                }
            }
            width = item.width
            height = item.height
        } else if (item.uri.scheme == "content") {
            resolver.query(
                ContentUris.withAppendedId(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), item.id),
                arrayOf(
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.WIDTH,
                    MediaStore.MediaColumns.HEIGHT,
                    MediaStore.MediaColumns.ORIENTATION,
                    // Deprecated for file access, still the simplest way to show where a file is.
                    @Suppress("DEPRECATION") MediaStore.MediaColumns.DATA,
                    MediaStore.MediaColumns.VOLUME_NAME,
                    MediaStore.MediaColumns.DATE_ADDED,
                    MediaStore.MediaColumns.DATE_MODIFIED,
                ),
                null,
                null,
                null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    name = c.getString(0).orEmpty()
                    size = c.getLong(1)
                    width = c.getInt(2)
                    height = c.getInt(3)
                    orientation = c.getInt(4)
                    path = c.getString(5)
                    volumeName = c.getString(6)
                    dateAdded = c.getLong(7).takeIf { it > 0 }?.times(1000)
                    dateModified = c.getLong(8).takeIf { it > 0 }?.times(1000)
                }
            }
        } else {
            // Hidden files aren't in MediaStore: read what we need from the file itself; vault
            // items carry it in their encrypted header.
            if (com.subhashh.lumen.data.vault.Vault.isVault(item)) {
                name = item.name
                size = item.size
            } else HiddenMedia.file(item)?.let { file ->
                name = file.name
                size = file.length()
                path = file.path
                dateModified = file.lastModified().takeIf { it > 0 }
            }
            width = item.width
            height = item.height
        }
        // MediaStore reports stored dimensions; show them as the photo is displayed.
        if (ExternalMedia.isMediaStore(item.uri) && orientation == 90 || orientation == 270) {
            width = height.also { height = width }
        }

        // Without ACCESS_MEDIA_LOCATION, Android strips GPS from the stream we're given.
        val canReadLocation = canReadLocation(context)
        // Only MediaStore Uris carry redacted GPS; file Uris (hidden items) are read as-is.
        val sourceUri = if (canReadLocation && ExternalMedia.isMediaStore(item.uri)) MediaStore.setRequireOriginal(item.uri) else item.uri

        var camera: CameraInfo? = null
        var location: GeoPoint? = null
        var frameRate: Float? = null
        var offset: String? = null
        var altitude: Double? = null
        var direction: Double? = null
        var colorSpace: String? = null
        var bitDepth: Int? = null
        var motionPhoto = false
        var video: VideoInfo? = null

        if (item.isVideo) {
            runCatching {
                MediaMetadataRetriever().use { retriever ->
                    retriever.setDataSource(context, sourceUri)
                    location = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)
                        ?.let(::parseIso6709)
                    val frames = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)
                        ?.toLongOrNull()
                    // MediaStore says 0 for some files (fragmented MP4s from ffmpeg): ask the file.
                    val durationMs = item.durationMs.takeIf { it > 0 }
                        ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0 }
                        ?: trackDurationMs(context, sourceUri)
                        ?: FragmentedMp4.durationMs(context, sourceUri)
                        ?: 0L
                    if (frames != null && durationMs > 0) frameRate = frames * 1000f / durationMs
                    val bitrate = sensibleBitrate(
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull(),
                        item.size, durationMs,
                    )
                    val capture = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull()
                    video = readTracks(context, sourceUri, item, bitrate)
                        .copy(captureFps = capture?.takeIf { c -> frameRate?.let { c > it * 1.5f } ?: (c > 60f) })
                }
            }
        } else {
            runCatching {
                // Through the file itself where there is one: a HEIC's EXIF can be anywhere in it, and
                // a stream has to be read up to it.
                readExif(context, sourceUri)?.let { exif ->
                    location = exif.latLong?.let { GeoPoint(it[0], it[1]) }
                    offset = (exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL) ?: exif.getAttribute(ExifInterface.TAG_OFFSET_TIME))
                        ?.trim()?.takeIf { it.isNotEmpty() }
                    if (location != null && exif.getAttribute(ExifInterface.TAG_GPS_ALTITUDE) != null) altitude = exif.getAltitude(0.0)
                    direction = exif.getAttributeDouble(ExifInterface.TAG_GPS_IMG_DIRECTION, -1.0).takeIf { it >= 0 }
                    // Google's and Samsung's XMP both name it.
                    motionPhoto = exif.getAttribute(ExifInterface.TAG_XMP)?.let { "MotionPhoto" in it || "MicroVideo" in it } == true
                    camera = CameraInfo(
                        device = deviceName(
                            exif.getAttribute(ExifInterface.TAG_MAKE),
                            exif.getAttribute(ExifInterface.TAG_MODEL),
                        ),
                        lens = exif.getAttribute(ExifInterface.TAG_LENS_MODEL)?.trim()?.takeIf { it.isNotEmpty() },
                        aperture = exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0).takeIf { it > 0 },
                        exposure = exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0).takeIf { it > 0 },
                        iso = exif.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0).takeIf { it > 0 },
                        focalLengthMm = exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0).takeIf { it > 0 },
                        focal35mm = exif.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, 0).takeIf { it > 0 },
                        exposureBias = exif.getAttribute(ExifInterface.TAG_EXPOSURE_BIAS_VALUE)
                            ?.let { exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_BIAS_VALUE, 0.0) },
                        flashFired = exif.getAttribute(ExifInterface.TAG_FLASH)
                            ?.let { exif.getAttributeInt(ExifInterface.TAG_FLASH, 0) and 1 == 1 },
                        whiteBalanceManual = exif.getAttribute(ExifInterface.TAG_WHITE_BALANCE)
                            ?.let { exif.getAttributeInt(ExifInterface.TAG_WHITE_BALANCE, 0) == 1 },
                    ).takeIf { it.device != null || it.aperture != null || it.iso != null }
                }
            }
        }

        if (!item.isVideo) {
            // The header alone says how the pixels are stored.
            runCatching {
                resolver.openInputStream(item.uri)?.use { stream ->
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeStream(stream, null, options)
                    colorSpace = options.outColorSpace?.let(::colorSpaceName)
                    bitDepth = when (options.outConfig) {
                        Bitmap.Config.RGBA_F16 -> 16
                        Bitmap.Config.RGBA_1010102 -> 10
                        else -> null
                    }
                }
            }
        }
        if (item.mimeType == "image/jxl" && (width <= 0 || height <= 0)) {
            // Android can't read a JPEG XL's size, so MediaStore has none: the bundled decoder can.
            runCatching {
                resolver.openInputStream(item.uri)?.use { it.readBytes() }
                    ?.let(com.awxkee.jxlcoder.JxlCoder::getSize)
                    ?.let { width = it.width; height = it.height }
            }
        }
        val ai = AiInfo.read(context, item.uri)

        MediaDetails(
            fileName = name,
            folder = folder,
            sizeBytes = size,
            width = width,
            height = height,
            mimeType = item.mimeType,
            camera = camera,
            location = location,
            locationReadable = canReadLocation,
            frameRate = frameRate,
            offset = offset,
            altitude = altitude,
            direction = direction,
            colorSpace = colorSpace,
            bitDepth = bitDepth,
            hdr = null,
            motionPhoto = motionPhoto,
            ai = ai,
            video = video,
            path = path,
            volume = volumeLabel(context, volumeName),
            dateAdded = dateAdded,
            dateModified = dateModified,
        )
    }

    private fun readExif(context: Context, uri: android.net.Uri): ExifInterface? =
        runCatching { context.contentResolver.openFileDescriptor(uri, "r")?.use { ExifInterface(it.fileDescriptor) } }.getOrNull()
            ?: context.contentResolver.openInputStream(uri)?.use { ExifInterface(it) }

    /**
     * A video's bitrate in bits a second: the file's own figure when it makes sense, else its size
     * over its length. Fragmented MP4s with no length in their header report Long.MAX_VALUE.
     */
    internal fun sensibleBitrate(reported: Long?, sizeBytes: Long, durationMs: Long): Long? {
        reported?.takeIf { it in 1..MaxBitrate }?.let { return it }
        if (sizeBytes <= 0 || durationMs <= 0) return null
        return (sizeBytes * 8_000.0 / durationMs).toLong().takeIf { it in 1..MaxBitrate }
    }

    /** No real video is faster than this (10 Gbps). */
    private const val MaxBitrate = 10_000_000_000L

    /** The longest track's length, from the file's own tracks; null if it doesn't say. */
    private fun trackDurationMs(context: Context, uri: android.net.Uri): Long? = runCatching {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            (0 until extractor.trackCount).maxOfOrNull { i ->
                val format = extractor.getTrackFormat(i)
                if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1000 else 0L
            }?.takeIf { it > 0 }
        } finally {
            extractor.release()
        }
    }.getOrNull()

    /** Each stream's format, from the file's track list. */
    private fun readTracks(context: Context, uri: android.net.Uri, item: MediaItem, bitrate: Long?): VideoInfo {
        var codec: String? = null
        var hdr: String? = null
        var audio: String? = null
        var channels: Int? = null
        var rate: Int? = null
        runCatching {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(context, uri, null)
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("video/") && codec == null) {
                        codec = codecName(mime)
                        if (mime == MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION) hdr = "Dolby Vision"
                        else if (format.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) {
                            hdr = when (format.getInteger(MediaFormat.KEY_COLOR_TRANSFER)) {
                                MediaFormat.COLOR_TRANSFER_ST2084 -> "HDR10"
                                MediaFormat.COLOR_TRANSFER_HLG -> "HLG"
                                else -> null
                            }
                        }
                    } else if (mime.startsWith("audio/") && audio == null) {
                        audio = codecName(mime)
                        if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                }
            } finally {
                extractor.release()
            }
        }
        // The library already spotted HDR video some other way (Dolby Vision's HEVC base layer).
        if (hdr == null && item.hdrVideo) hdr = "HDR"
        return VideoInfo(codec, bitrate, hdr, null, audio, channels, rate)
    }

    private fun codecName(mime: String) = when (mime) {
        MediaFormat.MIMETYPE_VIDEO_HEVC -> "HEVC"
        MediaFormat.MIMETYPE_VIDEO_AVC -> "H.264"
        MediaFormat.MIMETYPE_VIDEO_AV1 -> "AV1"
        MediaFormat.MIMETYPE_VIDEO_VP9 -> "VP9"
        MediaFormat.MIMETYPE_VIDEO_VP8 -> "VP8"
        MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION -> "Dolby Vision"
        MediaFormat.MIMETYPE_VIDEO_MPEG4 -> "MPEG-4"
        MediaFormat.MIMETYPE_VIDEO_H263 -> "H.263"
        MediaFormat.MIMETYPE_AUDIO_AAC -> "AAC"
        MediaFormat.MIMETYPE_AUDIO_OPUS -> "Opus"
        MediaFormat.MIMETYPE_AUDIO_AC3 -> "Dolby Digital"
        MediaFormat.MIMETYPE_AUDIO_EAC3 -> "Dolby Digital Plus"
        MediaFormat.MIMETYPE_AUDIO_AMR_NB, MediaFormat.MIMETYPE_AUDIO_AMR_WB -> "AMR"
        MediaFormat.MIMETYPE_AUDIO_MPEG -> "MP3"
        MediaFormat.MIMETYPE_AUDIO_FLAC -> "FLAC"
        MediaFormat.MIMETYPE_AUDIO_VORBIS -> "Vorbis"
        else -> mime.substringAfter('/').uppercase()
    }

    private fun colorSpaceName(space: ColorSpace): String = when (space) {
        ColorSpace.get(ColorSpace.Named.SRGB) -> "sRGB"
        ColorSpace.get(ColorSpace.Named.DISPLAY_P3) -> "Display P3"
        ColorSpace.get(ColorSpace.Named.ADOBE_RGB) -> "Adobe RGB"
        ColorSpace.get(ColorSpace.Named.BT2020) -> "BT.2020"
        ColorSpace.get(ColorSpace.Named.PRO_PHOTO_RGB) -> "ProPhoto RGB"
        ColorSpace.get(ColorSpace.Named.DCI_P3) -> "DCI-P3"
        else -> space.name
    }

    /** "Internal storage", or the SD card's own name, for a MediaStore volume. */
    private fun volumeLabel(context: Context, volume: String?): String? {
        if (volume == null) return null
        if (volume == MediaStore.VOLUME_EXTERNAL_PRIMARY) return context.getString(R.string.data_internal_storage)
        val storage = context.getSystemService(android.os.storage.StorageManager::class.java)
        return storage.storageVolumes.firstOrNull { it.mediaStoreVolumeName == volume }?.getDescription(context) ?: volume
    }

    /** "Google Pixel 9" rather than "Google Google Pixel 9" when the model repeats the make. */
    private fun deviceName(make: String?, model: String?): String? {
        val m = make?.trim().orEmpty()
        val d = model?.trim().orEmpty()
        return when {
            d.isEmpty() -> m.ifEmpty { null }
            m.isEmpty() || d.startsWith(m, ignoreCase = true) -> d
            else -> "$m $d"
        }
    }

    /** Video location metadata, e.g. "+37.4219-122.0840/" or "+37.4219-122.0840+010.000/". */
    private fun parseIso6709(value: String): GeoPoint? {
        val match = Regex("""([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?)""").find(value) ?: return null
        val lat = match.groupValues[1].toDoubleOrNull() ?: return null
        val lon = match.groupValues[2].toDoubleOrNull() ?: return null
        return if (lat == 0.0 && lon == 0.0) null else GeoPoint(lat, lon)
    }
}
