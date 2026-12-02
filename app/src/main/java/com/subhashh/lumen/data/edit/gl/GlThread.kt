package com.subhashh.lumen.data.edit.gl

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * An OpenGL ES 3.0 context on a thread of its own. Everything GL happens through [run] or [post],
 * on that thread. Offscreen work draws into framebuffers with a 1×1 pbuffer current; a window
 * surface (the editor's preview) is made current only while drawing into it.
 */
class GlThread private constructor(name: String) : AutoCloseable {
    private val thread = HandlerThread(name).apply { start() }
    private val handler = Handler(thread.looper)
    private val dispatcher = handler.asCoroutineDispatcher()

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var config: EGLConfig? = null
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var pbuffer: EGLSurface = EGL14.EGL_NO_SURFACE

    /** Runs [block] on the GL thread with the context current. */
    suspend fun <T> run(block: () -> T): T = withContext(dispatcher) { block() }

    /** Queues [block] on the GL thread. */
    fun post(block: () -> Unit) {
        handler.post(block)
    }

    private fun start() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(display != EGL14.EGL_NO_DISPLAY) { "No EGL display" }
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "EGL didn't start" }
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val attributes = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EglOpenGlEs3Bit,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT or EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_NONE,
        )
        check(EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0) && count[0] > 0) { "No OpenGL ES 3 config" }
        config = configs[0]
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "No OpenGL ES 3 context" }
        pbuffer = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        check(pbuffer != EGL14.EGL_NO_SURFACE) { "No pbuffer" }
        makeOffscreenCurrent()
    }

    /** Makes the offscreen pbuffer current (for drawing into framebuffers). GL thread only. */
    fun makeOffscreenCurrent() {
        check(EGL14.eglMakeCurrent(display, pbuffer, pbuffer, context)) { "Couldn't make the context current" }
    }

    /** A window surface for [surface] (a TextureView's). GL thread only. */
    fun windowSurface(surface: Surface): EGLSurface {
        val window = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(window != EGL14.EGL_NO_SURFACE) { "Couldn't draw into the preview" }
        return window
    }

    /** Draws into [window] with [block], then shows it. GL thread only. */
    fun drawInto(window: EGLSurface, block: () -> Unit) {
        check(EGL14.eglMakeCurrent(display, window, window, context)) { "Couldn't make the preview current" }
        try {
            block()
            EGL14.eglSwapBuffers(display, window)
        } finally {
            makeOffscreenCurrent()
        }
    }

    fun destroySurface(window: EGLSurface) {
        EGL14.eglDestroySurface(display, window)
    }

    /** Ends the context and the thread once queued work is done. */
    override fun close() {
        handler.post {
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (pbuffer != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, pbuffer)
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                EGL14.eglReleaseThread()
                // No eglTerminate: the display is shared with Android's own UI renderer.
            }
            thread.quitSafely()
        }
    }

    companion object {
        /** EGL_OPENGL_ES3_BIT_KHR: EGL14 has only the ES 2 bit. */
        private const val EglOpenGlEs3Bit = 0x40

        /** Starts a GL thread; throws (with the thread ended) if this phone has no OpenGL ES 3. */
        suspend fun open(name: String): GlThread {
            val gl = GlThread(name)
            try {
                gl.run { gl.start() }
            } catch (e: Throwable) {
                gl.close()
                throw e
            }
            return gl
        }
    }
}
