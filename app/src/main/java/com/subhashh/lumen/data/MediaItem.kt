package com.subhashh.lumen.data

import android.net.Uri
import android.provider.MediaStore
import androidx.compose.runtime.Immutable

@Immutable
data class MediaItem(
    val id: Long,
    val uri: Uri,
    val mimeType: String,
    val isVideo: Boolean,
    /** Epoch millis: EXIF capture time, else file modified time. */
    val takenAt: Long,
    val durationMs: Long,
    val isFavorite: Boolean,
    /** Folder the file lives in, e.g. "DCIM/Camera/". */
    val relativePath: String,
    val bucketId: Long,
    val bucketName: String,
    /** Display dimensions (EXIF rotation applied); 0 when unknown. */
    val width: Int,
    val height: Int,
    /** DATE_MODIFIED (seconds): changes whenever the file does (rotate, edit), so it versions every cached image of it. */
    val modified: Long,
    /** File name, e.g. "IMG_20240312_101500.jpg"; search matches on it. */
    val name: String = "",
    /** Bytes; 0 when unknown. For sorting by size. */
    val size: Long = 0,
    /** HDR video (PQ or HLG: HDR10, HDR10+, Dolby Vision's base layer, HLG). */
    val hdrVideo: Boolean = false,
    /** MediaStore's name for the storage it's on: the phone's own, or an SD card's. [relativePath] is within it. */
    val volume: String = MediaStore.VOLUME_EXTERNAL_PRIMARY,
)
