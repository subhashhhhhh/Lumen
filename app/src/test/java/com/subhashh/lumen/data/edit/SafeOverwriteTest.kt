package com.subhashh.lumen.data.edit

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * Replace Original and rotate write over the person's own photo (7817066). Whatever goes wrong
 * part-way, the photo must end up whole: the new picture, or the old one back.
 */
@RunWith(RobolectricTestRunner::class)
class SafeOverwriteTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val old = ByteArray(50_000) { (it % 251).toByte() }
    private val new = ByteArray(30_000) { (it % 13).toByte() }

    /** A photo held in memory. Its writes can be made to fail part-way or to report a short length. */
    private inner class Photo(var bytes: ByteArray) : SafeOverwrite.Target {
        override val name = "content://media/external/images/media/42"
        var failWritesAfter: Int? = null // bytes written before throwing
        var writes = 0
        var failRestores = false
        var shortBy = 0
        override fun read(): InputStream = ByteArrayInputStream(bytes)
        override fun write(from: File): Long {
            writes++
            val data = from.readBytes()
            if (failRestores && writes > 1) throw IOException("no write access now")
            failWritesAfter?.let { n ->
                if (writes == 1) {
                    bytes = data.copyOf(minOf(n, data.size)) // truncated, as a real write would leave it
                    throw IOException("disk full")
                }
            }
            bytes = data
            return (data.size - if (writes == 1) shortBy else 0).toLong()
        }
    }

    private fun file(bytes: ByteArray) = temp.newFile().apply { writeBytes(bytes) }

    @Test
    fun aGoodWriteLeavesTheNewPictureAndNothingBehind() {
        val folder = temp.newFolder("overwrite")
        val photo = Photo(old)
        SafeOverwrite.replace(folder, photo, file(new))
        assertArrayEquals(new, photo.bytes)
        assertTrue("left behind: ${folder.list()?.toList()}", folder.list().isNullOrEmpty())
    }

    @Test
    fun aWriteThatFailsPartWayPutsTheOldPictureBack() {
        val folder = temp.newFolder("overwrite")
        val photo = Photo(old).apply { failWritesAfter = 1000 }
        try {
            SafeOverwrite.replace(folder, photo, file(new))
            fail("the failed write wasn't reported")
        } catch (e: IOException) {
            assertEquals("disk full", e.message)
        }
        assertArrayEquals("the photo isn't whole", old, photo.bytes)
        assertTrue(folder.list().isNullOrEmpty())
    }

    @Test
    fun aShortWriteCountsAsAFailure() {
        val folder = temp.newFolder("overwrite")
        val photo = Photo(old).apply { shortBy = 1 }
        try {
            SafeOverwrite.replace(folder, photo, file(new))
            fail("a short write passed")
        } catch (e: IllegalStateException) {
        }
        assertArrayEquals(old, photo.bytes)
        assertTrue(folder.list().isNullOrEmpty())
    }

    @Test
    fun whenTheOldPictureCantGoBackItsCopyIsKeptForLater() {
        val folder = temp.newFolder("overwrite")
        val photo = Photo(old).apply { failWritesAfter = 1000; failRestores = true }
        try {
            SafeOverwrite.replace(folder, photo, file(new))
            fail()
        } catch (e: IOException) {
            assertEquals("disk full", e.message)
            assertEquals("the restore's failure isn't attached", 1, e.suppressed.size)
        }
        val bak = folder.listFiles { f -> f.name.endsWith(".bak") }!!.single()
        assertArrayEquals("the kept copy isn't the old picture", old, bak.readBytes())
        assertEquals(1, folder.listFiles { f -> f.name.endsWith(".note") }!!.size)
    }

    @Test
    fun ifKeepingTheOriginalFailsNothingIsWritten() {
        val folder = temp.newFolder("overwrite")
        val photo = Photo(old)
        val boom = IllegalStateException("couldn't keep the original")
        try {
            SafeOverwrite.replace(folder, photo, file(new)) { throw boom }
            fail()
        } catch (e: IllegalStateException) {
            assertSame(boom, e)
        }
        assertArrayEquals(old, photo.bytes)
        assertEquals(0, photo.writes)
        assertTrue(folder.list().isNullOrEmpty())
    }

    @Test
    fun beforeWriteSeesTheWholeOldPicture() {
        val folder = temp.newFolder("overwrite")
        var seen: ByteArray? = null
        SafeOverwrite.replace(folder, Photo(old), file(new)) { seen = it.readBytes() }
        assertArrayEquals(old, seen)
    }

    // ---- After Lumen was killed part-way ----

    private fun leftover(folder: File, stem: String, target: String?, bak: ByteArray?, at: Long) {
        if (target != null) File(folder, "$stem.note").apply {
            writeText("target=$target\n")
            setLastModified(at)
        }
        if (bak != null) File(folder, "$stem.bak").apply {
            writeBytes(bak)
            setLastModified(at)
        }
    }

    @Test
    fun anUnfinishedWriteIsPutBackAtTheNextStart() {
        val folder = temp.newFolder("overwrite")
        val now = System.currentTimeMillis()
        leftover(folder, "w1", "content://a/1", old, now - 60_000)
        val photo = Photo(new.copyOf(10)) // half written when Lumen died
        SafeOverwrite.recover(folder, now) { name -> assertEquals("content://a/1", name); photo }
        assertArrayEquals(old, photo.bytes)
        assertTrue(folder.list().isNullOrEmpty())
    }

    @Test
    fun aNoteWhoseWriteBackFailsIsKeptToTryAgain() {
        val folder = temp.newFolder("overwrite")
        val now = System.currentTimeMillis()
        leftover(folder, "w1", "content://a/1", old, now - 60_000)
        val photo = Photo(new).apply { failRestores = true; writes = 1 }
        SafeOverwrite.recover(folder, now) { photo }
        assertTrue(File(folder, "w1.note").exists())
        assertArrayEquals(old, File(folder, "w1.bak").readBytes())
    }

    @Test
    fun aNoteWithoutItsCopyIsDroppedAndAnOrphanCopyToo() {
        val folder = temp.newFolder("overwrite")
        val now = System.currentTimeMillis()
        leftover(folder, "w1", "content://a/1", null, now - 60_000) // copy never finished: nothing was written
        leftover(folder, "w2", null, old, now - 60_000) // write finished, note already gone
        var asked = false
        SafeOverwrite.recover(folder, now) { asked = true; Photo(new) }
        assertFalse("wrote with no copy to write", asked)
        assertTrue("left: ${folder.list()?.toList()}", folder.list().isNullOrEmpty())
    }

    @Test
    fun aWriteThatStartedAfterStartUpIsLeftAlone() {
        val folder = temp.newFolder("overwrite")
        val now = System.currentTimeMillis()
        leftover(folder, "w9", "content://a/9", old, now + 5_000)
        leftover(folder, "w8", null, old, now + 5_000)
        var asked = false
        SafeOverwrite.recover(folder, now) { asked = true; Photo(new) }
        assertFalse(asked)
        assertTrue(File(folder, "w9.note").exists() && File(folder, "w9.bak").exists() && File(folder, "w8.bak").exists())
    }

    @Test
    fun recoveringAnEmptyOrMissingFolderDoesNothing() {
        SafeOverwrite.recover(File(temp.root, "missing"), System.currentTimeMillis()) { fail(); Photo(new) }
        SafeOverwrite.recover(temp.newFolder("empty"), System.currentTimeMillis()) { fail(); Photo(new) }
    }

    // ---- Giving up (b748a93) ----

    private fun failing(with: Exception) = object : SafeOverwrite.Target {
        var tried = 0
        override val name = "content://a/1"
        override fun read(): InputStream = ByteArrayInputStream(ByteArray(0))
        override fun write(from: File): Long { tried++; throw with }
    }

    @Test
    fun aWriteBackToADeletedFileIsGivenUp() {
        val folder = temp.newFolder("overwrite")
        val now = System.currentTimeMillis()
        leftover(folder, "w1", "content://a/1", old, now - 60_000)
        val target = failing(java.io.FileNotFoundException("deleted"))
        SafeOverwrite.recover(folder, now) { target }
        assertEquals(1, target.tried)
        assertTrue("left: ${folder.list()?.toList()}", folder.list().isNullOrEmpty())
    }

    @Test
    fun aWriteBackThatFailedForAWeekIsGivenUp() {
        val folder = temp.newFolder("overwrite")
        val now = System.currentTimeMillis()
        val week = SafeOverwrite.GiveUpDays * 86_400_000L
        leftover(folder, "old", "content://a/1", old, now - week - 60_000)
        leftover(folder, "young", "content://a/2", old, now - week + 60 * 60_000)
        SafeOverwrite.recover(folder, now) { failing(IOException("no write access")) }
        assertFalse(File(folder, "old.note").exists())
        assertFalse(File(folder, "old.bak").exists())
        assertTrue("a note younger than a week was dropped", File(folder, "young.note").exists())
        assertArrayEquals(old, File(folder, "young.bak").readBytes())
    }

    @Test
    fun aMissingFileOnAVolumeThatIsOutIsKept() {
        // 8404887: an SD card that's out also gives FileNotFoundException. Kept until it's back, or a week.
        val folder = temp.newFolder("overwrite")
        val now = System.currentTimeMillis()
        leftover(folder, "w1", "content://a/1", old, now - 60_000)
        var asked: Pair<String, Throwable>? = null
        SafeOverwrite.recover(folder, now, gone = { name, _, error -> asked = name to error; false }) { failing(java.io.FileNotFoundException("card out")) }
        assertEquals("content://a/1", asked!!.first)
        assertTrue(asked!!.second is java.io.FileNotFoundException)
        assertTrue(File(folder, "w1.note").exists())
        assertArrayEquals(old, File(folder, "w1.bak").readBytes())
        // Still out after a week: given up.
        leftover(folder, "w2", "content://a/2", old, now - SafeOverwrite.GiveUpDays * 86_400_000L - 60_000)
        SafeOverwrite.recover(folder, now, gone = { _, _, _ -> false }) { failing(java.io.FileNotFoundException("card out")) }
        assertFalse(File(folder, "w2.bak").exists())
        assertTrue(File(folder, "w1.bak").exists())
    }

    @Test
    fun aWriteBackThatWorksNeverAsksWhetherTheFileIsGone() {
        val folder = temp.newFolder("overwrite")
        val now = System.currentTimeMillis()
        leftover(folder, "w1", "content://a/1", old, now - 60_000)
        val photo = Photo(new)
        SafeOverwrite.recover(folder, now, gone = { _, _, _ -> fail("asked"); true }) { photo }
        assertArrayEquals(old, photo.bytes)
    }

    // ---- The volume travels in the note (d258923) ----

    @Test
    fun theNoteNamesThePhotosVolume() {
        val folder = temp.newFolder("overwrite")
        var note: java.util.Properties? = null
        val photo = object : SafeOverwrite.Target {
            var bytes = old
            override val name = "content://media/external/images/media/42"
            override val volume = "1A2B-3C4D"
            override fun read(): InputStream = ByteArrayInputStream(bytes)
            override fun write(from: File): Long {
                // While the photo is being written, the note on disk says where it lives.
                if (note == null) note = java.util.Properties().apply { folder.listFiles { f -> f.name.endsWith(".note") }!!.single().inputStream().use { load(it) } }
                bytes = from.readBytes()
                return bytes.size.toLong()
            }
        }
        SafeOverwrite.replace(folder, photo, file(new))
        assertEquals("content://media/external/images/media/42", note!!.getProperty("target"))
        assertEquals("1A2B-3C4D", note!!.getProperty("volume"))
        assertTrue(folder.list().isNullOrEmpty())
    }

    @Test
    fun aTargetWithoutAVolumeWritesNone() {
        val folder = temp.newFolder("overwrite")
        val photo = Photo(old).apply { failWritesAfter = 10; failRestores = true }
        runCatching { SafeOverwrite.replace(folder, photo, file(new)) }
        val note = java.util.Properties().apply { folder.listFiles { f -> f.name.endsWith(".note") }!!.single().inputStream().use { load(it) } }
        assertEquals(photo.name, note.getProperty("target"))
        assertFalse("a made-up volume", note.containsKey("volume"))
    }

    @Test
    fun recoverHandsTheNotesVolumeToGone() {
        val folder = temp.newFolder("overwrite")
        val now = System.currentTimeMillis()
        File(folder, "w1.note").apply { writeText("target=content://a/1\nvolume=external_primary\n"); setLastModified(now - 60_000) }
        File(folder, "w1.bak").apply { writeBytes(old); setLastModified(now - 60_000) }
        leftover(folder, "w2", "content://a/2", old, now - 60_000) // an old note: no volume
        val seen = HashMap<String, String?>()
        SafeOverwrite.recover(folder, now, gone = { name, volume, _ -> seen[name] = volume; volume == "external_primary" }) {
            failing(java.io.FileNotFoundException("deleted"))
        }
        assertEquals(mapOf("content://a/1" to "external_primary", "content://a/2" to null), seen)
        assertFalse("a deleted photo's copy was kept", File(folder, "w1.bak").exists())
        assertFalse(File(folder, "w1.note").exists())
        assertTrue("an old note's copy went before its week", File(folder, "w2.bak").exists())
    }
}
