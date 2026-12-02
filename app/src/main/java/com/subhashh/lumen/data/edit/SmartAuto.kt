package com.subhashh.lumen.data.edit

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/**
 * The editor's Auto: HDRNet (Gharbi et al., SIGGRAPH 2017; Google's pretrained "expert C" weights,
 * Apache 2.0), downloaded on the first tap (huggingface.co/subhashhhhhh/lumen-smart-auto).
 *
 * A small network looks at the photo at 256×256 and gives a 16×16×8 grid of colour formulas
 * ([Grid]): for each region of the picture and level of brightness, a 3×4 matrix that turns an
 * sRGB colour into the retouched one. Auto doesn't apply that itself: [sliders] finds the Light
 * and Colour slider values that come closest to it, so the person can adjust them. The network
 * runs here in plain Kotlin (no ML runtime): its maths is checked against TensorFlow's by the
 * export script, and against the export's numbers by tests.
 */
object SmartAuto {

    private const val Repo = "subhashhhhhh/lumen-smart-auto"
    private const val Commit = "743367bc14fa4dc2c9c969dd4fc6d86d36fbac1e"
    private const val FileName = "smart-auto-hdrnet.bin"
    private const val Sha256 = "15e79b847fa041df5feabfd6b8cd4e8284c3dd60b31ae549da62f269b9de5ead"
    const val Bytes = 1_928_444L

    fun file(context: Context) = File(context.noBackupFilesDir, "models/smart-auto/$FileName")
    fun installed(context: Context) = file(context).let { it.isFile && it.length() == Bytes }

    /** The download address: Hugging Face, or the mirror set in Settings, at the pinned commit. */
    fun url(mirror: String?) = "${mirror ?: "https://huggingface.co"}/$Repo/resolve/$Commit/$FileName"

    /**
     * Downloads the weights (about 2 MB), checks their SHA-256 and keeps them. [onProgress] gets
     * 0 to 1. Throws on failure; nothing half-written is left.
     */
    suspend fun download(context: Context, mirror: String?, onProgress: (Float) -> Unit = {}) = withContext(Dispatchers.IO) {
        val target = file(context)
        target.parentFile?.mkdirs()
        val part = File(target.path + ".part")
        try {
            val connection = URL(url(mirror)).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", "Lumen")
            check(connection.responseCode == 200) { "HTTP ${connection.responseCode}" }
            val digest = MessageDigest.getInstance("SHA-256")
            var done = 0L
            connection.inputStream.use { input ->
                FileOutputStream(part).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        done += n
                        onProgress((done.toFloat() / Bytes).coerceAtMost(1f))
                    }
                    out.fd.sync()
                }
            }
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            check(sha == Sha256) { "Checksum mismatch" }
            check(part.renameTo(target)) { "Couldn't keep the download" }
        } finally {
            part.delete()
        }
    }

    fun remove(context: Context) {
        file(context).parentFile?.deleteRecursively()
        cached = null
    }

    @Volatile private var cached: Weights? = null

    /** The weights, read once. Null if they aren't downloaded or can't be read. */
    fun weights(context: Context): Weights? = cached ?: runCatching {
        Weights.read(file(context).readBytes())
    }.onFailure { Log.w("SmartAuto", "Couldn't read the Auto model", it) }.getOrNull()?.also { cached = it }

    /** The network's weights, in the export's order (TF layouts: conv HWIO, fc [in, out]). */
    class Weights(val tensors: List<FloatArray>) {
        val ccm: FloatArray get() = tensors[23]
        val ccmBias: FloatArray get() = tensors[24]
        val shifts: FloatArray get() = tensors[25]
        val slopes: FloatArray get() = tensors[26]
        val mix: FloatArray get() = tensors[27]
        val mixBias: Float get() = tensors[28][0]

        companion object {
            const val Count = 29

            fun read(bytes: ByteArray): Weights {
                val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                val magic = ByteArray(4).also { buffer.get(it) }
                require(String(magic, Charsets.US_ASCII) == "LHN1") { "Not an Auto model" }
                val count = buffer.int
                require(count == Count) { "Expected $Count tensors, found $count" }
                return Weights(List(count) { FloatArray(buffer.int).also { buffer.asFloatBuffer().get(it); buffer.position(buffer.position() + it.size * 4) } })
            }
        }
    }

    /**
     * The colour formulas for one photo: [values] laid out [gy 16][gx 16][z 8][o 3][i 4], where
     * output channel o = Σ coefficient(o, i) × input(i) for red, green, blue, plus coefficient(o, 3).
     */
    class Grid(val values: FloatArray) {
        companion object {
            const val Height = 16
            const val Width = 16
            const val Depth = 8
        }
    }

    /** [photo] (any size, upright) through the network: its grid. Off the main thread. */
    fun grid(weights: Weights, photo: Bitmap): Grid {
        // The original resizes with nearest neighbour (skimage order 0).
        val small = Bitmap.createScaledBitmap(photo, Input, Input, false)
        val pixels = IntArray(Input * Input)
        small.getPixels(pixels, 0, Input, 0, 0, Input, Input)
        if (small !== photo) small.recycle()
        val input = FloatArray(Input * Input * 3)
        for (k in pixels.indices) {
            val c = pixels[k]
            input[k * 3] = ((c shr 16) and 0xFF) / 255f
            input[k * 3 + 1] = ((c shr 8) and 0xFF) / 255f
            input[k * 3 + 2] = (c and 0xFF) / 255f
        }
        return Grid(coefficients(weights, input))
    }

    /** The network on a 256×256 sRGB picture ([input], HWC, 0 to 1): the grid values. Plain maths, for tests too. */
    fun coefficients(weights: Weights, input: FloatArray): FloatArray {
        val t = weights.tensors
        var x = Tensor(input, Input, Input, 3)
        for (i in 0 until 4) x = conv(x, t[i * 2], t[i * 2 + 1], stride = 2, relu = true)
        val splat = x
        var g = conv(splat, t[8], t[9], stride = 2, relu = true)
        g = conv(g, t[10], t[11], stride = 2, relu = true)
        var v = dense(g.data, t[12], t[13], relu = true)
        v = dense(v, t[14], t[15], relu = true)
        v = dense(v, t[16], t[17], relu = false)
        var local = conv(splat, t[18], t[19], stride = 1, relu = true)
        local = conv(local, t[20], null, stride = 1, relu = false)
        // Fusion: the local features plus the global ones, at every cell.
        val fused = FloatArray(local.data.size)
        val channels = local.channels
        for (k in fused.indices) fused[k] = maxOf(0f, local.data[k] + v[k % channels])
        val pred = conv(Tensor(fused, local.height, local.width, channels), t[21], t[22], stride = 1, relu = false)
        // Channel (3·i + o)·8 + z, as TensorFlow's split and stack unroll it, to [gy][gx][z][o][i].
        val out = FloatArray(Grid.Height * Grid.Width * Grid.Depth * 12)
        for (gy in 0 until Grid.Height) for (gx in 0 until Grid.Width) {
            val cell = (gy * Grid.Width + gx)
            for (z in 0 until Grid.Depth) for (o in 0 until 3) for (i in 0 until 4) {
                out[((cell * Grid.Depth + z) * 3 + o) * 4 + i] = pred.data[cell * pred.channels + (3 * i + o) * Grid.Depth + z]
            }
        }
        return out
    }

    /** A picture's activations, HWC. */
    private class Tensor(val data: FloatArray, val height: Int, val width: Int, val channels: Int)

    /** TensorFlow's "SAME" convolution (extra padding on the bottom and right), kernel HWIO. */
    private fun conv(x: Tensor, kernel: FloatArray, bias: FloatArray?, stride: Int, relu: Boolean): Tensor {
        // The one layer without a bias (local conv2) is a 3×3 kernel.
        val outChannels = bias?.size ?: (kernel.size / (x.channels * 9))
        val side = kernelSide(kernel, x.channels, outChannels)
        val outH = (x.height + stride - 1) / stride
        val outW = (x.width + stride - 1) / stride
        val padTop = maxOf((outH - 1) * stride + side - x.height, 0) / 2
        val padLeft = maxOf((outW - 1) * stride + side - x.width, 0) / 2
        val out = FloatArray(outH * outW * outChannels)
        val inC = x.channels
        for (oy in 0 until outH) for (ox in 0 until outW) {
            val o = (oy * outW + ox) * outChannels
            if (bias != null) System.arraycopy(bias, 0, out, o, outChannels)
            for (ky in 0 until side) {
                val iy = oy * stride + ky - padTop
                if (iy < 0 || iy >= x.height) continue
                for (kx in 0 until side) {
                    val ix = ox * stride + kx - padLeft
                    if (ix < 0 || ix >= x.width) continue
                    val inBase = (iy * x.width + ix) * inC
                    val kBase = (ky * side + kx) * inC * outChannels
                    for (ci in 0 until inC) {
                        val value = x.data[inBase + ci]
                        if (value == 0f) continue
                        val kRow = kBase + ci * outChannels
                        for (co in 0 until outChannels) out[o + co] += value * kernel[kRow + co]
                    }
                }
            }
            if (relu) for (co in 0 until outChannels) if (out[o + co] < 0f) out[o + co] = 0f
        }
        return Tensor(out, outH, outW, outChannels)
    }

    /** A square kernel's side, from its size (HWIO): 1 or 3 here. */
    private fun kernelSide(kernel: FloatArray, inC: Int, outC: Int): Int {
        val area = kernel.size / (inC * outC)
        return kotlin.math.sqrt(area.toDouble()).toInt()
    }

    /** A fully connected layer, weights [in, out]. */
    private fun dense(x: FloatArray, weights: FloatArray, bias: FloatArray, relu: Boolean): FloatArray {
        val outN = bias.size
        val out = bias.copyOf()
        for (i in x.indices) {
            val value = x[i]
            if (value == 0f) continue
            val row = i * outN
            for (j in 0 until outN) out[j] += value * weights[row + j]
        }
        if (relu) for (j in out.indices) if (out[j] < 0f) out[j] = 0f
        return out
    }

    const val Input = 256

    /** The sliders Auto sets: Light's and Colour's. */
    val Sliders = listOf(
        Adjustment.Exposure, Adjustment.Brilliance, Adjustment.Highlights, Adjustment.Shadows, Adjustment.Contrast,
        Adjustment.Whites, Adjustment.Blacks, Adjustment.Warmth, Adjustment.Tint, Adjustment.Vibrance, Adjustment.Saturation,
    )

    /**
     * The slider values that come closest to HDRNet's retouch of [photo] (upright, any size): it
     * looks at the photo, retouches a sample of its pixels, then the sliders are searched for the
     * edit that matches those best. Small values are preferred, and sliders working against each
     * other (Vibrance up, Saturation down) are avoided, so the result reads like a person's edit.
     * Off the main thread; about half a second.
     */
    fun sliders(weights: Weights, photo: Bitmap): Map<Adjustment, Float> {
        val grid = grid(weights, photo)
        // An even sample of pixels: the photo, its HDRNet retouch (both sRGB) and its linear colour.
        val across = SampleSide
        val down = maxOf(1, (SampleSide.toLong() * photo.height / photo.width).toInt())
        val n = across * down
        val linear = FloatArray(n * 3)
        val target = FloatArray(n * 3)
        for (j in 0 until down) for (i in 0 until across) {
            val u = (i + 0.5f) / across
            val v = (j + 0.5f) / down
            val c = photo.getPixel((u * photo.width).toInt().coerceAtMost(photo.width - 1), (v * photo.height).toInt().coerceAtMost(photo.height - 1))
            val r = ((c shr 16) and 0xFF) / 255f
            val g = ((c shr 8) and 0xFF) / 255f
            val b = (c and 0xFF) / 255f
            val k = (j * across + i) * 3
            linear[k] = EditColor.toLinear(r); linear[k + 1] = EditColor.toLinear(g); linear[k + 2] = EditColor.toLinear(b)
            retouch(weights, grid, r, g, b, u, v, target, k)
        }

        fun cost(values: FloatArray): Float {
            val p = paramsOf(values)
            var err = 0.0
            for (k in 0 until n) {
                val out = EditColor.pixel(p, linear[k * 3], linear[k * 3 + 1], linear[k * 3 + 2])
                for (c in 0 until 3) {
                    val d = out[c] - target[k * 3 + c]
                    err += d * d
                }
            }
            var size = 0f
            for (x in values) size += x * x
            var fight = 0f
            for ((a, b) in Opposed) fight += maxOf(0f, -values[a] * values[b])
            return (err / (n * 3)).toFloat() + Lambda * size / values.size + Mu * fight
        }

        // Coordinate search: nudge one slider at a time, halving the step when nothing helps.
        val values = FloatArray(Sliders.size)
        var best = cost(values)
        var step = 0.25f
        while (step >= 0.01f) {
            var improved = false
            for (s in values.indices) {
                for (direction in intArrayOf(1, -1)) {
                    val old = values[s]
                    val tried = (old + direction * step).coerceIn(-1f, 1f)
                    if (tried == old) continue
                    values[s] = tried
                    val c = cost(values)
                    if (c < best) {
                        best = c
                        improved = true
                        break
                    }
                    values[s] = old
                }
            }
            if (!improved) step /= 2f
        }
        // Whole percent, as the dials show them; the smallest left out.
        return Sliders.indices.associate { Sliders[it] to (Math.round(values[it] * 100f) / 100f).let { v -> if (kotlin.math.abs(v) < 0.03f) 0f else v } }
    }

    /** EditColor's numbers for slider [values] in [Sliders] order, nothing else moved. */
    private fun paramsOf(values: FloatArray): EditColor.Params {
        val exposure = Math.pow(2.0, 2.0 * values[0]).toFloat()
        val warmth = values[7]
        val tint = values[8]
        fun stops(x: Float) = Math.pow(2.0, x.toDouble()).toFloat()
        return EditColor.Params(
            gain = floatArrayOf(
                exposure * stops(EditColor.WarmthStops * warmth + EditColor.TintStops / 2 * tint),
                exposure * stops(-EditColor.TintStops * tint),
                exposure * stops(-EditColor.WarmthStops * warmth + EditColor.TintStops / 2 * tint),
            ),
            brilliance = values[1], highlights = values[2], shadows = values[3], contrast = values[4],
            whites = values[5], blacks = values[6], vibrance = values[9], saturation = values[10],
            mixer = FloatArray(ColorBand.entries.size * 3), curves = null, matrix = null,
        )
    }

    /**
     * HDRNet's retouch of one sRGB colour at [u], [v] (0 to 1 across the upright photo), into
     * [out] at [at]: the learned guide gives its brightness level, and the formula there,
     * interpolated between the nearest cells (centres at half a cell, edges clamped), its colour.
     */
    fun retouch(weights: Weights, grid: Grid, r: Float, g: Float, b: Float, u: Float, v: Float, out: FloatArray, at: Int) {
        val ccm = weights.ccm
        val bias = weights.ccmBias
        // TensorFlow multiplies the colour as a row: input[i] × ccm[i][j].
        val gIn = FloatArray(3) { j -> r * ccm[j] + g * ccm[3 + j] + b * ccm[6 + j] + bias[j] }
        var level = weights.mixBias
        for (ch in 0 until 3) {
            var acc = 0f
            for (k in 0 until 16) acc += weights.slopes[ch * 16 + k] * maxOf(gIn[ch] - weights.shifts[ch * 16 + k], 0f)
            level += weights.mix[ch] * acc
        }
        val fx = u.coerceIn(0f, 1f) * Grid.Width - 0.5f
        val fy = v.coerceIn(0f, 1f) * Grid.Height - 0.5f
        val fz = level.coerceIn(0f, 1f) * Grid.Depth - 0.5f
        val x0 = kotlin.math.floor(fx).toInt(); val y0 = kotlin.math.floor(fy).toInt(); val z0 = kotlin.math.floor(fz).toInt()
        val tx = fx - x0; val ty = fy - y0; val tz = fz - z0
        val coef = FloatArray(12)
        for (dy in 0..1) for (dx in 0..1) for (dz in 0..1) {
            val w = (if (dx == 1) tx else 1 - tx) * (if (dy == 1) ty else 1 - ty) * (if (dz == 1) tz else 1 - tz)
            if (w == 0f) continue
            val gx = (x0 + dx).coerceIn(0, Grid.Width - 1)
            val gy = (y0 + dy).coerceIn(0, Grid.Height - 1)
            val gz = (z0 + dz).coerceIn(0, Grid.Depth - 1)
            val base = ((gy * Grid.Width + gx) * Grid.Depth + gz) * 12
            for (k in 0 until 12) coef[k] += w * grid.values[base + k]
        }
        for (o in 0 until 3) {
            out[at + o] = (coef[o * 4] * r + coef[o * 4 + 1] * g + coef[o * 4 + 2] * b + coef[o * 4 + 3]).coerceIn(0f, 1f)
        }
    }

    /** Pixels across the sample Auto matches. */
    private const val SampleSide = 48
    /** How much small values are preferred, and sliders working against each other avoided. */
    private const val Lambda = 0.004f
    private const val Mu = 0.004f
    /** Pairs (in [Sliders] order) that shouldn't pull opposite ways. */
    private val Opposed = listOf(9 to 10, 2 to 5, 3 to 6, 1 to 3, 0 to 5)
}
