package com.subhashh.lumen.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.subhashh.lumen.ai.EmbeddingStore
import com.subhashh.lumen.ai.LumenAi
import com.subhashh.lumen.ai.LumenAiEngine
import com.subhashh.lumen.ai.ModelCatalog
import com.subhashh.lumen.ai.ModelDownloads
import com.subhashh.lumen.ai.ModelPack
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * Removing a smart feature can keep what it found (c3b5fa7, issue #26). With the switch off,
 * only the model's files go; the index, words or people stay byte for byte. With it on,
 * everything goes. Never does removing one feature touch another's data.
 */
@RunWith(RobolectricTestRunner::class)
@OptIn(LumenAiEngine::class)
class KeepDataTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val noBackup get() = context.noBackupFilesDir
    private val accurate = ModelCatalog.all.first { it.id == "siglip2-b16" }
    private val fast = ModelCatalog.all.first { it.id == "clip-vit-b32" }

    @Before
    fun setUp() {
        LumenAi.install(AiHost(context))
        runCatching { androidx.work.WorkManager.getInstance(context) }
            .onFailure { androidx.work.WorkManager.initialize(context, androidx.work.Configuration.Builder().build()) }
        noBackup.deleteRecursively()
        noBackup.mkdirs()
    }

    private fun file(path: String, bytes: ByteArray = path.toByteArray()) =
        File(noBackup, path).apply { parentFile!!.mkdirs(); writeBytes(bytes) }

    /** Everything the smart features keep, each with distinct contents. */
    private fun everything(): Map<String, File> = listOf(
        "models/${accurate.id}/model.onnx", "models/${fast.id}/model.onnx",
        "search/${accurate.id}.db", "search/${fast.id}.db",
        "models/ppocrv6-small/det.onnx", "search/text.db",
        "models/faces/face.onnx", "search/faces.db", "faces/100.jpg",
    ).associateWith { file(it) }

    private fun remove(pack: ModelPack, keep: Boolean) = ModelDownloads.delete(context, pack, wifiOnly = true, keepData = keep)

    private fun assertKept(files: Map<String, File>, vararg paths: String) {
        for (p in paths) {
            assertTrue("$p was deleted", files.getValue(p).isFile)
            assertArrayEquals("$p changed", p.toByteArray(), files.getValue(p).readBytes())
        }
    }

    private fun assertGone(files: Map<String, File>, vararg paths: String) {
        for (p in paths) assertFalse("$p is still there", files.getValue(p).exists())
    }

    // ---- Search ----

    @Test
    fun removingSearchAndKeepingTheIndexKeepsBothTiersIndexes() {
        val f = everything()
        remove(ModelPack.Search, keep = true)
        assertGone(f, "models/${accurate.id}/model.onnx", "models/${fast.id}/model.onnx")
        assertKept(f, "search/${accurate.id}.db", "search/${fast.id}.db")
    }

    @Test
    fun removingSearchWithTheIndexDeletesBothTiersIndexes() {
        val f = everything()
        remove(ModelPack.Search, keep = false)
        assertGone(f, "models/${accurate.id}/model.onnx", "models/${fast.id}/model.onnx", "search/${accurate.id}.db", "search/${fast.id}.db")
    }

    // ---- Text and Faces ----

    @Test
    fun removingTextKeepsOrDeletesTheWordsRead() {
        var f = everything()
        remove(ModelPack.Text, keep = true)
        assertGone(f, "models/ppocrv6-small/det.onnx")
        assertKept(f, "search/text.db")
        f = everything()
        remove(ModelPack.Text, keep = false)
        assertGone(f, "models/ppocrv6-small/det.onnx", "search/text.db")
    }

    @Test
    fun removingFacesKeepsOrDeletesPeopleWithTheirCrops() {
        var f = everything()
        remove(ModelPack.Faces, keep = true)
        assertGone(f, "models/faces/face.onnx")
        assertKept(f, "search/faces.db", "faces/100.jpg")
        f = everything()
        remove(ModelPack.Faces, keep = false)
        assertGone(f, "models/faces/face.onnx", "search/faces.db", "faces/100.jpg")
    }

    @Test
    fun removingOneFeatureNeverTouchesAnothersData() {
        for (pack in listOf(ModelPack.Search, ModelPack.Text, ModelPack.Faces)) {
            setUp()
            val f = everything()
            remove(pack, keep = false)
            val others = when (pack) {
                ModelPack.Search -> arrayOf("search/text.db", "search/faces.db", "faces/100.jpg", "models/ppocrv6-small/det.onnx", "models/faces/face.onnx")
                ModelPack.Text -> arrayOf("search/${accurate.id}.db", "search/faces.db", "faces/100.jpg", "models/${accurate.id}/model.onnx", "models/faces/face.onnx")
                else -> arrayOf("search/${accurate.id}.db", "search/text.db", "models/${accurate.id}/model.onnx", "models/ppocrv6-small/det.onnx")
            }
            assertKept(f, *others)
        }
    }

    // ---- A kept index and the model's version ----

    /** A search index at [version] with one indexed photo, as an earlier build wrote it. */
    private fun index(id: String, version: Int) {
        val f = File(noBackup, "search/$id.db").apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(f, null).use { db ->
            db.execSQL("CREATE TABLE items (media_id INTEGER PRIMARY KEY, modified INTEGER NOT NULL, frames INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE vectors (media_id INTEGER NOT NULL, at_ms INTEGER NOT NULL, vec BLOB NOT NULL)")
            db.execSQL("INSERT INTO items VALUES (7, 1000, 1)")
            db.execSQL("INSERT INTO vectors VALUES (7, 0, x'00000000')")
            db.version = version
        }
    }

    @Test
    fun aKeptIndexFromTheSameWeightsIsUsedAgain() {
        index("keep-same", 1)
        val store = EmbeddingStore.of(context, accurate.copy(id = "keep-same", vectors = 1))
        assertEquals(mapOf(7L to 1000L), store.indexed())
    }

    @Test
    fun aKeptIndexFromOtherWeightsIsEmptiedNotSearched() {
        index("keep-newer", 1)
        assertTrue(EmbeddingStore.of(context, accurate.copy(id = "keep-newer", vectors = 2)).indexed().isEmpty())
        // And the other way: an index from newer weights opened by older ones.
        index("keep-older", 3)
        assertTrue(EmbeddingStore.of(context, accurate.copy(id = "keep-older", vectors = 2)).indexed().isEmpty())
    }

    // ---- Settings → Storage ----

    @Test
    fun aKeptIndexOfTheChosenModelIsInUseNotLeftOver() = runBlocking {
        LumenPrefs(context).searchModel = null // the default, Accurate
        file("search/${accurate.id}.db", ByteArray(1000))
        val usage = StorageUsage.measure(context)
        assertEquals("the chosen model's kept index offered for removal", 0L, usage.oldSearch)
        val search = usage.kinds.first { it.type == StorageUsage.Type.Indexes }.parts
            .firstOrNull { it.label == com.subhashh.lumen.R.string.storage_part_search }
        assertEquals(1000L, search?.bytes)
    }
}
