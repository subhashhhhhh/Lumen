package com.subhashh.lumen.data.edit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Smart Auto (b772d5b): HDRNet's network in plain Kotlin. The real weights aren't in the repo, so
 * the network is checked against a separate reference written from TensorFlow's definitions
 * ("SAME" padding as explicit zero padding, the grid unrolled with split and stack as HDRNet's
 * code does it), on random weights of the real shapes. The tester also ran the real weights
 * through a numpy version of the same reference on photos (2 Dec): coherent results.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SmartAutoTest {

    private val context: Context = RuntimeEnvironment.getApplication()

    /** The published file's tensor sizes, in order (checked on HF @743367b). */
    private val sizes = intArrayOf(
        216, 8, 1152, 16, 4608, 32, 18432, 64, // splat: 3→8→16→32→64, 3×3 stride 2
        36864, 64, 36864, 64, // global convs 64→64 stride 2
        262144, 256, 32768, 128, 8192, 64, // global fc 1024→256→128→64
        36864, 64, 36864, // local 64→64, then 64→64 without bias
        6144, 96, // prediction 1×1, 64→96
        9, 3, 48, 48, 3, 1, // guide: ccm, bias, shifts, slopes, mix, mix bias
    )

    @Before
    @After
    fun clean() = SmartAuto.remove(context)

    private fun randomWeights(seed: Int = 7): SmartAuto.Weights {
        val random = Random(seed)
        // Kernels scaled by their fan-in so activations stay near 1 through the layers.
        val fanIn = mapOf(0 to 27, 2 to 72, 4 to 144, 6 to 288, 8 to 576, 10 to 576, 12 to 1024, 14 to 256, 16 to 128, 18 to 576, 20 to 576, 21 to 64)
        return SmartAuto.Weights(sizes.mapIndexed { index, n ->
            val a = fanIn[index]?.let { sqrt(3.0 / it).toFloat() } ?: 0.1f
            FloatArray(n) { (random.nextFloat() * 2 - 1) * a }
        })
    }

    private fun encode(tensors: List<FloatArray>, magic: String = "LHN1"): ByteArray {
        val buffer = ByteBuffer.allocate(8 + tensors.sumOf { 4 + it.size * 4 }).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put(magic.toByteArray(Charsets.US_ASCII)).putInt(tensors.size)
        for (t in tensors) { buffer.putInt(t.size); for (v in t) buffer.putFloat(v) }
        return buffer.array()
    }

    // --- The reference, from TensorFlow's definitions ---

    private class T(val h: Int, val w: Int, val c: Int, val d: DoubleArray) {
        operator fun get(y: Int, x: Int, ch: Int) = d[(y * w + x) * c + ch]
    }

    /** tf.nn.conv2d(padding="SAME"): pad (total / 2 before, the rest after) with zeros, then a valid convolution. */
    private fun refConv(x: T, kernel: FloatArray, bias: FloatArray?, side: Int, outC: Int, stride: Int, relu: Boolean): T {
        val outH = (x.h + stride - 1) / stride
        val outW = (x.w + stride - 1) / stride
        val padH = max((outH - 1) * stride + side - x.h, 0)
        val padW = max((outW - 1) * stride + side - x.w, 0)
        val ph = x.h + padH
        val pw = x.w + padW
        val padded = T(ph, pw, x.c, DoubleArray(ph * pw * x.c))
        for (y in 0 until x.h) for (xx in 0 until x.w) for (ch in 0 until x.c) {
            padded.d[((y + padH / 2) * pw + xx + padW / 2) * x.c + ch] = x[y, xx, ch]
        }
        val out = DoubleArray(outH * outW * outC)
        for (oy in 0 until outH) for (ox in 0 until outW) for (co in 0 until outC) {
            var sum = bias?.get(co)?.toDouble() ?: 0.0
            for (ky in 0 until side) for (kx in 0 until side) for (ci in 0 until x.c) {
                sum += padded[oy * stride + ky, ox * stride + kx, ci] * kernel[((ky * side + kx) * x.c + ci) * outC + co]
            }
            out[(oy * outW + ox) * outC + co] = if (relu) max(sum, 0.0) else sum
        }
        return T(outH, outW, outC, out)
    }

    private fun refDense(x: DoubleArray, weights: FloatArray, bias: FloatArray, relu: Boolean) = DoubleArray(bias.size) { j ->
        var sum = bias[j].toDouble()
        for (i in x.indices) sum += x[i] * weights[i * bias.size + j]
        if (relu) max(sum, 0.0) else sum
    }

    /** HDRNet's coefficients, as models.py builds them, then unrolled as its split/stack does. */
    private fun reference(w: SmartAuto.Weights, input: FloatArray): DoubleArray {
        val t = w.tensors
        var x = T(256, 256, 3, DoubleArray(input.size) { input[it].toDouble() })
        val channels = intArrayOf(8, 16, 32, 64)
        for (i in 0 until 4) x = refConv(x, t[2 * i], t[2 * i + 1], 3, channels[i], 2, true)
        val splat = x
        val g = refConv(refConv(splat, t[8], t[9], 3, 64, 2, true), t[10], t[11], 3, 64, 2, true)
        assertEquals(4, g.h)
        var v = refDense(g.d, t[12], t[13], true) // flatten is HWC order
        v = refDense(v, t[14], t[15], true)
        v = refDense(v, t[16], t[17], false)
        val local = refConv(refConv(splat, t[18], t[19], 3, 64, 1, true), t[20], null, 3, 64, 1, false)
        val fused = T(16, 16, 64, DoubleArray(local.d.size) { max(local.d[it] + v[it % 64], 0.0) })
        val pred = refConv(fused, t[21], t[22], 1, 96, 1, false)
        // tf.stack(tf.split(x, 12, axis=3), axis=4): chunk c holds channels 8c until 8c+8 → [z][c].
        // tf.stack(tf.split(x, 4, axis=4), axis=5): group i holds c = 3i until 3i+3 → [z][o][i].
        val out = DoubleArray(16 * 16 * 8 * 12)
        for (cell in 0 until 256) {
            val chunks = List(12) { c -> List(8) { z -> pred.d[cell * 96 + c * 8 + z] } }
            val groups = List(4) { i -> chunks.subList(3 * i, 3 * i + 3) }
            for (z in 0 until 8) for (o in 0 until 3) for (i in 0 until 4) out[((cell * 8 + z) * 3 + o) * 4 + i] = groups[i][o][z]
        }
        return out
    }

    // --- The network ---

    @Test
    fun theNetworkMatchesTensorFlowsDefinitions() {
        val weights = randomWeights()
        val random = Random(3)
        val input = FloatArray(256 * 256 * 3) { random.nextFloat() }
        val got = SmartAuto.coefficients(weights, input)
        val want = reference(weights, input)
        assertEquals(want.size, got.size)
        var worst = 0.0
        for (k in want.indices) worst = max(worst, abs(got[k] - want[k]) / max(1.0, abs(want[k])))
        assertTrue("worst difference $worst", worst < 1e-3)
        assertTrue("random weights gave a flat grid; the test proves nothing", want.toSet().size > 1000)
    }

    @Test
    fun eachFormulaLandsWhereTheShaderReadsIt() {
        // Everything zero but the prediction's bias: channel n's value is n, so each slot says where it came from.
        val tensors = sizes.map { FloatArray(it) }.toMutableList()
        tensors[22] = FloatArray(96) { it.toFloat() }
        val grid = SmartAuto.coefficients(SmartAuto.Weights(tensors), FloatArray(256 * 256 * 3) { 0.5f })
        for (cell in 0 until 256) for (z in 0 until 8) for (o in 0 until 3) for (i in 0 until 4) {
            assertEquals("cell $cell z $z o $o i $i", ((3 * i + o) * 8 + z).toFloat(), grid[((cell * 8 + z) * 3 + o) * 4 + i], 0f)
        }
    }

    @Test
    fun aPhotoIsReadAsRgbAndShrunkByNearestNeighbour() {
        val weights = randomWeights(11)
        // 512×512: red left, blue right, a green bottom quarter, edges on even pixels so nearest
        // neighbour gives exact halves; filtering would mix colours at the edges.
        val photo = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        for (y in 0 until 512) for (x in 0 until 512) {
            photo.setPixel(x, y, when { y >= 384 -> Color.rgb(10, 200, 30); x < 256 -> Color.rgb(220, 20, 40); else -> Color.rgb(5, 60, 250) })
        }
        val input = FloatArray(256 * 256 * 3)
        for (y in 0 until 256) for (x in 0 until 256) {
            val (r, g, b) = when { y >= 192 -> Triple(10, 200, 30); x < 128 -> Triple(220, 20, 40); else -> Triple(5, 60, 250) }
            input[(y * 256 + x) * 3] = r / 255f
            input[(y * 256 + x) * 3 + 1] = g / 255f
            input[(y * 256 + x) * 3 + 2] = b / 255f
        }
        assertArrayEquals(SmartAuto.coefficients(weights, input), SmartAuto.grid(weights, photo).values, 1e-5f)
        assertFalse("the photo itself was recycled", photo.isRecycled)
    }

    // --- The weights file ---

    @Test
    fun weightsReadBackInOrder() {
        val tensors = randomWeights().tensors
        val read = SmartAuto.Weights.read(encode(tensors))
        assertEquals(29, read.tensors.size)
        for (k in tensors.indices) assertArrayEquals("tensor $k", tensors[k], read.tensors[k], 0f)
        assertArrayEquals(tensors[23], read.ccm, 0f)
        assertEquals(tensors[28][0], read.mixBias, 0f)
    }

    @Test
    fun anythingElseIsRefused() {
        val tensors = randomWeights().tensors
        for (bad in listOf(encode(tensors, "LHN2"), encode(tensors.dropLast(1)), ByteArray(3))) {
            try {
                SmartAuto.Weights.read(bad)
                fail("read a file that isn't the Auto model")
            } catch (_: Exception) {
            }
        }
    }

    @Test
    fun onlyTheWholeFileCountsAsInstalled() {
        val file = SmartAuto.file(context)
        assertFalse(SmartAuto.installed(context))
        file.parentFile!!.mkdirs()
        file.writeBytes(ByteArray(1000))
        assertFalse("a cut-off download counted", SmartAuto.installed(context))
        file.writeBytes(ByteArray(SmartAuto.Bytes.toInt()))
        assertTrue(SmartAuto.installed(context))
        assertTrue("not kept out of backups", file.path.startsWith(context.noBackupFilesDir.path))
    }

    @Test
    fun noModelNoWeights() {
        assertNull(SmartAuto.weights(context))
        val file = SmartAuto.file(context).apply { parentFile!!.mkdirs(); writeBytes(ByteArray(64)) }
        assertNull("garbage read as weights", SmartAuto.weights(context))
        file.writeBytes(encode(randomWeights().tensors))
        assertNotNull(SmartAuto.weights(context))
        SmartAuto.remove(context)
        assertFalse(file.exists())
        assertNull("still served from memory after Remove", SmartAuto.weights(context))
    }

    @Test
    fun theAddressIsPinnedAndFollowsTheMirror() {
        val official = SmartAuto.url(null)
        assertTrue(official, official.startsWith("https://huggingface.co/subhashhhhhh/lumen-smart-auto/resolve/"))
        val commit = official.substringAfter("/resolve/").substringBefore("/")
        assertTrue("not pinned to a commit: $commit", Regex("[0-9a-f]{40}").matches(commit))
        assertEquals(official.replace("https://huggingface.co", "https://hf-mirror.com"), SmartAuto.url("https://hf-mirror.com"))
    }

    // --- The download ---

    private fun serve(status: Int, body: ByteArray, test: (String) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            exchange.sendResponseHeaders(status, if (status == 200) body.size.toLong() else -1)
            if (status == 200) exchange.responseBody.use { it.write(body) } else exchange.close()
        }
        server.start()
        try {
            test("http://127.0.0.1:${server.address.port}")
        } finally {
            server.stop(0)
        }
    }

    private fun assertNothingLeft() {
        val folder = SmartAuto.file(context).parentFile!!
        assertEquals("left behind: ${folder.list()?.toList()}", 0, folder.list()?.size ?: 0)
        assertFalse(SmartAuto.installed(context))
    }

    @Test
    fun aWrongFileIsNeverKept() {
        // The right length, the wrong bytes: only the checksum can tell.
        serve(200, ByteArray(SmartAuto.Bytes.toInt()) { 7 }) { mirror ->
            val failed = runCatching { runBlocking { SmartAuto.download(context, mirror) } }
            assertTrue("a file with the wrong checksum was accepted", failed.isFailure)
        }
        assertNothingLeft()
    }

    @Test
    fun aFailedRequestLeavesNothing() {
        serve(404, ByteArray(0)) { mirror ->
            assertTrue(runCatching { runBlocking { SmartAuto.download(context, mirror) } }.isFailure)
        }
        assertNothingLeft()
    }

    @Test
    fun progressStaysBetweenZeroAndOne() {
        val seen = mutableListOf<Float>()
        serve(200, ByteArray(300_000) { 1 }) { mirror ->
            runCatching { runBlocking { SmartAuto.download(context, mirror) { seen += it } } }
        }
        assertTrue("no progress reported", seen.isNotEmpty())
        assertTrue(seen.all { it in 0f..1f })
        assertEquals(seen.sorted(), seen)
    }

    // --- Auto's sliders (a1eab9e) ---

    /** Weights whose grid is the same formula everywhere: out = [gain] × colour + [offset] per channel. */
    private fun uniformRetouch(gain: Float, offset: FloatArray = FloatArray(3)): SmartAuto.Weights {
        val tensors = sizes.map { FloatArray(it) }.toMutableList()
        tensors[22] = FloatArray(96) { channel ->
            val i = channel / 8 / 3
            val o = channel / 8 % 3
            when { i == 3 -> offset[o]; i == o -> gain; else -> 0f }
        }
        return SmartAuto.Weights(tensors)
    }

    /** A 300×200 photo with every kind of colour: red across, green down, blue in bands. */
    private fun colourful() = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply {
        for (y in 0 until 200) for (x in 0 until 300) setPixel(x, y, Color.rgb(20 + x * 210 / 300, 20 + y * 210 / 200, if ((x / 50 + y / 50) % 2 == 0) 60 else 190))
    }

    @Test
    fun retouchMatchesHdrnetsSlicing() {
        // bilateral_slice_apply: gx = (x + 0.5) · gw / w, cells centred at half a cell, tent weights, indices clamped.
        val random = Random(5)
        val weights = randomWeights(9)
        val grid = SmartAuto.Grid(FloatArray(16 * 16 * 8 * 12) { random.nextFloat() * 1.2f - 0.1f })
        val out = FloatArray(3)
        repeat(400) {
            val (r, g, b) = Triple(random.nextFloat(), random.nextFloat(), random.nextFloat())
            val u = if (it % 10 == 0) 0f else if (it % 10 == 1) 1f else random.nextFloat()
            val v = if (it % 7 == 0) 0.999f else random.nextFloat()
            SmartAuto.retouch(weights, grid, r, g, b, u, v, out, 0)
            val gIn = DoubleArray(3) { j -> r * weights.ccm[j] + g * weights.ccm[3 + j] + b * weights.ccm[6 + j] + weights.ccmBias[j].toDouble() }
            var level = weights.mixBias.toDouble()
            for (ch in 0 until 3) for (k in 0 until 16) level += weights.mix[ch] * weights.slopes[ch * 16 + k] * max(gIn[ch] - weights.shifts[ch * 16 + k], 0.0)
            val gx = u * 16.0; val gy = v * 16.0; val gz = level.coerceIn(0.0, 1.0) * 8
            val want = DoubleArray(3)
            for (yy in Math.floor(gy - 0.5).toInt().let { it..it + 1 })
                for (xx in Math.floor(gx - 0.5).toInt().let { it..it + 1 })
                    for (zz in Math.floor(gz - 0.5).toInt().let { it..it + 1 }) {
                        val w = max(1 - abs(yy + 0.5 - gy), 0.0) * max(1 - abs(xx + 0.5 - gx), 0.0) * max(1 - abs(zz + 0.5 - gz), 0.0)
                        val base = ((yy.coerceIn(0, 15) * 16 + xx.coerceIn(0, 15)) * 8 + zz.coerceIn(0, 7)) * 12
                        for (o in 0 until 3) want[o] += w * (grid.values[base + o * 4] * r + grid.values[base + o * 4 + 1] * g + grid.values[base + o * 4 + 2] * b + grid.values[base + o * 4 + 3])
                    }
            for (o in 0 until 3) assertEquals("pixel $it channel $o", want[o].coerceIn(0.0, 1.0), out[o].toDouble(), 1e-4)
        }
    }

    @Test
    fun aRetouchThatChangesNothingMovesNoSlider() {
        val sliders = SmartAuto.sliders(uniformRetouch(1f), colourful())
        assertEquals(SmartAuto.Sliders.toSet(), sliders.keys)
        assertTrue("sliders moved for no change: $sliders", sliders.values.all { it == 0f })
    }

    @Test
    fun aDarkerRetouchLowersExposureAndNothingElseMuch() {
        val sliders = SmartAuto.sliders(uniformRetouch(0.7f), colourful())
        assertTrue("$sliders", sliders.getValue(Adjustment.Exposure) < 0f || sliders.getValue(Adjustment.Whites) < 0f)
        for (colour in listOf(Adjustment.Warmth, Adjustment.Tint)) assertTrue("$colour moved: $sliders", abs(sliders.getValue(colour)) <= 0.1f)
    }

    @Test
    fun aWarmerRetouchRaisesWarmth() {
        val sliders = SmartAuto.sliders(uniformRetouch(1f, floatArrayOf(0.07f, 0f, -0.07f)), colourful())
        assertTrue("$sliders", sliders.getValue(Adjustment.Warmth) > 0f)
    }

    @Test
    fun theChosenSlidersBringTheRealEditorCloserToTheRetouch() {
        // Auto models the sliders with its own copy of EditColor.params: if the two drift apart, the
        // values it picks stop doing in the editor what it thought they would.
        val photo = colourful()
        for (weights in listOf(uniformRetouch(0.7f), uniformRetouch(1f, floatArrayOf(0.07f, 0f, -0.07f)), uniformRetouch(1.25f, floatArrayOf(-0.05f, 0f, 0f)))) {
            val grid = SmartAuto.grid(weights, photo)
            val sliders = SmartAuto.sliders(weights, photo)
            var edit = PhotoEdit()
            for ((adjustment, value) in sliders) edit = edit.with(adjustment, value)
            val edited = EditColor.params(edit)
            val plain = EditColor.params(PhotoEdit())
            var before = 0.0
            var after = 0.0
            val target = FloatArray(3)
            for (y in 0 until 200 step 7) for (x in 0 until 300 step 7) {
                val c = photo.getPixel(x, y)
                val r = Color.red(c) / 255f; val g = Color.green(c) / 255f; val b = Color.blue(c) / 255f
                SmartAuto.retouch(weights, grid, r, g, b, (x + 0.5f) / 300, (y + 0.5f) / 200, target, 0)
                val lin = floatArrayOf(EditColor.toLinear(r), EditColor.toLinear(g), EditColor.toLinear(b))
                val p0 = EditColor.pixel(plain, lin[0], lin[1], lin[2])
                val p1 = EditColor.pixel(edited, lin[0], lin[1], lin[2])
                for (o in 0 until 3) {
                    before += (p0[o] - target[o]).let { it * it }
                    after += (p1[o] - target[o]).let { it * it }
                }
            }
            assertTrue("$sliders: error $after not well under $before", after < before * 0.5)
        }
    }

    @Test
    fun valuesAreWholePercentsInRange() {
        for (weights in listOf(randomWeights(1), randomWeights(2), uniformRetouch(1.4f))) {
            val sliders = SmartAuto.sliders(weights, colourful())
            for ((adjustment, value) in sliders) {
                assertTrue("$adjustment $value", value in -1f..1f)
                assertEquals("$adjustment $value", Math.round(value * 100f) / 100f, value, 0f)
                assertTrue("$adjustment $value is too small to show", value == 0f || abs(value) >= 0.03f)
            }
            assertEquals(SmartAuto.sliders(weights, colourful()), sliders)
        }
    }
}
