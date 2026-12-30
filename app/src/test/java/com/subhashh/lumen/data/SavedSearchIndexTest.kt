package com.subhashh.lumen.data

import com.subhashh.lumen.ai.EmbeddingStore
import com.subhashh.lumen.ai.LumenAiEngine
import com.subhashh.lumen.ai.ModelCatalog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/** Smart Search's index read from its saved copy is always what the database has. */
@RunWith(RobolectricTestRunner::class)
@OptIn(LumenAiEngine::class)
class SavedSearchIndexTest {

    private val context = RuntimeEnvironment.getApplication()
    private val model = ModelCatalog.all.first { it.id == "siglip2-b16" }
    private val folder get() = File(context.noBackupFilesDir, "search")
    private val saved get() = File(folder, "${model.id}.vec")

    /** As when Lumen is started again: nothing in memory. */
    private fun restart(): EmbeddingStore {
        val field = EmbeddingStore::class.java.getDeclaredField("open").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (field.get(null) as HashMap<String, EmbeddingStore>).apply { values.forEach { it.close() }; clear() }
        return EmbeddingStore.of(context, model)
    }

    @Before
    fun fresh() {
        restart()
        EmbeddingStore.delete(context, model)
    }

    @After
    fun close() = fresh()

    /** A vector that says who it is: item [id] scores [id] when asked with ones. */
    private fun vector(id: Float) = FloatArray(model.spec.dim) { if (it == 0) id else 0f }

    private fun EmbeddingStore.has(): Map<Long, List<Pair<Long, Int>>> {
        val all = loadAll()
        val scores = FloatArray(all.size).also { all.scores(FloatArray(model.spec.dim) { 1f }, it) }
        return (0 until all.size).filter { all.mediaId(it) != -1L }
            .groupBy({ all.mediaId(it) }, { all.atMs(it) to Math.round(scores[it]) })
    }

    private fun EmbeddingStore.photo(id: Long, looks: Int = id.toInt()) = put(id, 1, listOf(0L to vector(looks.toFloat())))

    @Test
    fun aSecondStartReadsTheSame() {
        val store = restart()
        for (id in 1L..20L) store.photo(id)
        store.put(30, 1, listOf(0L to vector(5f), 900L to vector(6f)))
        val before = store.has()
        assertTrue(saved.isFile)
        assertEquals(21, before.size)
        assertEquals(before, restart().has())
        assertEquals(listOf(0L to 5, 900L to 6), restart().has()[30])
    }

    @Test
    fun whatChangedSinceIsCaughtUpOn() {
        val store = restart()
        for (id in 1L..20L) store.photo(id)
        store.has()
        val at = saved.lastModified() to saved.length()
        // After the copy was made, and in a later run: edited, deleted, new.
        store.photo(3, looks = 70)
        store.remove(listOf(4))
        restart().photo(21)
        val now = restart().has()
        assertEquals("the copy itself is still the first one", at, saved.lastModified() to saved.length())
        assertEquals((1L..21L).toSet() - 4L, now.keys)
        assertEquals(listOf(0L to 70), now[3])
        assertEquals(listOf(0L to 21), now[21])
    }

    @Test
    fun aBackupPutBackIsReadFresh() {
        val db = File(folder, "${model.id}.db")
        restart().apply { for (id in 1L..5L) photo(id) }
        EmbeddingStore.of(context, model).close()
        val backup = db.readBytes()
        restart().apply { for (id in 6L..9L) photo(id); has() }
        restart().close()
        // The older database takes its place, then goes on to other photos, past where the copy was made.
        for (end in listOf("", "-wal", "-shm")) File(db.path + end).delete()
        File(folder, "staged").apply { writeBytes(backup) }.renameTo(db)
        val store = restart()
        for (id in 40L..60L) store.photo(id)
        assertEquals((1L..5L).toSet() + (40L..60L), restart().has().keys)
    }

    @Test
    fun aBrokenCopyIsNotUsed() {
        val store = restart()
        for (id in 1L..5L) store.photo(id)
        store.has()
        saved.writeBytes(saved.readBytes().let { it.copyOf(it.size / 2) })
        assertEquals((1L..5L).toSet(), restart().has().keys)
        saved.writeBytes(ByteArray(3))
        assertEquals((1L..5L).toSet(), restart().has().keys)
    }

    @Test
    fun removingTheIndexTakesTheCopyToo() {
        restart().apply { photo(1); has() }
        EmbeddingStore.delete(context, model)
        assertTrue(!saved.exists())
        assertTrue(restart().has().isEmpty())
    }
}
