package com.subhashh.lumen.data.edit

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Properties

/**
 * Writes new contents over a photo or video without risking it.
 *
 * The old bytes are first copied aside and synced to disk, with a note naming the file. Then the
 * new contents are written and synced, and their length checked. If that fails part-way (an
 * error, a full disk), the old bytes go back. If Lumen is killed mid-write, the note is still
 * there at the next start and [recover] puts the old bytes back. Only after a confirmed write are
 * the note and the copy removed.
 */
object SafeOverwrite {

    /** Where a file being written over is read and written. */
    interface Target {
        val name: String
        /** The storage volume holding it ("external_primary", an SD card's id), if known. */
        val volume: String? get() = null
        fun read(): InputStream
        /** Replaces the whole contents with [from], synced; returns the length now stored. */
        fun write(from: File): Long
    }

    /** A MediaStore (or other content) file. */
    class ContentTarget(private val resolver: ContentResolver, val uri: Uri) : Target {
        override val name: String get() = uri.toString()

        // Lumen's URIs name the "external" collection, not the volume; MediaStore knows which.
        override val volume: String? by lazy {
            runCatching {
                resolver.query(uri, arrayOf(MediaStore.MediaColumns.VOLUME_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }
            }.getOrNull()
        }

        override fun read(): InputStream = checkNotNull(resolver.openInputStream(uri)) { "Couldn't read $uri" }

        override fun write(from: File): Long {
            val pfd = checkNotNull(resolver.openFileDescriptor(uri, "rwt")) { "Couldn't write $uri" }
            ParcelFileDescriptor.AutoCloseOutputStream(pfd).use { out ->
                from.inputStream().use { it.copyTo(out) }
                out.flush()
                // Some storage can't sync through MediaStore's file system; the length check below
                // still catches a short write.
                runCatching { out.fd.sync() }
                return pfd.statSize
            }
        }
    }

    /**
     * Writes [replacement] over [target]. [beforeWrite] gets the synced copy of the old contents
     * before anything is written (the photo editor keeps it for Revert); if it throws, nothing is
     * written. Throws if the new contents couldn't be written; the old ones are back by then.
     */
    fun replace(context: Context, target: Target, replacement: File, beforeWrite: (File) -> Unit = {}) =
        replace(folder(context), target, replacement, beforeWrite)

    internal fun replace(folder: File, target: Target, replacement: File, beforeWrite: (File) -> Unit = {}) {
        folder.mkdirs()
        val stem = "w${System.nanoTime()}"
        val aside = File(folder, "$stem.bak")
        val note = File(folder, "$stem.note")
        try {
            target.read().use { input ->
                FileOutputStream(aside).use { out ->
                    input.copyTo(out)
                    out.flush()
                    out.fd.sync()
                }
            }
            beforeWrite(aside)
            writeNote(note, target.name, target.volume)
        } catch (e: Throwable) {
            aside.delete()
            note.delete()
            throw e
        }

        try {
            val stored = target.write(replacement)
            check(stored == replacement.length()) { "Wrote $stored of ${replacement.length()} bytes" }
        } catch (e: Throwable) {
            val restored = runCatching {
                val stored = target.write(aside)
                check(stored == aside.length()) { "Restored $stored of ${aside.length()} bytes" }
            }
            restored.exceptionOrNull()?.let { e.addSuppressed(it) }
            // Keep the copy and its note if the old contents couldn't go back: [recover] retries.
            if (restored.isSuccess) {
                note.delete()
                aside.delete()
            } else {
                Log.e(Tag, "Couldn't put back ${target.name}; its old contents are in $aside", e)
            }
            throw e
        }
        note.delete()
        aside.delete()
    }

    /**
     * Puts back the old contents of any file whose write didn't finish (Lumen was killed, or the
     * phone turned off, part-way). Run once at start, off the main thread.
     */
    fun recover(context: Context) {
        val resolver = context.contentResolver
        val mounted = runCatching { MediaStore.getExternalVolumeNames(context) }.getOrDefault(emptySet())
        recover(
            folder(context), System.currentTimeMillis(),
            // An SD card that's out also gives FileNotFoundException: only a mounted volume's
            // missing file is really gone.
            // Notes from before the volume was kept say nothing: they wait the full 7 days.
            gone = { _, volume, error -> error is java.io.FileNotFoundException && volume != null && volume in mounted },
        ) { name -> ContentTarget(resolver, Uri.parse(name)) }
    }

    /** Only files from before [startedAt]: a write that begins while this runs is left alone. */
    internal fun recover(
        folder: File,
        startedAt: Long,
        /** Whether a failed write back means the file no longer exists; [volume] is from the note. */
        gone: (name: String, volume: String?, error: Throwable) -> Boolean = { _, _, error -> error is java.io.FileNotFoundException },
        targetFor: (String) -> Target,
    ) {
        val notes = folder.listFiles { file -> file.name.endsWith(".note") && file.lastModified() < startedAt } ?: return
        for (note in notes) {
            val aside = File(folder, note.name.removeSuffix(".note") + ".bak")
            val details = runCatching { readNote(note) }.getOrNull()
            val name = details?.getProperty("target")
            if (name == null || !aside.exists()) {
                // Written before the copy was complete: nothing was overwritten yet.
                note.delete()
                aside.delete()
                continue
            }
            val ok = runCatching {
                val stored = targetFor(name).write(aside)
                check(stored == aside.length())
            }
            val deleted = ok.exceptionOrNull()?.let { gone(name, details?.getProperty("volume"), it) } == true
            val stale = startedAt - note.lastModified() > GiveUpDays * 86_400_000L
            when {
                ok.isSuccess -> {
                    Log.w(Tag, "Put back $name after an unfinished write")
                    note.delete()
                    aside.delete()
                }
                // The file was deleted since, or it has failed for days: don't keep a copy forever.
                deleted || stale -> {
                    Log.w(Tag, "Gave up putting back $name", ok.exceptionOrNull())
                    note.delete()
                    aside.delete()
                }
                // No write access right now (a MediaStore grant ended): keep it for the next try.
                else -> Log.e(Tag, "Couldn't put back $name yet; its old contents are in $aside", ok.exceptionOrNull())
            }
        }
        // Copies left without a note: the write had finished, or never started.
        folder.listFiles { file ->
            file.name.endsWith(".bak") && file.lastModified() < startedAt &&
                !File(folder, file.name.removeSuffix(".bak") + ".note").exists()
        }
            ?.forEach { it.delete() }
    }

    private fun folder(context: Context) = File(context.noBackupFilesDir, "overwrite")

    private fun writeNote(note: File, name: String, volume: String?) {
        FileOutputStream(note).use { out ->
            Properties().apply {
                setProperty("target", name)
                if (volume != null) setProperty("volume", volume)
            }.store(out, null)
            out.flush()
            out.fd.sync()
        }
    }

    private fun readNote(note: File): Properties =
        note.inputStream().use { input -> Properties().apply { load(input) } }

    private const val Tag = "SafeOverwrite"
    internal const val GiveUpDays = 7
}
