package com.subhashh.lumen.data.edit.gl

import android.graphics.Bitmap
import android.opengl.GLES30
import com.subhashh.lumen.data.edit.Adjustment
import com.subhashh.lumen.data.edit.AiMasks
import com.subhashh.lumen.data.edit.EditColor
import com.subhashh.lumen.data.edit.MaskUniforms
import com.subhashh.lumen.data.edit.PhotoEdit
import com.subhashh.lumen.data.edit.ToneCurve
import java.nio.ShortBuffer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * The editor's one GPU pass: a picture drawn into a box with an edit's geometry, colours and
 * vignette. Made and used on a [GlThread] only.
 *
 * Pictures are uploaded as sRGB textures, so sampling and filtering happen in linear light. The
 * per-pixel steps are [EditColor]'s, constant for constant; the local ones (clarity, texture,
 * sharpening, noise reduction) blur through the texture's mipmaps, and grain is made per pixel
 * of the whole picture, so tiles of an export join without seams.
 */
class EditProgram {
    private val program = link(Vertex, Fragment)
    private val quad: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }
    private val position = GLES30.glGetAttribLocation(program, "aPos")
    private val uSource = uniform("uSource")
    private val uSourceSize = uniform("uSourceSize")
    private val uTargetToSource = uniform("uTargetToSource")
    private val uFlipHeight = uniform("uFlipHeight")
    private val uBox = uniform("uBox")
    private val uColor = uniform("uColor")
    private val uColorOffset = uniform("uColorOffset")
    private val uUseColor = uniform("uUseColor")
    private val uVignette = uniform("uVignette")
    private val uCorner = uniform("uCorner")
    private val uGain = uniform("uGain")
    private val uTone1 = uniform("uTone1")
    private val uTone2 = uniform("uTone2")
    private val uUseTone = uniform("uUseTone")
    private val uVibSat = uniform("uVibSat")
    private val uMixer = uniform("uMixer")
    private val uUseMixer = uniform("uUseMixer")
    private val uCurves = uniform("uCurves")
    private val uUseCurves = uniform("uUseCurves")
    private val uDetail = uniform("uDetail")
    private val uImageDiag = uniform("uImageDiag")
    private val uTexOrigin = uniform("uTexOrigin")
    private val uGrain = uniform("uGrain")
    private var curveTexture = 0
    private var curveTables: Array<FloatArray>? = null
    private val uLook = uniform("uLook")
    private val uLookStrength = uniform("uLookStrength")
    private var lookTexture = 0
    private var lookTable: FloatArray? = null
    private val uSourceToPhoto = uniform("uSourceToPhoto")
    private val uPhotoShape = uniform("uPhotoShape")
    private val uMaskCount = uniform("uMaskCount")
    private val uMaskKind = uniform("uMaskKind")
    private val uMaskGeom = uniform("uMaskGeom")
    private val uMaskStops = uniform("uMaskStops")
    private val uMaskTone1 = uniform("uMaskTone1")
    private val uMaskTone2 = uniform("uMaskTone2")
    private val uMaskDetail = uniform("uMaskDetail")
    private val uAiMasks = uniform("uAiMasks")
    private val uShowMask = uniform("uShowMask")
    private var aiTexture = 0

    /** A picture in GPU memory. [release] it when done. */
    class Texture(val id: Int, val width: Int, val height: Int) {
        fun release() = GLES30.glDeleteTextures(1, intArrayOf(id), 0)
    }

    /** What to draw: a [source] picture through [targetToSource] into the [box] of the target. */
    class Frame(
        /** Target pixel (from the top left) to source pixel. */
        val targetToSource: Affine,
        /** Left, top, width and height of the picture in the target; outside it stays transparent. */
        val box: FloatArray,
        val colors: EditColor.Params,
        /** 0 to 1. */
        val vignette: Float,
        /** Clarity, texture, sharpening and noise reduction. */
        val detail: FloatArray,
        /** Grain amount and size, 0 to 1. */
        val grain: FloatArray,
        /** The whole picture's diagonal, in the source texture's pixels (sets the local effects' reach). */
        val imageDiag: Float,
        /** Where the source texture starts in the whole picture, in its pixels (tiles of an export). */
        val texOrigin: FloatArray = floatArrayOf(0f, 0f),
        /** The picture's corner radius in target pixels (Fit's rounded corners); 0 for square. */
        val corner: Float = 0f,
        /** Source texture pixel to the upright photo's fractions (0 to 1), where masks are placed. */
        val sourceToPhoto: Affine = Affine.Identity,
        /** The upright photo's width and height over its longer side. */
        val photoShape: FloatArray = floatArrayOf(1f, 1f),
        val masks: MaskUniforms = MaskUniforms.None,
        /** This mask (an index into [masks]) is shown tinted red; -1 for none. */
        val showMask: Int = -1,
    ) {
        companion object {
            /** [edit]'s frame; [finished] adds the vignette (the crop view shows more than the picture). */
            fun of(
                edit: PhotoEdit, colors: EditColor.Params, targetToSource: Affine, box: FloatArray, imageDiag: Float, finished: Boolean,
                texOrigin: FloatArray = floatArrayOf(0f, 0f),
                sourceToPhoto: Affine = Affine.Identity,
                photoShape: FloatArray = floatArrayOf(1f, 1f),
                masks: MaskUniforms = MaskUniforms.of(edit.masks),
                showMask: Int = -1,
            ) = Frame(
                targetToSource = targetToSource,
                box = box,
                colors = colors,
                vignette = if (finished) edit.level(Adjustment.Vignette) else 0f,
                detail = floatArrayOf(
                    edit.level(Adjustment.Clarity), edit.level(Adjustment.Texture),
                    edit.level(Adjustment.Sharpen), edit.level(Adjustment.NoiseReduction),
                ),
                grain = floatArrayOf(edit.level(Adjustment.Grain), edit.level(Adjustment.GrainSize)),
                imageDiag = imageDiag,
                texOrigin = texOrigin,
                corner = if (finished) edit.padding?.cornerRadius(box[2], box[3]) ?: 0f else 0f,
                sourceToPhoto = sourceToPhoto,
                photoShape = photoShape,
                masks = masks,
                showMask = showMask,
            )

            /** How far the local effects reach, as a share of the picture's diagonal: tiles need this much margin. */
            fun reach(edit: PhotoEdit): Float {
                // A mask's Detail sliders reach as far as the whole photo's.
                fun moved(adjustment: Adjustment) = edit.level(adjustment) != 0f || edit.masks.any { it.level(adjustment) != 0f }
                return when {
                    moved(Adjustment.Clarity) -> ClarityReach * 3f
                    moved(Adjustment.NoiseReduction) || moved(Adjustment.Texture) -> ChromaReach * 3f
                    moved(Adjustment.Sharpen) -> SharpenReach * 3f
                    else -> 0f
                }
            }

            /** In pixels: sharpening's blur is at least this wide on small pictures. */
            fun minReach(edit: PhotoEdit): Int =
                if (edit.level(Adjustment.Sharpen) != 0f || edit.masks.any { it.level(Adjustment.Sharpen) != 0f }) 4 else 0

            const val ClarityReach = 0.012f
            const val ChromaReach = 0.004f
            const val SharpenReach = 0.0006f
        }
    }

    /**
     * Uploads [bitmap] as a texture the shader reads in linear light: ARGB_8888 sRGB as an sRGB
     * texture (decoded on sampling), or a linear RGBA_F16 (a developed RAW) as half floats, values
     * above 1 kept. Mipmapped where the GPU can (half-float mipmaps need EXT_color_buffer_half_float).
     */
    fun upload(bitmap: Bitmap): Texture {
        val half = isLinearHalf(bitmap)
        require(half || bitmap.config == Bitmap.Config.ARGB_8888) { "Needs ARGB_8888 or linear RGBA_F16, got ${bitmap.config}" }
        val pixels = ByteBuffer.allocateDirect(bitmap.byteCount).order(ByteOrder.nativeOrder())
        bitmap.copyPixelsToBuffer(pixels)
        pixels.position(0)
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
        val bytesPerPixel = if (half) 8 else 4
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, bitmap.rowBytes / bytesPerPixel)
        if (half) {
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA16F, bitmap.width, bitmap.height, 0, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, pixels)
        } else {
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_SRGB8_ALPHA8, bitmap.width, bitmap.height, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels)
        }
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, 0)
        val mipmaps = !half || halfFloatMipmaps
        if (mipmaps) GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, if (mipmaps) GLES30.GL_LINEAR_MIPMAP_LINEAR else GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        checkGl("upload")
        return Texture(ids[0], bitmap.width, bitmap.height)
    }

    /**
     * Draws [frame] of [source] into whatever is bound, [width]×[height] pixels. [flipY]: the
     * target is a window surface, whose rows GL counts from the bottom.
     */
    fun draw(source: Texture, frame: Frame, width: Int, height: Int, flipY: Boolean) {
        GLES30.glViewport(0, 0, width, height)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        GLES30.glUseProgram(program)
        // The curve tables go on unit 1 first: uploading them binds a texture, which must not be
        // the photo's unit (it replaced the photo with the tables on the first frame).
        val tables = frame.colors.curves
        if (tables != null) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            bindCurves(tables)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, curveTexture)
            GLES30.glUniform1i(uCurves, 1)
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, source.id)
        GLES30.glUniform1i(uSource, 0)
        GLES30.glUniform2f(uSourceSize, source.width.toFloat(), source.height.toFloat())
        GLES30.glUniformMatrix3fv(uTargetToSource, 1, true, frame.targetToSource.toMat3(), 0)
        GLES30.glUniform1f(uFlipHeight, if (flipY) height.toFloat() else 0f)
        GLES30.glUniform4fv(uBox, 1, frame.box, 0)
        val colors = frame.colors
        GLES30.glUniform3f(uGain, colors.gain[0], colors.gain[1], colors.gain[2])
        GLES30.glUniform4f(uTone1, colors.highlights, colors.shadows, colors.whites, colors.blacks)
        GLES30.glUniform2f(uTone2, colors.contrast, colors.brilliance)
        GLES30.glUniform1f(uUseTone, if (colors.hasTone) 1f else 0f)
        GLES30.glUniform2f(uVibSat, colors.vibrance, colors.saturation)
        GLES30.glUniform3fv(uMixer, colors.mixer.size / 3, colors.mixer, 0)
        GLES30.glUniform1f(uUseMixer, if (colors.hasMixer) 1f else 0f)
        GLES30.glUniform4fv(uDetail, 1, frame.detail, 0)
        GLES30.glUniform1f(uImageDiag, frame.imageDiag)
        GLES30.glUniform2f(uTexOrigin, frame.texOrigin[0], frame.texOrigin[1])
        GLES30.glUniform2f(uGrain, frame.grain[0], frame.grain[1])
        GLES30.glUniform1f(uUseCurves, if (tables != null) 1f else 0f)
        val matrix = colors.matrix
        if (matrix != null) {
            val rows = FloatArray(16) { i -> matrix[(i / 4) * 5 + i % 4] }
            GLES30.glUniformMatrix4fv(uColor, 1, true, rows, 0)
            GLES30.glUniform4f(uColorOffset, matrix[4] / 255f, matrix[9] / 255f, matrix[14] / 255f, matrix[19] / 255f)
        }
        GLES30.glUniform1f(uUseColor, if (matrix != null) 1f else 0f)
        GLES30.glUniform1f(uVignette, frame.vignette)
        val masks = frame.masks
        GLES30.glUniformMatrix3fv(uSourceToPhoto, 1, true, frame.sourceToPhoto.toMat3(), 0)
        GLES30.glUniform2f(uPhotoShape, frame.photoShape[0], frame.photoShape[1])
        GLES30.glUniform1i(uMaskCount, masks.count)
        GLES30.glUniform1i(uShowMask, if (frame.showMask < masks.count) frame.showMask else -1)
        if (masks.count > 0) {
            // Model-based masks whose model mask isn't loaded cover nothing (kind 5), inverted or not.
            val kind = masks.kind.copyOf()
            for (i in 0 until masks.count) {
                val k = kind[4 * i]
                if ((k == 3f && !aiSubjects) || (k == 4f && !aiSky)) kind[4 * i] = 5f
            }
            GLES30.glUniform4fv(uMaskKind, MaskSlots, kind, 0)
            // A Subject or Background mask's picked subjects, as bits of geometry x (0: every subject).
            val geometry = masks.geometry.copyOf()
            for (i in 0 until masks.count) {
                if (kind[4 * i] == 3f) geometry[4 * i] = (ai?.bits(masks.picks.getOrNull(i).orEmpty()) ?: 0).toFloat()
            }
            GLES30.glUniform4fv(uMaskGeom, MaskSlots, geometry, 0)
            GLES30.glUniform3fv(uMaskStops, MaskSlots, masks.stops, 0)
            GLES30.glUniform4fv(uMaskTone1, MaskSlots, masks.tone1, 0)
            GLES30.glUniform4fv(uMaskTone2, MaskSlots, masks.tone2, 0)
            GLES30.glUniform4fv(uMaskDetail, MaskSlots, masks.detail, 0)
        }
        // The model masks on unit 3 (a missing one reads as nothing).
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, aiTexture)
        GLES30.glUniform1i(uAiMasks, 3)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glUniform1f(uCorner, frame.corner)
        // Always on its own unit: a 3D sampler left on the photo's unit makes every draw fail.
        GLES30.glUniform1i(uLook, 2)
        val look = colors.look
        GLES30.glUniform1f(uLookStrength, if (look != null) colors.lookStrength else 0f)
        if (look != null) {
            bindLook(look)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        }
        GLES30.glEnableVertexAttribArray(position)
        GLES30.glVertexAttribPointer(position, 2, GLES30.GL_FLOAT, false, 0, quad)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(position)
        checkGl("draw")
    }

    /**
     * Draws [frame] into an offscreen [width]×[height] target and returns it as a bitmap
     * (premultiplied ARGB_8888, rows from the top).
     */
    fun drawToBitmap(source: Texture, frame: Frame, width: Int, height: Int): Bitmap {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA8, width, height)
        val fbo = IntArray(1)
        GLES30.glGenFramebuffers(1, fbo, 0)
        try {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo[0])
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, ids[0], 0)
            check(GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE) { "Framebuffer incomplete" }
            draw(source, frame, width, height, flipY = false)
            val pixels = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
            GLES30.glPixelStorei(GLES30.GL_PACK_ALIGNMENT, 4)
            GLES30.glReadPixels(0, 0, width, height, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels)
            checkGl("read")
            pixels.position(0)
            return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(pixels) }
        } finally {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glDeleteFramebuffers(1, fbo, 0)
            GLES30.glDeleteTextures(1, ids, 0)
        }
    }

    /**
     * Uploads the curve tables as a 256×1 half-float texture (red, green, blue), unless already
     * there. Binds to the active texture unit: call with unit 1 active.
     */
    private fun bindCurves(tables: Array<FloatArray>) {
        if (curveTables === tables && curveTexture != 0) return
        if (curveTexture == 0) {
            val ids = IntArray(1)
            GLES30.glGenTextures(1, ids, 0)
            curveTexture = ids[0]
        }
        val halves = ShortBuffer.allocate(ToneCurve.Size * 4)
        for (k in 0 until ToneCurve.Size) {
            halves.put(android.util.Half.toHalf(tables[0][k]))
            halves.put(android.util.Half.toHalf(tables[1][k]))
            halves.put(android.util.Half.toHalf(tables[2][k]))
            halves.put(android.util.Half.toHalf(1f))
        }
        halves.position(0)
        val direct = ByteBuffer.allocateDirect(ToneCurve.Size * 8).order(ByteOrder.nativeOrder())
        direct.asShortBuffer().put(halves)
        direct.position(0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, curveTexture)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA16F, ToneCurve.Size, 1, 0, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, direct)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        curveTables = tables
        checkGl("curves")
    }

    /**
     * The photo's model masks ([AiMasks]: subjects in red, sky in green), kept until replaced;
     * null clears them. Read by Subject, Background and Sky masks.
     */
    private var aiSubjects = false
    private var aiSky = false
    private var ai: AiMasks? = null

    fun setAiMasks(masks: AiMasks?) {
        ai = masks
        aiSubjects = masks?.subjects != null
        aiSky = masks?.skies != null
        if (masks == null) {
            if (aiTexture != 0) GLES30.glDeleteTextures(1, intArrayOf(aiTexture), 0)
            aiTexture = 0
            return
        }
        if (aiTexture == 0) aiTexture = IntArray(1).also { GLES30.glGenTextures(1, it, 0) }[0]
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, aiTexture)
        val bytes = masks.rgba()
        val buffer = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).put(bytes)
        buffer.position(0)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, masks.side, masks.side, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buffer)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        checkGl("masks")
    }

    /** Whether this GPU can make mipmaps of half-float textures. */
    private val halfFloatMipmaps: Boolean by lazy {
        val extensions = GLES30.glGetString(GLES30.GL_EXTENSIONS).orEmpty()
        "GL_EXT_color_buffer_half_float" in extensions || "GL_EXT_color_buffer_float" in extensions
    }

    fun release() {
        GLES30.glDeleteProgram(program)
        if (curveTexture != 0) GLES30.glDeleteTextures(1, intArrayOf(curveTexture), 0)
        if (lookTexture != 0) GLES30.glDeleteTextures(1, intArrayOf(lookTexture), 0)
        if (aiTexture != 0) GLES30.glDeleteTextures(1, intArrayOf(aiTexture), 0)
    }

    /** The filter's table as a half-float 3D texture on unit 2, uploaded once per filter. */
    private fun bindLook(table: FloatArray) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        if (lookTexture == 0) lookTexture = IntArray(1).also { GLES30.glGenTextures(1, it, 0) }[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lookTexture)
        if (lookTable === table) return
        val n = com.subhashh.lumen.data.edit.Looks.Size
        val buffer = ByteBuffer.allocateDirect(n * n * n * 4 * 2).order(ByteOrder.nativeOrder())
        for (k in 0 until n * n * n) {
            buffer.putShort(android.util.Half.toHalf(table[k * 3]))
            buffer.putShort(android.util.Half.toHalf(table[k * 3 + 1]))
            buffer.putShort(android.util.Half.toHalf(table[k * 3 + 2]))
            buffer.putShort(android.util.Half.toHalf(1f))
        }
        buffer.position(0)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        GLES30.glTexImage3D(GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGBA16F, n, n, n, 0, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, buffer)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE)
        lookTable = table
        checkGl("look")
    }

    private fun uniform(name: String) = GLES30.glGetUniformLocation(program, name)

    companion object {
        private const val MaskSlots = com.subhashh.lumen.data.edit.EditMask.Max

        /** A developed RAW: half floats in linear light. */
        fun isLinearHalf(bitmap: Bitmap): Boolean =
            bitmap.config == Bitmap.Config.RGBA_F16 &&
                bitmap.colorSpace.let { it == android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.LINEAR_EXTENDED_SRGB) || it == android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.LINEAR_SRGB) }

        /** The largest texture side this GPU takes. GL thread only. */
        fun maxTextureSize(): Int = IntArray(1).also { GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, it, 0) }[0]

        private fun checkGl(step: String) {
            val error = GLES30.glGetError()
            check(error == GLES30.GL_NO_ERROR) { "GL error 0x${Integer.toHexString(error)} at $step" }
        }

        private fun compile(type: Int, source: String): Int {
            val shader = GLES30.glCreateShader(type)
            GLES30.glShaderSource(shader, source)
            GLES30.glCompileShader(shader)
            val ok = IntArray(1)
            GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) {
                val log = GLES30.glGetShaderInfoLog(shader)
                GLES30.glDeleteShader(shader)
                error("Shader didn't compile: $log")
            }
            return shader
        }

        private fun link(vertex: String, fragment: String): Int {
            val v = compile(GLES30.GL_VERTEX_SHADER, vertex)
            val f = compile(GLES30.GL_FRAGMENT_SHADER, fragment)
            val program = GLES30.glCreateProgram()
            GLES30.glAttachShader(program, v)
            GLES30.glAttachShader(program, f)
            GLES30.glLinkProgram(program)
            GLES30.glDeleteShader(v)
            GLES30.glDeleteShader(f)
            val ok = IntArray(1)
            GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, ok, 0)
            if (ok[0] == 0) {
                val log = GLES30.glGetProgramInfoLog(program)
                GLES30.glDeleteProgram(program)
                error("Shader didn't link: $log")
            }
            return program
        }

        private const val Vertex = """#version 300 es
in vec2 aPos;
void main() { gl_Position = vec4(aPos, 0.0, 1.0); }
"""

        private const val Fragment = """#version 300 es
precision highp float;
uniform sampler2D uSource;      // sRGB texture: samples come out in linear light
uniform vec2 uSourceSize;       // in pixels
uniform mat3 uTargetToSource;   // target pixel (from the top left) to source pixel
uniform float uFlipHeight;      // above 0: a window surface this tall, rows counted from the bottom
uniform vec4 uBox;              // the picture in the target: left, top, width, height
uniform vec3 uGain;             // white balance and exposure, linear
uniform vec4 uTone1;            // highlights, shadows, whites, blacks
uniform vec2 uTone2;            // contrast, brilliance
uniform float uUseTone;
uniform vec2 uVibSat;           // vibrance, saturation
uniform vec3 uMixer[8];         // per band: hue, saturation, luminance
uniform float uUseMixer;
uniform sampler2D uCurves;      // 256x1: red, green, blue tables
uniform float uUseCurves;
uniform mat4 uColor;            // the look's colour matrix on sRGB values, unpremultiplied
uniform vec4 uColorOffset;
uniform float uUseColor;
uniform float uVignette;
uniform float uCorner;          // the box's corner radius in target pixels; 0 = square
uniform vec4 uDetail;           // clarity, texture, sharpen, noise reduction
uniform float uImageDiag;       // the whole picture's diagonal, in source pixels
uniform vec2 uTexOrigin;        // the source texture's place in the whole picture
uniform vec2 uGrain;            // amount, size
uniform highp sampler3D uLook;  // the filter's colour table
uniform float uLookStrength;    // 0 = no filter
uniform mat3 uSourceToPhoto;    // source pixel to the upright photo's fractions
uniform vec2 uPhotoShape;       // the upright photo's sides over its longer side
uniform int uMaskCount;
uniform vec4 uMaskKind[8];      // kind (1 radial, 2 linear, 3 subjects, 4 sky, 5 nothing), inverted, feather, angle
uniform vec4 uMaskGeom[8];      // radial: centre, half-axes; linear: from, to
uniform vec3 uMaskStops[8];     // gain in stops
uniform vec4 uMaskTone1[8];     // highlights, shadows, whites, blacks
uniform vec4 uMaskTone2[8];     // contrast, brilliance, vibrance, saturation
uniform vec4 uMaskDetail[8];    // clarity, texture, sharpen, noise reduction
uniform sampler2D uAiMasks;     // model masks over the upright photo: subjects (r), sky (g)
uniform int uShowMask;          // this mask tinted red; -1 for none
out vec4 fragColor;

const vec3 Rec709 = vec3(0.2126, 0.7152, 0.0722);
const float BandHue[9] = float[9](0.0, 30.0, 60.0, 120.0, 180.0, 240.0, 270.0, 300.0, 360.0);

vec3 toSrgb(vec3 c) {
    vec3 high = 1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055;
    return mix(high, c * 12.92, vec3(lessThanEqual(c, vec3(0.0031308))));
}
float toSrgb1(float c) { return c <= 0.0031308 ? c * 12.92 : 1.055 * pow(c, 1.0 / 2.4) - 0.055; }
float toLinear1(float c) { return c <= 0.04045 ? c / 12.92 : pow((c + 0.055) / 1.055, 2.4); }
float lum(vec3 c) { return dot(c, Rec709); }

vec4 unpremultiplied(vec4 c) { return c.a > 0.0 ? vec4(c.rgb / c.a, c.a) : vec4(0.0); }

// The picture blurred over about [radius] source pixels: 9 taps on the mip level that size.
vec3 blurred(vec2 uv, float radius) {
    float lod = max(0.0, log2(max(radius, 1.0)));
    vec2 d = vec2(radius) / uSourceSize;
    vec3 sum = 4.0 * unpremultiplied(textureLod(uSource, uv, lod)).rgb;
    sum += 2.0 * unpremultiplied(textureLod(uSource, uv + vec2(d.x, 0.0), lod)).rgb;
    sum += 2.0 * unpremultiplied(textureLod(uSource, uv - vec2(d.x, 0.0), lod)).rgb;
    sum += 2.0 * unpremultiplied(textureLod(uSource, uv + vec2(0.0, d.y), lod)).rgb;
    sum += 2.0 * unpremultiplied(textureLod(uSource, uv - vec2(0.0, d.y), lod)).rgb;
    sum += unpremultiplied(textureLod(uSource, uv + d, lod)).rgb;
    sum += unpremultiplied(textureLod(uSource, uv - d, lod)).rgb;
    sum += unpremultiplied(textureLod(uSource, uv + vec2(d.x, -d.y), lod)).rgb;
    sum += unpremultiplied(textureLod(uSource, uv + vec2(-d.x, d.y), lod)).rgb;
    return sum / 16.0;
}

// How much of mask [i] covers [photo] (the upright photo's fractions). MaskUniforms.weight on the CPU.
float maskWeight(int i, vec2 photo) {
    vec4 k = uMaskKind[i];
    vec4 g = uMaskGeom[i];
    if (k.x > 4.5) return 0.0;  // a model mask that isn't loaded: nothing, inverted or not
    float w = 0.0;
    if (k.x < 1.5) {
        vec2 d = (photo - g.xy) * uPhotoShape;
        float s = sin(k.w);
        float c = cos(k.w);
        vec2 r = vec2(c * d.x + s * d.y, -s * d.x + c * d.y) / max(g.zw, vec2(1e-4));
        w = 1.0 - smoothstep(1.0 - k.z, 1.0 + 1e-3, length(r));
    } else if (k.x < 2.5) {
        vec2 a = g.xy * uPhotoShape;
        vec2 ab = g.zw * uPhotoShape - a;
        float t = dot(photo * uPhotoShape - a, ab) / max(dot(ab, ab), 1e-8);
        w = 1.0 - smoothstep(0.0, 1.0, t);
    } else if (k.x < 3.5) {
        w = textureLod(uAiMasks, photo, 0.0).r;
        // Exact as it is: an integer below 2^24 (no + 0.5, which rounds wrongly past 2^23).
        int bits = int(g.x);
        if (bits != 0) {
            // Only the picked subjects: each pixel's subject number (blue), read unblended.
            ivec2 size = textureSize(uAiMasks, 0);
            ivec2 t = clamp(ivec2(photo * vec2(size)), ivec2(0), size - 1);
            int label = int(texelFetch(uAiMasks, t, 0).b * 255.0 + 0.5);
            if (label == 0 || ((bits >> (label - 1)) & 1) == 0) w = 0.0;
        }
    } else {
        w = textureLod(uAiMasks, photo, 0.0).g;
    }
    return k.y > 0.5 ? 1.0 - w : w;
}

float tone(float x, vec4 tone1, vec2 tone2) {
    float shadows = tone1.y + 0.5 * tone2.y;
    float highlights = tone1.x - 0.35 * tone2.y;
    float shadowWeight = 1.0 - smoothstep(0.0, 0.6, x);
    float highlightWeight = smoothstep(0.4, 1.0, x);
    x += shadows * 0.3 * shadowWeight * (shadows > 0.0 ? 1.0 - x : x);
    x += highlights * 0.3 * highlightWeight * (highlights > 0.0 ? 1.0 - x : x);
    x += tone1.z * 0.12 * x * x * x;
    float dark = 1.0 - x;
    x += tone1.w * 0.12 * dark * dark * dark;
    x = clamp(x, 0.0, 1.0);
    x = tone2.x >= 0.0 ? mix(x, x * x * (3.0 - 2.0 * x), tone2.x * 0.7)
                      : mix(x, 0.5 + (x - 0.5) * 0.55, -tone2.x * 0.8);
    return clamp(x, 0.0, 1.0);
}

vec3 toHsv(vec3 c) {
    float mx = max(c.r, max(c.g, c.b));
    float mn = min(c.r, min(c.g, c.b));
    float d = mx - mn;
    float h = 0.0;
    if (d > 0.0) {
        if (mx == c.r) h = 60.0 * mod((c.g - c.b) / d, 6.0);
        else if (mx == c.g) h = 60.0 * ((c.b - c.r) / d + 2.0);
        else h = 60.0 * ((c.r - c.g) / d + 4.0);
    }
    return vec3(h, mx == 0.0 ? 0.0 : d / mx, mx);
}

vec3 fromHsv(vec3 hsv) {
    float c = hsv.z * hsv.y;
    float x = c * (1.0 - abs(mod(hsv.x / 60.0, 2.0) - 1.0));
    float m = hsv.z - c;
    int sector = int(clamp(floor(hsv.x / 60.0), 0.0, 5.0));
    vec3 rgb = sector == 0 ? vec3(c, x, 0.0) : sector == 1 ? vec3(x, c, 0.0) : sector == 2 ? vec3(0.0, c, x)
             : sector == 3 ? vec3(0.0, x, c) : sector == 4 ? vec3(x, 0.0, c) : vec3(c, 0.0, x);
    return rgb + m;
}

float hash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
float valueNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x), mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0)), f.x), f.y);
}

void main() {
    vec2 p = gl_FragCoord.xy;
    if (uFlipHeight > 0.0) p.y = uFlipHeight - p.y;
    if (p.x < uBox.x || p.y < uBox.y || p.x > uBox.x + uBox.z || p.y > uBox.y + uBox.w) {
        fragColor = vec4(0.0);
        return;
    }
    // Rounded corners (Fit): coverage from the distance to the rounded box, smooth over a pixel.
    float cover = 1.0;
    if (uCorner > 0.0) {
        vec2 halfBox = uBox.zw * 0.5;
        vec2 q = abs(p - (uBox.xy + halfBox)) - (halfBox - vec2(uCorner));
        float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - uCorner;
        cover = clamp(0.5 - d, 0.0, 1.0);
        if (cover <= 0.0) {
            fragColor = vec4(0.0);
            return;
        }
    }
    vec2 src = (uTargetToSource * vec3(p, 1.0)).xy;
    vec2 uv = src / uSourceSize;
    if (any(lessThan(uv, vec2(0.0))) || any(greaterThan(uv, vec2(1.0)))) {
        fragColor = vec4(0.0);
        return;
    }
    vec4 c4 = unpremultiplied(texture(uSource, uv));
    vec3 c = c4.rgb;
    float a = c4.a;

    // The sliders here: the whole photo's, plus each mask's as much as it covers this pixel.
    vec3 gain = uGain;
    vec4 tone1 = uTone1;
    vec4 tone2 = vec4(uTone2, uVibSat);
    vec4 detail = uDetail;
    vec2 photo = (uSourceToPhoto * vec3(src, 1.0)).xy;
    for (int i = 0; i < uMaskCount; i++) {
        float w = maskWeight(i, photo);
        if (w <= 0.0) continue;
        gain *= exp2(uMaskStops[i] * w);
        tone1 += uMaskTone1[i] * w;
        tone2 += uMaskTone2[i] * w;
        detail += uMaskDetail[i] * w;
    }
    tone1 = clamp(tone1, -2.0, 2.0);
    tone2 = clamp(tone2, -2.0, 2.0);

    // Local contrast and noise, on linear luminance against blurred versions of the picture.
    if (any(notEqual(detail, vec4(0.0)))) {
        float l = lum(c) + 1e-4;
        float target = l;
        if (detail.x != 0.0) {
            float b = lum(blurred(uv, 0.012 * uImageDiag)) + 1e-4;
            float x = toSrgb1(min(l, 1.0));
            float mid = 1.0 - pow(abs(x * 2.0 - 1.0), 2.0);
            target *= pow(l / b, detail.x * 0.6 * mid);
        }
        if (detail.y != 0.0) {
            float b = lum(blurred(uv, 0.003 * uImageDiag)) + 1e-4;
            target *= pow(l / b, detail.y * 0.5);
        }
        if (detail.z != 0.0) {
            float b = lum(blurred(uv, max(1.0, 0.0006 * uImageDiag))) + 1e-4;
            target *= pow(l / b, detail.z * 0.8);
        }
        if (detail.w != 0.0) {
            float b = lum(blurred(uv, max(1.5, 0.001 * uImageDiag))) + 1e-4;
            float flatness = exp(-abs(log(l / b)) * 8.0);
            target = mix(target, target * b / l, detail.w * 0.8 * flatness);
            vec3 cb = blurred(uv, 0.004 * uImageDiag);
            c = mix(c, cb / (lum(cb) + 1e-4) * l, detail.w);
        }
        c *= target / l;
    }

    c *= gain;
    if (uUseTone > 0.5 || any(notEqual(tone1, vec4(0.0))) || any(notEqual(tone2.xy, vec2(0.0)))) {
        float l = lum(c);
        float t = toLinear1(tone(toSrgb1(max(l, 0.0)), tone1, tone2.xy));
        c = l > 1e-5 ? c * (t / l) : vec3(t);
    }
    vec3 s = toSrgb(clamp(c, 0.0, 1.0));

    if (uUseCurves > 0.5) {
        s.r = texture(uCurves, vec2((s.r * 255.0 + 0.5) / 256.0, 0.5)).r;
        s.g = texture(uCurves, vec2((s.g * 255.0 + 0.5) / 256.0, 0.5)).g;
        s.b = texture(uCurves, vec2((s.b * 255.0 + 0.5) / 256.0, 0.5)).b;
    }

    if (tone2.z != 0.0 || tone2.w != 0.0) {
        float l = lum(s);
        float chroma = max(s.r, max(s.g, s.b)) - min(s.r, min(s.g, s.b));
        float amount = (1.0 + tone2.w) * (1.0 + tone2.z * (1.0 - chroma));
        s = clamp(vec3(l) + (s - vec3(l)) * amount, 0.0, 1.0);
    }

    if (uUseMixer > 0.5) {
        vec3 hsv = toHsv(s);
        float h = mod(hsv.x, 360.0);
        vec3 shift = vec3(0.0);
        for (int i = 0; i < 8; i++) {
            if (h >= BandHue[i] && h < BandHue[i + 1]) {
                float t = (h - BandHue[i]) / (BandHue[i + 1] - BandHue[i]);
                shift = uMixer[i] * (1.0 - t) + uMixer[(i + 1) % 8] * t;
            }
        }
        hsv.x = mod(hsv.x + shift.x * 30.0, 360.0);
        hsv.y = clamp(hsv.y * (1.0 + shift.y), 0.0, 1.0);
        hsv.z = clamp(hsv.z * (1.0 + 0.5 * shift.z * hsv.y), 0.0, 1.0);
        s = fromHsv(hsv);
    }

    if (uUseColor > 0.5) {
        vec4 m = clamp(uColor * vec4(s, a) + uColorOffset, 0.0, 1.0);
        s = m.rgb;
        a = m.a;
    }
    s = clamp(s, 0.0, 1.0);

    if (uLookStrength > 0.0) {
        // Entry centres: 0 and 1 land on the table's first and last entries.
        vec3 at = s * (32.0 / 33.0) + 0.5 / 33.0;
        s = mix(s, texture(uLook, at).rgb, uLookStrength);
    }

    if (uVignette > 0.0) {
        vec2 centre = uBox.xy + uBox.zw * 0.5;
        float radius = length(uBox.zw) * 0.5;
        float t = clamp((length(p - centre) / radius - 0.45) / 0.55, 0.0, 1.0);
        s = mix(s, vec3(0.0), t * uVignette * (215.0 / 255.0));
    }

    // Film grain, fixed to the picture (not the screen), strongest in the mid tones.
    if (uGrain.x > 0.0) {
        float cell = max(1.0, uImageDiag / 2500.0 * (1.0 + 2.0 * uGrain.y));
        float n = valueNoise((src + uTexOrigin) / cell) - 0.5;
        float mid = 1.0 - 0.5 * pow(abs(lum(s) * 2.0 - 1.0), 2.0);
        s = clamp(s + n * uGrain.x * 0.2 * mid, 0.0, 1.0);
    }
    // The mask being placed, tinted red over the photo.
    if (uShowMask >= 0) s = mix(s, vec3(1.0, 0.18, 0.22), 0.55 * maskWeight(uShowMask, photo));
    a *= cover;
    fragColor = vec4(s * a, a);
}
"""
    }
}
