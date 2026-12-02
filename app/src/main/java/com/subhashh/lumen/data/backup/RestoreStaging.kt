package com.subhashh.lumen.data.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.util.Log
import com.subhashh.lumen.data.MediaItem
import com.subhashh.lumen.data.SettingsBackup
import com.subhashh.lumen.data.toRef
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The second half of a restore. [LumenBackup.stageRestore] downloads into [dir] and rewrites ids
 * there; [commit] notes what goes where and pauses indexing; Lumen restarts, and [apply] (first
 * thing in Application.onCreate, before anything opens a database) moves the files in.
 */
object RestoreStaging {
    private const val Tag = "LumenBackup"

    fun dir(context: Context) = File(context.noBackupFilesDir, "restore")

    private fun manifest(context: Context) = File(dir(context), "manifest.json")

    /**
     * Each photo in the backup → (its id here, the `modified` the indexes compare), found by
     * folder, name and size; then by name and size (moved); then by folder and name. A photo
     * that isn't on this phone has no entry, and its rows are left out of the restored data.
     */
    fun matchMedia(media: JSONArray, library: Map<Long, MediaItem>): Map<Long, Pair<Long, Long>> {
        val byPathSize = HashMap<String, MediaItem>()
        val byNameSize = HashMap<String, MediaItem>()
        val byPath = HashMap<String, MediaItem>()
        for (item in library.values) {
            byPathSize.putIfAbsent("${item.relativePath}${item.name}|${item.size}", item)
            byNameSize.putIfAbsent("${item.name}|${item.size}", item)
            byPath.putIfAbsent("${item.relativePath}${item.name}", item)
        }
        val out = HashMap<Long, Pair<Long, Long>>()
        val taken = HashSet<Long>()
        val rows = (0 until media.length()).map { media.getJSONArray(it) }
        // Pass by pass over every row: every exact match first, then the looser ones for rows still
        // without a photo. Row by row, a copy elsewhere (Download/IMG_7.jpg, same size) could take
        // the photo whose own row matches it exactly further down.
        val passes = listOf<(String, String, Long) -> MediaItem?>(
            { path, name, size -> byPathSize["$path$name|$size"] },
            { _, name, size -> byNameSize["$name|$size"] },
            { path, name, _ -> byPath["$path$name"] },
        )
        for (pass in passes) {
            for (row in rows) {
                val old = row.getLong(0)
                if (old in out) continue
                val found = pass(row.getString(1), row.getString(2), row.getLong(3)) ?: continue
                // One photo here for one in the backup: a second match would make two rows one id.
                if (!taken.add(found.id)) continue
                out[old] = found.id to found.toRef().modified
            }
        }
        return out
    }

    /** A table whose rows belong to a photo: its id column and, if it has one, its `modified`. */
    private class Keyed(val table: String, val id: String, val modified: String? = null)

    private val Tables = mapOf(
        "captions.db" to listOf(Keyed("captions", "media_id")),
        "faces.db" to listOf(Keyed("items", "media_id", "modified"), Keyed("faces", "media_id")),
        "search.db" to listOf(Keyed("items", "media_id", "modified"), Keyed("vectors", "media_id")),
        "text.db" to listOf(Keyed("items", "media_id", "modified"), Keyed("lines", "media_id", "modified"), Keyed("texts", "docid")),
    )

    /** Rewrites every photo id in the staged databases to its id here; rows for photos not here go. */
    fun remapAll(staging: File, map: Map<Long, Pair<Long, Long>>) {
        for ((file, tables) in Tables) {
            val db = File(staging, file).takeIf { it.isFile } ?: continue
            remap(db, tables, map)
        }
    }

    private fun remap(file: File, tables: List<Keyed>, map: Map<Long, Pair<Long, Long>>) {
        val db = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE)
        try {
            db.beginTransaction()
            try {
                db.execSQL("CREATE TEMP TABLE idmap (old INTEGER PRIMARY KEY, new INTEGER NOT NULL, modified INTEGER NOT NULL)")
                val insert = db.compileStatement("INSERT INTO idmap VALUES (?, ?, ?)")
                for ((old, value) in map) {
                    insert.bindLong(1, old); insert.bindLong(2, value.first); insert.bindLong(3, value.second)
                    insert.executeInsert(); insert.clearBindings()
                }
                for (t in tables) {
                    if (!exists(db, t.table)) continue
                    // Old ids out of the way first (negative), so a new id never meets an old one.
                    db.execSQL("UPDATE ${t.table} SET ${t.id} = -${t.id} - 1")
                    val modified = t.modified?.let { ", $it = (SELECT modified FROM idmap WHERE old = -${t.table}.${t.id} - 1)" }.orEmpty()
                    db.execSQL(
                        "UPDATE ${t.table} SET ${t.id} = (SELECT new FROM idmap WHERE old = -${t.table}.${t.id} - 1)$modified " +
                            "WHERE ${t.id} < 0 AND (-${t.id} - 1) IN (SELECT old FROM idmap)",
                    )
                    db.execSQL("DELETE FROM ${t.table} WHERE ${t.id} < 0")
                }
                db.execSQL("DROP TABLE idmap")
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } finally {
            db.close()
        }
        File(file.path + "-journal").delete()
    }

    private fun exists(db: SQLiteDatabase, table: String) =
        db.rawQuery("SELECT 1 FROM sqlite_master WHERE name = ?", arrayOf(table)).use { it.moveToFirst() }

    const val EditOriginalsDir = "edit-originals"
    private const val EditRecipesDir = "edit-recipes"

    /**
     * The editor's files renamed to their photos' ids here (they're named `<id>.<what>`). A
     * kept original whose photo isn't in the library (hidden, or not on this phone yet) keeps a
     * negative id no photo has: [com.subhashh.lumen.data.edit.EditOriginals.prune] finds it again
     * by place, as after unhiding. Recipes of copies not here are left out.
     */
    fun remapEdits(staging: File, map: Map<Long, Pair<Long, Long>>) {
        val originals = File(staging, EditOriginalsDir)
        File(staging, "edit-details.pack").takeIf { it.isFile }?.let { LumenBackup.unpack(it, originals); it.delete() }
        if (originals.isDirectory) renameById(originals, map, keepUnmatched = true)
        File(staging, "edit-recipes.pack").takeIf { it.isFile }?.let { pack ->
            val recipes = File(staging, EditRecipesDir)
            LumenBackup.unpack(pack, recipes)
            pack.delete()
            renameById(recipes, map, keepUnmatched = false)
        }
    }

    internal fun renameById(dir: File, map: Map<Long, Pair<Long, Long>>, keepUnmatched: Boolean) {
        // Into a fresh folder, so a new name never meets an old one waiting to be renamed.
        val out = File(dir.path + ".ids").apply { deleteRecursively(); mkdirs() }
        for (file in dir.listFiles().orEmpty()) {
            val dot = file.name.indexOf('.')
            val id = (if (dot > 0) file.name.substring(0, dot) else file.name).toLongOrNull() ?: continue
            val to = map[id]?.first ?: if (!keepUnmatched) continue else if (id < 0) id else -id - 1
            file.renameTo(File(out, "$to${if (dot > 0) file.name.substring(dot) else ""}"))
        }
        dir.deleteRecursively()
        out.renameTo(dir)
    }

    /** Notes what goes where, and pauses indexing so nothing writes until the restart. */
    fun commit(context: Context, staging: File, searchModel: String?) {
        val json = JSONObject().put("searchModel", searchModel ?: JSONObject.NULL)
        File(staging, "manifest.json").writeText(json.toString())
        com.subhashh.lumen.ai.SmartIndex.pause(context, Long.MAX_VALUE)
    }

    /**
     * Moves a staged restore into place. Call first thing when Lumen starts, before any database
     * is open. Returns the favorites to mark again (they need the person's OK, asked later).
     */
    fun apply(context: Context): Set<String> {
        val staging = dir(context)
        val manifestFile = manifest(context)
        if (!manifestFile.isFile) {
            if (staging.exists()) staging.deleteRecursively() // a restore cut short before commit
            return emptySet()
        }
        var favorites = emptySet<String>()
        runCatching {
            val manifest = JSONObject(manifestFile.readText())
            val noBackup = context.noBackupFilesDir
            fun place(name: String, target: File) {
                val from = File(staging, name).takeIf { it.isFile } ?: return
                for (suffix in listOf("", "-wal", "-shm", "-journal")) File(target.path + suffix).delete()
                target.parentFile?.mkdirs()
                if (!from.renameTo(target)) from.copyTo(target, overwrite = true)
            }
            place("captions.db", context.getDatabasePath("captions.db"))
            place("faces.db", File(noBackup, "search/faces.db"))
            place("text.db", File(noBackup, "search/text.db"))
            manifest.optString("searchModel").takeIf { it.isNotEmpty() && it != "null" }?.let { place("search.db", File(noBackup, "search/$it.db")) }
            File(staging, "faces.pack").takeIf { it.isFile }?.let { pack ->
                val crops = File(noBackup, "faces")
                val fresh = File(noBackup, "faces.new").apply { deleteRecursively() }
                // Unpacked beside the old crops and swapped in only once complete: a failed unpack
                // leaves the old ones.
                LumenBackup.unpack(pack, fresh)
                val old = File(noBackup, "faces.old").apply { deleteRecursively() }
                if (crops.exists() && !crops.renameTo(old)) error("Couldn't move the old face crops aside")
                if (!fresh.renameTo(crops)) {
                    old.renameTo(crops)
                    error("Couldn't put the restored face crops in place")
                }
                old.deleteRecursively()
            }
            // Photo edits are added to this phone's: a photo that already has a kept original here
            // keeps it (it's the first original; the backup's can only be the same or older edits').
            File(staging, EditOriginalsDir).takeIf { it.isDirectory }?.let { from ->
                val folder = com.subhashh.lumen.data.edit.EditOriginals.folder(context).apply { mkdirs() }
                for ((id, files) in from.listFiles().orEmpty().groupBy { it.name.substringBefore('.') }) {
                    if (File(folder, "$id.properties").exists()) continue
                    for (f in files) if (!f.renameTo(File(folder, f.name))) f.copyTo(File(folder, f.name), overwrite = true)
                }
            }
            File(staging, EditRecipesDir).takeIf { it.isDirectory }?.let { from ->
                val folder = com.subhashh.lumen.data.edit.EditRecipes.copiesFolder(context).apply { mkdirs() }
                for (f in from.listFiles().orEmpty()) if (!File(folder, f.name).exists()) f.renameTo(File(folder, f.name))
            }
            File(staging, "edit-presets.txt").takeIf { it.isFile }?.let { file ->
                val mine = com.subhashh.lumen.data.edit.EditRecipes.presets(context)
                val added = com.subhashh.lumen.data.edit.EditRecipes.readPresets(file).filter { p -> mine.none { it.name == p.name } }
                if (added.isNotEmpty()) com.subhashh.lumen.data.edit.EditRecipes.savePresets(context, mine + added)
            }
            File(staging, "settings.json").takeIf { it.isFile }?.let { file ->
                favorites = kotlinx.coroutines.runBlocking { SettingsBackup.import(context, Uri.fromFile(file)) }?.favoritePaths.orEmpty()
            }
        }.onFailure { Log.w(Tag, "Couldn't finish a restore", it) }
        staging.deleteRecursively()
        com.subhashh.lumen.ai.SmartIndex.resume(context)
        return favorites
    }
}
