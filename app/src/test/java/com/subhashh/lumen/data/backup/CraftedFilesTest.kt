package com.subhashh.lumen.data.backup

import android.content.Context
import com.subhashh.lumen.data.LumenPrefs
import com.subhashh.lumen.data.vault.VaultCrypto
import com.subhashh.lumen.data.vault.VaultKeyFile
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

/**
 * Files someone else could edit (a backup folder in the cloud, the vault's key file and files on
 * shared storage) must not be able to make Lumen exhaust memory or hang (095b948). A crafted cost
 * or length is refused before any of the work it asks for is done.
 */
@RunWith(RobolectricTestRunner::class)
class CraftedFilesTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val context: Context = RuntimeEnvironment.getApplication()

    /** Runs [block], failing if it takes longer than [ms]: a refused cost must be refused, not paid. */
    private fun <T> quick(ms: Long, block: () -> T): T {
        val start = System.nanoTime()
        val result = block()
        val took = (System.nanoTime() - start) / 1_000_000
        assertTrue("took $took ms: the crafted cost was paid, not refused", took < ms)
        return result
    }

    // ---- The backup's password lock ----

    private val key = BackupCrypto.newBackupKey()
    private val good = BackupCrypto.lockWithPassword(key, "pw", memoryKiB = 1024, passes = 1)

    private fun crafted(memoryKiB: Int, passes: Int) = BackupCrypto.PasswordLock(good.salt, memoryKiB, passes, good.sealed)

    @Test
    fun aBackupAskingForTooMuchMemoryIsRefusedAtOnce() {
        for (memory in listOf(BackupCrypto.MaxArgonMemoryKiB + 1, 16 * 1024 * 1024, Int.MAX_VALUE)) {
            assertNull("memory $memory KiB", quick(500) { BackupCrypto.unlockWithPassword(crafted(memory, 1), "pw") })
        }
    }

    @Test
    fun aBackupAskingForTooManyPassesIsRefusedAtOnce() {
        for (passes in listOf(BackupCrypto.MaxArgonPasses + 1, 10_000, Int.MAX_VALUE)) {
            assertNull("passes $passes", quick(500) { BackupCrypto.unlockWithPassword(crafted(1024, passes), "pw") })
        }
    }

    @Test
    fun nonsenseCostsAreRefused() {
        for ((memory, passes) in listOf(0 to 1, -1 to 1, BackupCrypto.MinArgonMemoryKiB - 1 to 1, 1024 to 0, 1024 to -5)) {
            assertNull("$memory KiB × $passes", quick(500) { BackupCrypto.unlockWithPassword(crafted(memory, passes), "pw") })
        }
    }

    @Test
    fun costsWithinTheLimitsStillOpen() {
        // The lowest Argon2 allows, and today's settings, both open with the right password.
        val low = BackupCrypto.lockWithPassword(key, "pw", memoryKiB = BackupCrypto.MinArgonMemoryKiB, passes = 1)
        assertArrayEquals(key, BackupCrypto.unlockWithPassword(low, "pw"))
        val today = BackupCrypto.lockWithPassword(key, "pw")
        assertTrue(today.memoryKiB <= BackupCrypto.MaxArgonMemoryKiB && today.passes <= BackupCrypto.MaxArgonPasses)
        assertArrayEquals(key, BackupCrypto.unlockWithPassword(today, "pw"))
    }

    // ---- The vault's key file ----

    private val master = VaultCrypto.newKey()

    private fun edited(text: String, field: String, value: Int) = JSONObject(text).put(field, value).toString()

    @Test
    fun aVaultKeyFileAskingTooMuchIsRefusedAtOnce() {
        val file = VaultKeyFile.write(master, "1234", memoryKiB = 1024, passes = 1)
        assertNotNull(VaultKeyFile.read(file, "1234"))
        for (memory in listOf(256 * 1024 + 1, Int.MAX_VALUE, 7, 0, -1)) {
            assertNull("memory $memory", quick(500) { VaultKeyFile.read(edited(file, "memoryKiB", memory), "1234") })
        }
        for (passes in listOf(11, Int.MAX_VALUE, 0)) {
            assertNull("passes $passes", quick(500) { VaultKeyFile.read(edited(file, "passes", passes), "1234") })
        }
    }

    @Test
    fun anOldPbkdf2KeyFileAskingTooManyIterationsIsRefusedAtOnce() {
        val file = VaultKeyFile.writePbkdf2(master, "1234", iterations = 1000)
        assertEquals(master.encoded.toList(), VaultKeyFile.read(file, "1234")!!.encoded.toList())
        for (iterations in listOf(5_000_001, Int.MAX_VALUE, 0, -1)) {
            assertNull("iterations $iterations", quick(500) { VaultKeyFile.read(edited(file, "iterations", iterations), "1234") })
        }
    }

    // ---- A vault file's header ----

    @Test
    fun aVaultFileClaimingAHugeHeaderIsRefusedWithoutAllocatingIt() {
        val out = ByteArrayOutputStream()
        val vaultKey = VaultCrypto.newKey()
        VaultCrypto.encrypt(vaultKey, "{\"name\":\"a.jpg\"}".toByteArray(), ByteArray(1000).inputStream(), out)
        for (claimed in listOf((1 shl 20) + 1, 64 shl 20, Int.MAX_VALUE)) {
            val raw = out.toByteArray().copyOf()
            ByteBuffer.wrap(raw, 16, 4).putInt(claimed)
            val f = temp.newFile().apply { writeBytes(raw) }
            try {
                quick(500) { VaultCrypto.readHeader(vaultKey, f) }
                fail("a header of $claimed bytes was read")
            } catch (e: OutOfMemoryError) {
                fail("a header of $claimed bytes was allocated before being refused")
            } catch (expected: Exception) {
            }
        }
    }

    // ---- Maps ----

    @Test
    fun mapsAreOffUntilChosen() {
        // Map tiles come from a server: nothing is fetched until the person turns maps on.
        context.getSharedPreferences("lumen", Context.MODE_PRIVATE).edit().clear().commit()
        assertFalse(LumenPrefs(context).showMaps)
    }
}
