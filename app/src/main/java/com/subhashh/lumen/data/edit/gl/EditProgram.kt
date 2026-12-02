package com.subhashh.lumen.data.edit.gl

import android.graphics.Bitmap
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * The editor's one GPU pass: a picture drawn into a box with an edit's geometry, colours and
 * vignette. Made and used on a [GlThread] only.
 *
 * Pictures are uploaded as sRGB textures, so sampling and filtering happen in linear light (the
 * shader gets linear values); colours are then encoded back to sRGB, where the colour matrix
 * works, as in the CPU renderer. Later tools work on the linear values directly.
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
        /** The edit's 4×5 colour matrix (Android's layout, 0–255 offsets), or null. */
        val colorMatrix: FloatArray?,
        /** 0 to 1. */
        val vignette: Float,
    )

    /** Uploads [bitmap] (ARGB_8888, sRGB) as a mipmapped sRGB texture. */
    fun upload(bitmap: Bitmap): Texture {
        require(bitmap.config == Bitmap.Config.ARGB_8888) { "Needs ARGB_8888, got ${bitmap.config}" }
        val pixels = ByteBuffer.allocateDirect(bitmap.byteCount).order(ByteOrder.nativeOrder())
        bitmap.copyPixelsToBuffer(pixels)
        pixels.position(0)
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, bitmap.rowBytes / 4)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_SRGB8_ALPHA8, bitmap.width, bitmap.height, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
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
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, source.id)
        GLES30.glUniform1i(uSource, 0)
        GLES30.glUniform2f(uSourceSize, source.width.toFloat(), source.height.toFloat())
        GLES30.glUniformMatrix3fv(uTargetToSource, 1, true, frame.targetToSource.toMat3(), 0)
        GLES30.glUniform1f(uFlipHeight, if (flipY) height.toFloat() else 0f)
        GLES30.glUniform4fv(uBox, 1, frame.box, 0)
        val matrix = frame.colorMatrix
        if (matrix != null) {
            val rows = FloatArray(16) { i -> matrix[(i / 4) * 5 + i % 4] }
            GLES30.glUniformMatrix4fv(uColor, 1, true, rows, 0)
            GLES30.glUniform4f(uColorOffset, matrix[4] / 255f, matrix[9] / 255f, matrix[14] / 255f, matrix[19] / 255f)
        }
        GLES30.glUniform1f(uUseColor, if (matrix != null) 1f else 0f)
        GLES30.glUniform1f(uVignette, frame.vignette)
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

    fun release() = GLES30.glDeleteProgram(program)

    private fun uniform(name: String) = GLES30.glGetUniformLocation(program, name)

    companion object {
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
uniform mat4 uColor;            // colour matrix on sRGB values, unpremultiplied
uniform vec4 uColorOffset;
uniform float uUseColor;
uniform float uVignette;
out vec4 fragColor;

vec3 toSrgb(vec3 c) {
    vec3 high = 1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055;
    return mix(high, c * 12.92, vec3(lessThanEqual(c, vec3(0.0031308))));
}

void main() {
    vec2 p = gl_FragCoord.xy;
    if (uFlipHeight > 0.0) p.y = uFlipHeight - p.y;
    if (p.x < uBox.x || p.y < uBox.y || p.x > uBox.x + uBox.z || p.y > uBox.y + uBox.w) {
        fragColor = vec4(0.0);
        return;
    }
    vec3 s = uTargetToSource * vec3(p, 1.0);
    vec2 uv = s.xy / uSourceSize;
    if (any(lessThan(uv, vec2(0.0))) || any(greaterThan(uv, vec2(1.0)))) {
        fragColor = vec4(0.0);
        return;
    }
    vec4 c = texture(uSource, uv);
    float a = c.a;
    vec3 rgb = a > 0.0 ? toSrgb(clamp(c.rgb / a, 0.0, 1.0)) : vec3(0.0);
    if (uUseColor > 0.5) {
        vec4 m = clamp(uColor * vec4(rgb, a) + uColorOffset, 0.0, 1.0);
        rgb = m.rgb;
        a = m.a;
    }
    if (uVignette > 0.0) {
        vec2 centre = uBox.xy + uBox.zw * 0.5;
        float radius = length(uBox.zw) * 0.5;
        float t = clamp((length(p - centre) / radius - 0.45) / 0.55, 0.0, 1.0);
        rgb = mix(rgb, vec3(0.0), t * uVignette * (215.0 / 255.0));
    }
    fragColor = vec4(rgb * a, a);
}
"""
    }
}
