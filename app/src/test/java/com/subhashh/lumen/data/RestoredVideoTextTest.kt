package com.subhashh.lumen.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.subhashh.lumen.ai.LumenAi
import com.subhashh.lumen.ai.LumenAiEngine
import com.subhashh.lumen.ai.LumenAiHost
import com.subhashh.lumen.ai.MediaRef
import com.subhashh.lumen.ai.OcrModel
import com.subhashh.lumen.ai.TextIndexer
import com.subhashh.lumen.ai.TextStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.io.RandomAccessFile

/**
 * The owner's bug (fixed in lumen-ai b8c314c, app bca9705): after a backup restore, words read in
 * photos came back but words read in videos didn't. The first text pass saw no video-text version
 * in the fresh install's settings, took the restored text for an old one and deleted every video's.
 * Now the version lives in text.db itself; a text.db without one keeps its video text.
 */
@RunWith(RobolectricTestRunner::class)
@OptIn(LumenAiEngine::class)
class RestoredVideoTextTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val video = media(7, name = "clip.mp4")
    private val photo = media(8, name = "sign.jpg")
    private val aiPrefs get() = context.getSharedPreferences("lumen_ai", Context.MODE_PRIVATE)

    @Before
    fun setUp() {
        runCatching { androidx.work.WorkManager.getInstance(context) }
            .onFailure { androidx.work.WorkManager.initialize(context, androidx.work.Configuration.Builder().build()) }
        // The library holds the video and the photo; everything else is the app's own host.
        val real = AiHost(context)
        LumenAi.install(object : LumenAiHost by real {
            override suspend fun library(context: Context): List<MediaRef> = listOf(video.toRef(), photo.toRef())
        })
        TextStore.delete(context)
        aiPrefs.edit().clear().commit()
        // Video text off: the pass must not try to read anything (there's no real model).
        LumenPrefs(context).indexVideoText = false
        // The text reader counts as downloaded.
        for (f in OcrModel.files) File(OcrModel.dir(context), f.name).apply { parentFile!!.mkdirs() }.let { RandomAccessFile(it, "rw").use { r -> r.setLength(f.bytes) } }
    }

    @After
    fun tearDown() {
        TextStore.delete(context)
        LumenAi.install(AiHost(context))
    }

    /** A text.db as an earlier Lumen wrote it (schema 2, no version inside), holding both items' words. */
    private fun restoredTextDb() {
        val f = File(context.noBackupFilesDir, "search/text.db").apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(f, null).use { db ->
            db.execSQL("CREATE TABLE items (media_id INTEGER PRIMARY KEY, modified INTEGER NOT NULL)")
            db.execSQL("CREATE VIRTUAL TABLE texts USING fts4(body, tokenize=unicode61 \"remove_diacritics=2\")")
            db.execSQL("CREATE TABLE lines (media_id INTEGER PRIMARY KEY, modified INTEGER NOT NULL, width INTEGER NOT NULL, height INTEGER NOT NULL, data BLOB NOT NULL)")
            db.execSQL("INSERT INTO items VALUES (${video.id}, ${video.toRef().modified})")
            db.execSQL("INSERT INTO items VALUES (${photo.id}, ${photo.toRef().modified})")
            db.execSQL("INSERT INTO texts (docid, body) VALUES (${video.id}, 'subscribe now')")
            db.execSQL("INSERT INTO texts (docid, body) VALUES (${photo.id}, 'no parking')")
            db.execSQL("INSERT INTO lines VALUES (${photo.id}, ${photo.toRef().modified}, 10, 10, x'00')")
            db.version = 2
        }
    }

    private fun pass() = runBlocking { TextIndexer(context).run() }

    @Test
    fun aRestoredTextDbOnAFreshInstallKeepsItsVideoText() {
        restoredTextDb()
        pass()
        val store = TextStore.of(context)
        assertTrue("the video's words were deleted", video.id in store.indexed())
        assertEquals("subscribe now", store.text(video.id))
        assertEquals("no parking", store.text(photo.id))
        assertEquals(2, store.videoVersion)
    }

    @Test
    fun theOldPreferenceAtTheCurrentVersionKeepsItToo() {
        aiPrefs.edit().putInt("text_video_version", 2).commit()
        restoredTextDb()
        pass()
        assertTrue(video.id in TextStore.of(context).indexed())
    }

    @Test
    fun videosReadBeforeTheChangeAreStillReadAgainOnce() {
        // A phone that read its videos before 24 Oct (old preference 1): their text goes, once.
        aiPrefs.edit().putInt("text_video_version", 1).commit()
        restoredTextDb()
        pass()
        val store = TextStore.of(context)
        assertFalse("old video text kept", video.id in store.indexed())
        assertTrue("a photo's words went too", photo.id in store.indexed())
        assertEquals(2, store.videoVersion)
        // And never again.
        store.put(video.id, video.toRef().modified, "read again")
        pass()
        assertEquals("read again", TextStore.of(context).text(video.id))
    }

    @Test
    fun aNewTextDbRecordsTheCurrentVersion() {
        assertEquals(2, TextStore.of(context).videoVersion)
    }

    @Test
    fun adoptingStateWithoutAVersionWritesNone() {
        LumenAi.adoptState(context, emptyList(), null)
        assertFalse("a made-up version was written", aiPrefs.contains("text_video_version"))
        // Adopting happens once per install: a real old version is carried over on a fresh one.
        aiPrefs.edit().clear().commit()
        LumenAi.adoptState(context, emptyList(), 1)
        assertEquals(1, aiPrefs.getInt("text_video_version", -1))
    }

    @Test
    fun theAppHandsNoMadeUpVersionOnAFreshInstall() {
        context.getSharedPreferences("lumen", Context.MODE_PRIVATE).edit().clear().commit()
        assertNull(LumenPrefs(context).legacyTextVideoVersion)
    }
}
