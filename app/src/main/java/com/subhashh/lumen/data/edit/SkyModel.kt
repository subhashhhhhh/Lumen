package com.subhashh.lumen.data.edit

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.subhashh.lumen.ai.GpuCheck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The editor's Sky mask: U²-Net trained on skies (xiongzhu666, MIT), LiteRT with 16-bit weights,
 * downloaded on first use (huggingface.co/subhashhhhhh/lumen-sky, 88 MB). Takes the photo at
 * 320×320 and gives each pixel's chance of being sky; about 100 ms on a mid-range GPU.
 */
object SkyModel {
    private const val Tag = "LumenSky"
    private const val Repo = "subhashhhhhh/lumen-sky"
    private const val Commit = "e84d243554719fae41f4ca4b09d54ec0288be657"
    private const val FileName = "sky.tflite"
    private const val Sha256 = "b1548935343c81a8ebabf8dc2733da5241a712ee000ebe84741ce363d2711db4"
    const val Bytes = 88_105_520L
    const val Side = 320

    fun file(context: Context) = File(context.noBackupFilesDir, "models/sky/$FileName")
    fun installed(context: Context) = file(context).let { it.isFile && it.length() == Bytes }

    /** The download address: Hugging Face, or the mirror set in Settings, at the pinned commit. */
    fun url(mirror: String?) = "${mirror ?: "https://huggingface.co"}/$Repo/resolve/$Commit/$FileName"

    suspend fun download(context: Context, mirror: String?, onProgress: (Float) -> Unit = {}) =
        PinnedDownload.fetch(url(mirror), file(context), Sha256, Bytes, onProgress)

    suspend fun remove(context: Context) {
        release()
        file(context).parentFile?.deleteRecursively()
        File(context.noBackupFilesDir, "gpu-cache/sky").deleteRecursively()
    }

    private class Loaded(val environment: Environment, val model: CompiledModel)

    private val lock = Mutex()
    @Volatile private var loaded: Loaded? = null

    /** [photo]'s sky (upright, any size), [Side]×[Side], 0 to 1; null if the model isn't there or fails. */
    suspend fun mask(context: Context, photo: Bitmap): FloatArray? = withContext(Dispatchers.Default) {
        if (!installed(context)) return@withContext null
        lock.withLock {
            runCatching {
                val model = loaded?.model ?: load(context)
                val small = Bitmap.createScaledBitmap(photo, Side, Side, true)
                val pixels = IntArray(Side * Side)
                small.getPixels(pixels, 0, Side, 0, 0, Side, Side)
                if (small !== photo) small.recycle()
                val input = FloatArray(3 * Side * Side)
                for (i in pixels.indices) {
                    val p = pixels[i]
                    input[3 * i] = ((p shr 16) and 0xFF).toFloat()
                    input[3 * i + 1] = ((p shr 8) and 0xFF).toFloat()
                    input[3 * i + 2] = (p and 0xFF).toFloat()
                }
                val inputs = model.createInputBuffers(0)
                val outputs = model.createOutputBuffers(0)
                try {
                    inputs[0].writeFloat(input)
                    val start = SystemClock.elapsedRealtime()
                    model.run(inputs, outputs, 0)
                    val out = outputs[0].readFloat()
                    Log.i(Tag, "sky in ${SystemClock.elapsedRealtime() - start} ms")
                    FloatArray(Side * Side) { out[it].coerceIn(0f, 1f) }
                } finally {
                    inputs.forEach { it.close() }
                    outputs.forEach { it.close() }
                }
            }.onFailure { Log.w(Tag, "sky failed", it) }.getOrNull()
        }
    }

    private suspend fun load(context: Context): CompiledModel {
        val path = file(context)
        // Checked once in a separate process: a GPU driver that crashes on this model can't take Lumen down.
        val gpu = GpuCheck.useGpu(context, GpuCheck.Target(FileName, path, 3 * Side * Side, mask = true))
        val options = CompiledModel.Options(if (gpu) Accelerator.GPU else Accelerator.CPU).apply {
            if (gpu) {
                gpuOptions = CompiledModel.GpuOptions(
                    precision = CompiledModel.GpuOptions.Precision.FP16,
                    serializationDir = File(context.noBackupFilesDir, "gpu-cache/sky").apply { mkdirs() }.path,
                    modelCacheKey = Sha256.take(16),
                    serializeProgramCache = true,
                )
            } else {
                cpuOptions = CompiledModel.CpuOptions(numThreads = 4)
            }
        }
        val environment = Environment.create()
        val start = SystemClock.elapsedRealtime()
        val model = CompiledModel.create(path.path, options, environment)
        Log.i(Tag, "loaded on ${if (gpu) "GPU" else "CPU"} in ${SystemClock.elapsedRealtime() - start} ms")
        loaded = Loaded(environment, model)
        return model
    }

    /** Frees the model (the editor calls this when it closes); waits for a run in progress. */
    suspend fun release() = lock.withLock {
        val current = loaded ?: return@withLock
        loaded = null
        runCatching { current.model.close(); current.environment.close() }
    }
}
