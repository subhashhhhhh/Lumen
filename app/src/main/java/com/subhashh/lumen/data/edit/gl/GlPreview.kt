package com.subhashh.lumen.data.edit.gl

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGLSurface
import android.util.Log
import android.view.Surface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Draws the editor's preview on the GPU into a TextureView's surface. [show] takes the latest
 * frame from any thread; only the newest one is drawn, so a fast drag never queues up old frames.
 * If the GPU path can't start, [failed] turns true and the editor draws on the CPU instead.
 */
class GlPreview(private val picture: Bitmap) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var gl: GlThread? = null
    private var program: EditProgram? = null
    private var texture: EditProgram.Texture? = null
    private var window: EGLSurface? = null
    private var surface: Surface? = null
    private var width = 0
    private var height = 0
    private val latest = AtomicReference<EditProgram.Frame?>(null)
    private val queued = AtomicBoolean(false)
    @Volatile private var released = false

    private val _failed = MutableStateFlow(false)
    val failed: StateFlow<Boolean> = _failed

    init {
        scope.launch {
            try {
                val thread = GlThread.open("LumenEditPreview")
                if (released) {
                    thread.close()
                    return@launch
                }
                thread.run {
                    program = EditProgram()
                    texture = program!!.upload(picture)
                }
                gl = thread
                drawSoon()
            } catch (e: Throwable) {
                Log.w(Tag, "GPU preview unavailable; drawing on the CPU", e)
                _failed.value = true
            }
        }
    }

    /** The TextureView's surface is ready ([width]×[height] pixels), or changed size. */
    fun attach(texture: SurfaceTexture, width: Int, height: Int) {
        post {
            detachNow()
            val surface = Surface(texture)
            this.surface = surface
            this.width = width
            this.height = height
            window = it.windowSurface(surface)
        }
        drawSoon()
    }

    fun resize(width: Int, height: Int) {
        post {
            this.width = width
            this.height = height
        }
        drawSoon()
    }

    /**
     * The surface is going away; nothing is drawn until [attach] again. [texture] is released
     * here, after the GL surface drawing into it (the TextureView must not release it itself).
     */
    fun detach(texture: SurfaceTexture) = post {
        detachNow()
        texture.release()
    }

    /** The photo's model masks for Subject, Background and Sky masks (null: none yet). */
    fun setAiMasks(masks: com.subhashh.lumen.data.edit.AiMasks?) {
        post { program?.setAiMasks(masks) }
        drawSoon()
    }

    /**
     * Draws [replacement] instead of the picture it was made with (the same size: the picture with
     * redactions covered); null goes back to the original picture.
     */
    fun setPicture(replacement: Bitmap?) {
        val next = replacement ?: picture
        post {
            val program = program ?: return@post
            texture?.release()
            texture = program.upload(next)
        }
        drawSoon()
    }

    /** Shows [frame] (target pixels are the surface's). */
    fun show(frame: EditProgram.Frame) {
        latest.set(frame)
        drawSoon()
    }

    private fun drawSoon() {
        val thread = gl ?: return
        if (!queued.compareAndSet(false, true)) return
        thread.post {
            queued.set(false)
            val frame = latest.get() ?: return@post
            val target = window ?: return@post
            val source = texture ?: return@post
            runCatching {
                thread.drawInto(target) { program!!.draw(source, frame, width, height, flipY = true) }
            }.onFailure {
                Log.w(Tag, "GPU preview failed; drawing on the CPU", it)
                _failed.value = true
            }
        }
    }

    private fun post(block: (GlThread) -> Unit) {
        val thread = gl
        if (thread == null) {
            // Not started yet: try again once it is.
            scope.launch {
                while (gl == null && !_failed.value && !released) kotlinx.coroutines.delay(16)
                val started = gl ?: return@launch
                started.post { block(started) }
                // After the block, in the same queue: draw with what it set up.
                drawSoon()
            }
            return
        }
        thread.post { block(thread) }
    }

    private fun detachNow() {
        val thread = gl ?: return
        window?.let(thread::destroySurface)
        window = null
        surface?.release()
        surface = null
    }

    /** Frees the GPU resources and the thread. */
    fun release() {
        released = true
        scope.cancel()
        val thread = gl ?: return
        thread.post {
            detachNow()
            texture?.release()
            program?.release()
        }
        thread.close()
    }

    private companion object {
        const val Tag = "GlPreview"
    }
}
