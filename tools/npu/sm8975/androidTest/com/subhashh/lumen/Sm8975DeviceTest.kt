package com.subhashh.lumen

import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.subhashh.lumen.ai.GpuCheck
import com.subhashh.lumen.ai.LumenAiEngine
import com.subhashh.lumen.ai.ModelCatalog
import com.subhashh.lumen.ai.Npu
import com.subhashh.lumen.ai.OcrModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files

@OptIn(LumenAiEngine::class)
@RunWith(AndroidJUnit4::class)
class Sm8975DeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var scratch: File

    @Before
    fun requireSm8975() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        assumeTrue(Build.SOC_MODEL.trim().substringBefore('-').equals("SM8975", ignoreCase = true))
        assertEquals("The SM8975 debug bundle and runtime must be installed", "SM8975", Npu.chip(context))
        scratch = Files.createTempDirectory(context.cacheDir.toPath(), "sm8975-test-").toFile()
    }

    @After
    fun clearTestFiles() {
        if (::scratch.isInitialized) scratch.deleteRecursively()
    }

    @Test
    fun searchMatchesCpu() {
        val model = ModelCatalog.Accurate
        val inputCount = 3 * model.spec.size * model.spec.size
        val compiled = asset("SM8975/siglip_visual.tflite")
        val expected = asset("reference/siglip_visual.bin")
        verify(GpuCheck.Target(scratch.name, compiled, inputCount, npu = compiled, expected = expected))
    }

    @Test
    fun ocrDetectionMatchesCpu() {
        val cpu = File(OcrModel.dir(context), OcrModel.DetGpu)
        assertTrue("Install Lumen's text recognition pack first", cpu.isFile)
        val compiled = asset("SM8975/ocr_det.tflite")
        verify(GpuCheck.Target(scratch.name, cpu, 960 * 960 * 3, npu = compiled))
    }

    @Test
    fun faceRecognitionMatchesCpu() {
        val compiled = asset("SM8975/adaface_ir101.tflite")
        val expected = asset("reference/adaface_ir101.bin")
        verify(GpuCheck.Target(scratch.name, compiled, 112 * 112 * 3, npu = compiled, expected = expected))
    }

    private fun verify(target: GpuCheck.Target) {
        try {
            val accepted = runBlocking { GpuCheck.useGpu(context, target) }
            assertTrue(GpuCheck.npuFailure(context, target.id).orEmpty(), accepted)
        } finally {
            GpuCheck.clearResult(context, target)
        }
    }

    private fun asset(name: String): File {
        return File(scratch, name.substringAfterLast('/')).also { file ->
            context.assets.open("lumen-npu/$name").use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            }
        }
    }
}
