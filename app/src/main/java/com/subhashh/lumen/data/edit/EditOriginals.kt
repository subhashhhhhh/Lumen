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

    /** Whether [file], in [folder], is a kept original (not its details, recipe or a part-written file). */
    fun isOriginal(file: File) = file.name.substringAfterLast('.') !in NotOriginals

    /** Every kept original's file. */
    fun keptOriginals(context: Context): List<File> = folder(context).listFiles { file -> file.isFile && isOriginal(file) }?.toList().orEmpty()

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
        // Which file the original belongs to now: what a photo at its place must match to inherit it.
        if (modified != null) details.setProperty(KeyFileModified, modified.toString())
        if (size != null) details.setProperty(KeyFileSize, size.toString())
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
            KeyFileModified to item.modified.toString(),
            KeyFileSize to item.size.toString(),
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

    /** Deletes [id]'s kept original, if any. */
    fun forget(context: Context, id: Long) = forget(folder(context), id)

    internal fun forget(folder: File, id: Long) {
        folder.listFiles { file -> file.name.startsWith("$id.") }?.forEach { it.delete() }
    }

    /**
     * Lumen renamed or moved [id]'s photo: its kept original follows it, by its recorded place
     * (a move through the file system gives the photo a new id, found by that place).
     */
    fun moved(context: Context, id: Long, relativePath: String, name: String) {
        val folder = folder(context)
        val details = details(folder, id) ?: return
        details.setProperty(KeyRelativePath, relativePath)
        details.setProperty(KeyName, name)
        File(folder, "$id.properties").outputStream().use { details.store(it, null) }
    }

    /**
     * Lets go of originals whose photo is gone, and keeps up with photos that got a new id.
     *
     * A photo hidden and shown again (or moved by Lumen) comes back with a new MediaStore id at the
     * place its original records: its original, edit and details are filed under the new id
     * ([present] by place). A photo whose file is still on disk ([onDisk], at its place or as a
     * dot-file there) but not in the library is hidden: its original waits with no deadline. Any
     * other missing photo was deleted for good or moved out of sight: its original goes after
     * [MissingDays] in a row, so an SD card taken out for a day loses nothing. Call only with the
     * whole library (never with "Select photos" access, which shows only some).
     */
    fun prune(context: Context, present: List<MediaItem>, trash: Set<Long>) {
        val root = android.os.Environment.getExternalStorageDirectory()
        val ids = HashSet<Long>(present.size + trash.size).apply {
            present.mapTo(this) { it.id }
            addAll(trash)
        }
        val byPlace = present.associate { it.relativePath + it.name to Placed(it.id, it.size, it.modified) }
        prune(
            folder(context), ids, System.currentTimeMillis(),
            places = byPlace,
            onDisk = { relativePath, name -> File(root, relativePath + name).exists() || File(root, "$relativePath.$name").exists() },
        )
    }

    internal fun prune(
        folder: File,
        present: Set<Long>,
        now: Long,
        /** Photos in the library by place (relative path + name), for those that got a new id. */
        places: Map<String, Placed> = emptyMap(),
        /** Whether a photo's file is on disk though not in the library (hidden). */
        onDisk: (relativePath: String, name: String) -> Boolean = { _, _ -> false },
    ) {
        val details = folder.listFiles { file -> file.name.endsWith(".properties") } ?: return
        for (file in details) {
            val id = file.name.removeSuffix(".properties").toLongOrNull() ?: continue
            val properties = runCatching { file.inputStream().use { Properties().apply { load(it) } } }.getOrNull() ?: continue
            val missingSince = properties.getProperty(KeyMissingSince)?.toLongOrNull()
            val relativePath = properties.getProperty(KeyRelativePath)
            val name = properties.getProperty(KeyName)
            // The photo now at its place, only if it's the same file (size and modified time as
            // Lumen last left it): another photo given the same name there never inherits it.
            val moved = if (relativePath != null && name != null) places[relativePath + name]?.takeIf { it.matches(properties) }?.id else null
            when {
                id in present -> if (missingSince != null || properties.getProperty(KeyHidden) != null) {
                    properties.remove(KeyMissingSince)
                    properties.remove(KeyHidden)
                    file.outputStream().use { properties.store(it, null) }
                }
                // Back at its place under a new id (shown again after hiding, moved by Lumen).
                moved != null && moved != id -> rekey(folder, id, moved)
                // Hidden: the file is there, only out of the library. Wait as long as it takes.
                relativePath != null && name != null && onDisk(relativePath, name) -> if (properties.getProperty(KeyHidden) == null || missingSince != null) {
                    properties.setProperty(KeyHidden, "true")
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

    /** A photo in the library at some place: its id, and what tells whether it's the same file. */
    data class Placed(val id: Long, val size: Long, val modified: Long) {
        /** Same file as [details] recorded: same modified time, and same size when both are known. Unknown never matches. */
        internal fun matches(details: Properties): Boolean {
            val recordedModified = details.getProperty(KeyFileModified)?.toLongOrNull() ?: return false
            val recordedSize = details.getProperty(KeyFileSize)?.toLongOrNull()
            if (recordedModified != modified) return false
            return recordedSize == null || recordedSize <= 0 || size <= 0 || recordedSize == size
        }
    }

    /** Lumen moved [from]'s photo to another storage as a new file, [to]: its kept original goes with it. */
    fun movedTo(context: Context, from: Long, to: Long, relativePath: String, name: String) {
        moved(context, from, relativePath, name)
        rekey(folder(context), from, to)
    }

    /** Files [from]'s original, edit and details under [to]; not if [to] already has an original. */
    internal fun rekey(folder: File, from: Long, to: Long): Boolean {
        if (original(folder, to) != null || File(folder, "$to.properties").exists()) return false
        val files = folder.listFiles { file -> file.name.startsWith("$from.") } ?: return false
        for (file in files) file.renameTo(File(folder, "$to." + file.name.removePrefix("$from.")))
        File(folder, "$to.properties").takeIf { it.isFile }?.let { details ->
            val properties = details.inputStream().use { Properties().apply { load(it) } }
            properties.remove(KeyMissingSince)
            properties.remove(KeyHidden)
            details.outputStream().use { properties.store(it, null) }
        }
        return true
    }

    /**
     * A kept original packed to travel with its photo into the encrypted vault: [header] holds its
     * details and edit (JSON), [file] the original itself. See [pack] and [unpack].
     */
    class Packed(val header: String, val file: File)

    /**
     * The original of the photo at [relativePath] + [name] (or with [id]), packed for the vault, or
     * null if it has none. The caller encrypts it, then calls [forget] with the returned id.
     */
    fun pack(context: Context, id: Long?, relativePath: String, name: String, size: Long = 0, modified: Long? = null): Pair<Long, Packed>? {
        val folder = folder(context)
        val found = id?.takeIf { original(folder, it) != null }
            ?: modified?.let { findByPlace(folder, relativePath, name, Placed(0, size, it)) }
            ?: return null
        val original = original(folder, found) ?: return null
        val details = details(folder, found) ?: Properties()
        val header = org.json.JSONObject().apply {
            put("id", found)
            put("extension", original.name.substringAfter("$found."))
            put("details", org.json.JSONObject().apply { for (key in details.stringPropertyNames()) put(key, details.getProperty(key)) })
            File(folder, "$found.recipe").takeIf { it.isFile }?.let { put("recipe", it.readText()) }
        }.toString()
        return found to Packed(header, original)
    }

    /**
     * An original back from the vault ([header] from [pack], the original's bytes in [original],
     * moved here), recorded at [relativePath] + [name], where its photo was restored. It's filed
     * under its old id until the next library load finds the photo there and files it under its
     * new one (see [prune]).
     */
    fun unpack(context: Context, header: String, original: File, relativePath: String, name: String) {
        val folder = folder(context).apply { mkdirs() }
        val json = org.json.JSONObject(header)
        var id = json.getLong("id")
        // Its old id taken meanwhile: a free one below zero (MediaStore ids are positive).
        while (original(folder, id) != null || File(folder, "$id.properties").exists()) id = -(System.nanoTime() and 0x3FFFFFFFFFFFFFFFL) - 1
        val extension = json.optString("extension", "bin")
        val details = Properties()
        json.optJSONObject("details")?.let { d -> for (key in d.keys()) details.setProperty(key, d.getString(key)) }
        details.setProperty(KeyRelativePath, relativePath)
        details.setProperty(KeyName, name)
        details.remove(KeyMissingSince)
        FileOutputStream(File(folder, "$id.properties")).use { out ->
            details.store(out, null)
            out.fd.sync()
        }
        json.optString("recipe").takeIf { it.isNotEmpty() }?.let { File(folder, "$id.recipe").writeText(it) }
        val target = File(folder, "$id.$extension")
        if (!original.renameTo(target)) {
            original.copyTo(target, overwrite = true)
            original.delete()
        }
    }

    /**
     * The id whose original records the photo at [relativePath] + [name] (or its dot-file name),
     * when [photo] is the same file (see [Placed.matches]).
     */
    internal fun findByPlace(folder: File, relativePath: String, name: String, photo: Placed): Long? {
        val visible = name.removePrefix(".")
        return folder.listFiles { file -> file.name.endsWith(".properties") }?.firstNotNullOfOrNull { file ->
            val properties = runCatching { file.inputStream().use { Properties().apply { load(it) } } }.getOrNull() ?: return@firstNotNullOfOrNull null
            val matches = properties.getProperty(KeyRelativePath) == relativePath && properties.getProperty(KeyName)?.removePrefix(".") == visible &&
                photo.matches(properties)
            if (matches) file.name.removeSuffix(".properties").toLongOrNull() else null
        }
    }

    private const val KeyMissingSince = "missingSince"
    private const val KeyHidden = "hidden"
    private const val KeyFileModified = "fileModified"
    private const val KeyFileSize = "fileSize"
    private const val KeyRelativePath = "relativePath"
    private const val KeyName = "name"
    internal const val MissingDays = 7

    /** The space kept originals take, in bytes. */
    fun size(context: Context): Long = folder(context).listFiles()?.sumOf { it.length() } ?: 0L
}
