package com.subhashh.lumen.data.edit

import android.content.Context
import com.subhashh.lumen.data.MediaItem
import java.io.File

/**
 * Edits outside the editor: what a photo was edited with (for Copy Edit), the copied edit (for
 * Paste Edit), and saved presets. Only colours travel: turns, flips, straightening and crops
 * belong to one photo.
 */
object EditRecipes {

    private fun copiesFolder(context: Context) = File(context.filesDir, "edit-recipes")

    /**
     * The colours [item] was edited with: from its saved edit (Replace Original, while the file is
     * as Lumen left it) or, for a copy the editor saved, the edit it was made with. Null if none.
     * Reads small files: off the main thread for many items.
     */
    fun of(context: Context, item: MediaItem): PhotoEdit? {
        val replaced = runCatching { EditOriginals.opening(context, item).edit }.getOrNull()
        if (replaced != null && !replaced.colorsOnly().isUnchanged) return replaced.colorsOnly()
        val file = File(copiesFolder(context), "${item.id}.recipe").takeIf { it.isFile } ?: return null
        return PhotoEdit.decode(file.readText())?.colorsOnly()?.takeIf { !it.isUnchanged }
    }

    /** Whether [item] may have an edit to copy (a quick look for its files, for menus). */
    fun has(context: Context, item: MediaItem): Boolean =
        File(EditOriginals.folder(context), "${item.id}.recipe").isFile || File(copiesFolder(context), "${item.id}.recipe").isFile

    /** A copy the editor saved, [id] in MediaStore, was made with [edit]. */
    fun savedCopy(context: Context, id: Long, edit: PhotoEdit) {
        if (edit.colorsOnly().isUnchanged) return
        val folder = copiesFolder(context)
        folder.mkdirs()
        File(folder, "$id.recipe").writeText(edit.colorsOnly().encode())
    }

    // --- Copy and paste ---------------------------------------------------------------------

    private fun prefs(context: Context) = context.getSharedPreferences("lumen", Context.MODE_PRIVATE)

    /** The copied edit (colours only), or null. */
    fun copied(context: Context): PhotoEdit? = prefs(context).getString(KeyCopied, null)?.let(PhotoEdit::decode)

    fun copy(context: Context, edit: PhotoEdit) {
        prefs(context).edit().putString(KeyCopied, edit.colorsOnly().encode()).apply()
    }

    // --- Presets ----------------------------------------------------------------------------

    /** A saved preset: a name and its colours. */
    data class Preset(val name: String, val edit: PhotoEdit)

    private fun presetsFile(context: Context) = File(context.filesDir, "edit-presets.txt")

    /** The presets, oldest first. */
    fun presets(context: Context): List<Preset> = runCatching {
        presetsFile(context).takeIf { it.isFile }?.readLines().orEmpty().mapNotNull { line ->
            val tab = line.indexOf('\t')
            if (tab <= 0) return@mapNotNull null
            PhotoEdit.decode(line.substring(tab + 1))?.let { Preset(line.substring(0, tab), it) }
        }
    }.getOrDefault(emptyList())

    fun savePresets(context: Context, presets: List<Preset>) {
        val file = presetsFile(context)
        val part = File(file.path + ".part")
        part.writeText(presets.joinToString("") { "${it.name.replace('\t', ' ').replace('\n', ' ')}\t${it.edit.colorsOnly().encode()}\n" })
        part.renameTo(file)
    }

    /** A name for a new preset that isn't taken: "Preset 1", "Preset 2"… from [base]. */
    fun freeName(presets: List<Preset>, base: String): String {
        var n = presets.size + 1
        while (presets.any { it.name == "$base $n" }) n++
        return "$base $n"
    }

    private const val KeyCopied = "edit_copied"
}
