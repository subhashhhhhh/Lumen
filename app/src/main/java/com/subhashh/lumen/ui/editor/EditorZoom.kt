package com.subhashh.lumen.ui.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size

/**
 * Zooming into the editor's photo. [zoom] is 1 when it fits; [pan] is how far the photo's centre
 * sits from the canvas's centre, in pixels.
 */
internal data class EditorZoom(val zoom: Float = 1f, val pan: Offset = Offset.Zero) {

    val isFitted: Boolean get() = zoom == 1f && pan == Offset.Zero

    /**
     * A pinch: zoomed by [zoomChange] about [focus] and moved by [panChange], for a photo that
     * fits as [fitted] in a canvas of [canvas]. The point under [focus] stays under it.
     */
    fun step(focus: Offset, zoomChange: Float, panChange: Offset, fitted: Size, canvas: Size): EditorZoom {
        val centre = Offset(canvas.width / 2f, canvas.height / 2f)
        val next = (zoom * zoomChange).coerceIn(1f, Max)
        val p = focus - centre - (focus - centre - pan) * (next / zoom) + panChange
        return EditorZoom(next, clamp(p, next, fitted, canvas))
    }

    /** A double tap at [at]: in to [DoubleTap] around it, or back out to fit. */
    fun doubleTap(at: Offset, fitted: Size, canvas: Size): EditorZoom {
        if (zoom > 1f) return EditorZoom()
        val centre = Offset(canvas.width / 2f, canvas.height / 2f)
        val p = at - centre - (at - centre) * DoubleTap
        return EditorZoom(DoubleTap, clamp(p, DoubleTap, fitted, canvas))
    }

    companion object {
        const val Max = 6f
        const val DoubleTap = 2.5f

        /** [pan] kept so the zoomed photo never leaves a gap it could fill: edges stop at the canvas's. */
        fun clamp(pan: Offset, zoom: Float, fitted: Size, canvas: Size): Offset {
            val limitX = maxOf(0f, (fitted.width * zoom - canvas.width) / 2f)
            val limitY = maxOf(0f, (fitted.height * zoom - canvas.height) / 2f)
            return Offset(pan.x.coerceIn(-limitX, limitX), pan.y.coerceIn(-limitY, limitY))
        }
    }
}
