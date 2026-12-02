package com.subhashh.lumen.data

import android.content.Context
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/** AiLabel.read (869d8bf) on whole files: where in the file the label is. */
@RunWith(RobolectricTestRunner::class)
class AiLabelReadTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val made = "http://cv.iptc.org/newscodes/digitalsourcetype/trainedAlgorithmicMedia".toByteArray()
    private val edited = "http://cv.iptc.org/newscodes/digitalsourcetype/compositeWithTrainedAlgorithmicMedia".toByteArray()
    private val mb = 1024 * 1024

    /** A file of [size] bytes of filler with [label] written at [at]. */
    private fun file(size: Int, label: ByteArray? = null, at: Int = 0): Uri {
        val bytes = ByteArray(size) { (it % 251).toByte() }
        label?.copyInto(bytes, at)
        return Uri.fromFile(File.createTempFile("ailabel", ".jpg", context.cacheDir).apply { writeBytes(bytes) })
    }

    @Test
    fun aLabelNearTheStart() {
        assertEquals(AiLabel.Made, AiLabel.read(context, file(500_000, made, 300)))
        assertEquals(AiLabel.Edited, AiLabel.read(context, file(500_000, edited, 300)))
    }

    @Test
    fun aLabelAtTheEndOfABigFile() {
        // Some formats keep their metadata at the end (PNG, HEIC, some C2PA writers).
        assertEquals(AiLabel.Made, AiLabel.read(context, file(8 * mb, made, 8 * mb - 400)))
        assertEquals(AiLabel.Edited, AiLabel.read(context, file(5 * mb, edited, 5 * mb - mb + 10)))
    }

    @Test
    fun aLabelAcrossWhereTheStartEnds() {
        // A 2.5 MB file is read whole, in two parts that meet at 2 MB: a label lying across that
        // point must still be found. (In bigger files the middle isn't read at all, by design.)
        // The word itself ("trainedAlgorithmicMedia", 47 bytes into the address) starts 10 bytes before 2 MB.
        val prefix = made.size - "trainedAlgorithmicMedia".length
        assertEquals(AiLabel.Made, AiLabel.read(context, file(2 * mb + 500_000, made, 2 * mb - 10 - prefix)))
        assertEquals(AiLabel.Edited, AiLabel.read(context, file(2 * mb + 500_000, edited, 2 * mb - 10 - (edited.size - "compositeWithTrainedAlgorithmicMedia".length))))
    }

    @Test
    fun noLabelNoChip() {
        assertNull(AiLabel.read(context, file(3 * mb)))
        assertNull(AiLabel.read(context, file(0)))
        assertNull(AiLabel.read(context, Uri.fromFile(File(context.cacheDir, "not-there.jpg"))))
    }

    @Test
    fun aFileWithBothSaysMade() {
        val bytes = file(100_000, made, 50_000)
        val f = File(bytes.path!!)
        val b = f.readBytes(); edited.copyInto(b, 100); f.writeBytes(b)
        assertEquals(AiLabel.Made, AiLabel.read(context, bytes))
    }
}
