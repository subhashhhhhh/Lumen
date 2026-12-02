package com.subhashh.lumen.data.edit

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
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
 * file it came from, so it can go back even if the photo was renamed or moved since. Beside them,
 * `<media id>.recipe` is the edit last saved over the photo, made from the original: reopening
 * the photo starts from the original with that edit, so saving again never loses quality.
 */
object EditOriginals {

    fun folder(context: Context) = File(context.filesDir, "edit-originals")

    /** [item]'s kept original, if it has one. */
    fun original(context: Context, item: MediaItem): File? = original(folder(context), item.id)

    internal fun original(folder: File, id: Long): File? =
        folder.listFiles { file -> file.name.startsWith("$id.") && file.name.substringAfterLast('.') !in NotOriginals }
            ?.firstOrNull()

    private val NotOriginals = setOf("properties", "part", "recipe")

    /** What the editor starts from for a photo. */
    data class Opening(
        /** The picture to edit: the kept original (as a file) when [edit] is made from it, else the photo itself. */
        val source: MediaItem,
        /** The edit saved over the photo, to carry on with; no edit when there's none or the photo changed since. */
        val edit: PhotoEdit,
        /** Whether there's an original to go back to (Revert). */
        val hasOriginal: Boolean,
    ) {
        val fromOriginal: Boolean get() = source.uri.scheme == "file"
    }

    /**
     * Where editing [item] starts. If it was saved over with Replace Original and hasn't changed
     * since (same modified time and size as Lumen left it), from its original with the saved edit.
     * If another app changed it since, from the photo as it is now; Revert still has the original.
     * Reads a few small files: call off the main thread.
     */
    fun opening(context: Context, item: MediaItem): Opening {
        val folder = folder(context)
        val file = original(folder, item.id) ?: return Opening(item, PhotoEdit(), hasOriginal = false)
        val details = details(folder, item.id)
        val untouched = details?.getProperty(KeyEditedModified)?.toLongOrNull() == item.modified &&
            (item.size <= 0 || details.getProperty(KeyEditedSize)?.toLongOrNull() == item.size)
        val recipe = (if (untouched) File(folder, "${item.id}.recipe").takeIf { it.isFile }?.readText()?.let(PhotoEdit::decode) else null)
            ?: return Opening(item, PhotoEdit(), hasOriginal = true)
        // The original's own size, upright: the editor's decoders size their pictures by it.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(file.path, it) }
        val turned = runCatching { ExifInterface(file).rotationDegrees % 180 == 90 }.getOrDefault(false)
        val source = item.copy(
            uri = Uri.fromFile(file),
            mimeType = details?.getProperty("mimeType") ?: item.mimeType,
            width = if (turned) bounds.outHeight else bounds.outWidth,
            height = if (turned) bounds.outWidth else bounds.outHeight,
            size = file.length(),
        )
        return Opening(source, recipe, hasOriginal = true)
    }

    /**
     * After an edit was saved over [item]: [edit] is kept when it was made from the original
     * ([fromOriginal]), with the photo's new [modified] time and [size] to tell later whether
     * another app changed it. An edit made from an already edited picture isn't kept: it can't be
     * replayed on the original.
     */
    fun saved(context: Context, item: MediaItem, edit: PhotoEdit, fromOriginal: Boolean, modified: Long?, size: Long?) {
        val folder = folder(context)
        val recipe = File(folder, "${item.id}.recipe")
        val details = details(folder, item.id) ?: return
        if (fromOriginal && modified != null) {
            recipe.writeText(edit.encode())
            details.setProperty(KeyEditedModified, modified.toString())
            if (size != null) details.setProperty(KeyEditedSize, size.toString()) else details.remove(KeyEditedSize)
        } else {
            recipe.delete()
            details.remove(KeyEditedModified)
            details.remove(KeyEditedSize)
        }
        File(folder, "${item.id}.properties").outputStream().use { details.store(it, null) }
    }

    private fun details(folder: File, id: Long): Properties? =
        File(folder, "$id.properties").takeIf { it.isFile }
            ?.let { file -> runCatching { file.inputStream().use { Properties().apply { load(it) } } }.getOrNull() }

    /** How many photos have a kept original. */
    fun count(context: Context): Int = folder(context).listFiles { file -> file.name.endsWith(".properties") }?.size ?: 0

    /** Deletes every kept original: Revert is then gone for every edited photo. */
    fun removeAll(context: Context) {
        folder(context).deleteRecursively()
    }

    private const val KeyEditedModified = "editedModified"
    private const val KeyEditedSize = "editedSize"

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

    /** Deletes [id]'s kept original, if any (its photo went into the encrypted vault). */
    fun forget(context: Context, id: Long) = forget(folder(context), id)

    internal fun forget(folder: File, id: Long) {
        folder.listFiles { file -> file.name.startsWith("$id.") }?.forEach { it.delete() }
    }

    /**
     * Lets go of originals whose photo is gone: deleted for good, hidden, or moved out of Lumen's
     * sight. A photo must be missing from [present] (the library and Recently Deleted) for
     * [MissingDays] in a row first, so an SD card taken out for a day loses nothing. Call only
     * with the whole library (never with "Select photos" access, which shows only some).
     */
    fun prune(context: Context, present: Set<Long>) = prune(folder(context), present, System.currentTimeMillis())

    internal fun prune(folder: File, present: Set<Long>, now: Long) {
        val details = folder.listFiles { file -> file.name.endsWith(".properties") } ?: return
        for (file in details) {
            val id = file.name.removeSuffix(".properties").toLongOrNull() ?: continue
            val properties = runCatching { file.inputStream().use { Properties().apply { load(it) } } }.getOrNull() ?: continue
            val missingSince = properties.getProperty(KeyMissingSince)?.toLongOrNull()
            when {
                id in present -> if (missingSince != null) {
                    properties.remove(KeyMissingSince)
                    file.outputStream().use { properties.store(it, null) }
                }
                missingSince == null -> {
                    properties.setProperty(KeyMissingSince, now.toString())
                    file.outputStream().use { properties.store(it, null) }
                }
                now - missingSince >= MissingDays * 86_400_000L -> forget(folder, id)
            }
        }
    }

    private const val KeyMissingSince = "missingSince"
    internal const val MissingDays = 7

    /** The space kept originals take, in bytes. */
    fun size(context: Context): Long = folder(context).listFiles()?.sumOf { it.length() } ?: 0L
}
