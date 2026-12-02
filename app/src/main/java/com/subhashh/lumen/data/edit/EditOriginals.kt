package com.subhashh.lumen.data.edit

import android.content.Context
import com.subhashh.lumen.data.MediaItem
import java.io.File
import java.io.FileOutputStream
import java.util.Properties

/**
 * The originals of photos saved with Replace Original, kept in Lumen's own storage so the edit can
 * be undone (Revert). One per photo, and always the first original: editing an edited photo again
 * keeps what the camera made, not the earlier edit.
 *
 * Each original is `<media id>.<extension>` with a `<media id>.properties` beside it naming the
 * file it came from, so it can go back even if the photo was renamed or moved since.
 */
object EditOriginals {

    fun folder(context: Context) = File(context.filesDir, "edit-originals")

    /** [item]'s kept original, if it has one. */
    fun original(context: Context, item: MediaItem): File? = original(folder(context), item.id)

    internal fun original(folder: File, id: Long): File? =
        folder.listFiles { file -> file.name.startsWith("$id.") && !file.name.endsWith(".properties") && !file.name.endsWith(".part") }
            ?.firstOrNull()

    /** Keeps [contents] (a synced copy of [item]'s file) as its original, unless one is kept already. */
    fun keep(context: Context, item: MediaItem, contents: File) = keep(
        folder(context), item.id, item.name.substringAfterLast('.', "bin").lowercase(), contents,
        mapOf(
            "name" to item.name,
            "relativePath" to item.relativePath,
            "mimeType" to item.mimeType,
            "takenAt" to item.takenAt.toString(),
            "keptAt" to System.currentTimeMillis().toString(),
        ),
    )

    internal fun keep(folder: File, id: Long, extension: String, contents: File, details: Map<String, String>) {
        if (original(folder, id) != null) return
        folder.mkdirs()
        // Written under a temporary name, synced, then renamed: a half-written original is never
        // mistaken for a whole one.
        val part = File(folder, "$id.$extension.part")
        FileOutputStream(part).use { out ->
            contents.inputStream().use { it.copyTo(out) }
            out.flush()
            out.fd.sync()
        }
        check(part.length() == contents.length()) { "Kept ${part.length()} of ${contents.length()} bytes" }
        FileOutputStream(File(folder, "$id.properties")).use { out ->
            Properties().apply { details.forEach { (key, value) -> setProperty(key, value) } }.store(out, null)
            out.fd.sync()
        }
        check(part.renameTo(File(folder, "$id.$extension"))) { "Couldn't keep the original of $id" }
    }

    /** The space kept originals take, in bytes. */
    fun size(context: Context): Long = folder(context).listFiles()?.sumOf { it.length() } ?: 0L
}
