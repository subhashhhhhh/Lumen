package com.subhashh.lumen.ui.viewer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import coil3.request.ImageRequest
import com.subhashh.lumen.data.MediaItem
import com.subhashh.lumen.ui.images.versioned
import com.subhashh.lumen.ui.images.version
import coil3.SingletonImageLoader
import com.subhashh.lumen.ui.images.bestPlaceholderKey
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState

@Composable
fun PhotoPage(
    item: MediaItem,
    isCurrent: Boolean,
    onZoomedChange: (Boolean) -> Unit,
    onTap: () -> Unit,
    /** Live Text for this page, when it's the one on screen. */
    liveText: LiveTextState? = null,
    /**
     * Touch and hold away from text (Cutout): the press as fractions of the photo's width and
     * height, the press on screen, and where the photo sits on screen.
     */
    onLongPress: ((fraction: Offset, at: Offset, bounds: Rect) -> Unit)? = null,
    /** The outline of the people in it, run over once as it settles ([OutlineSweep]). */
    outline: List<FloatArray>? = null,
    /** This page's zoom, while it's the one on screen: for a keyboard's + / - / 0. */
    onZoomState: (me.saket.telephoto.zoomable.ZoomableState) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val state = rememberZoomableImageState(
        rememberZoomableState(zoomSpec = ZoomSpec(maxZoomFactor = 8f)),
    )
    LaunchedEffect(isCurrent, state) { if (isCurrent) onZoomState(state.zoomableState) }

    // Only the visible page decides whether the pager and swipe-to-dismiss are locked.
    LaunchedEffect(isCurrent, state) {
        if (!isCurrent) return@LaunchedEffect
        snapshotFlow { (state.zoomableState.zoomFraction ?: 0f) > 0.01f }
            .collect(onZoomedChange)
    }

    val haptics = LocalHapticFeedback.current
    // The zoomable image keeps the click handlers it was first given. A neighbour is built off
    // screen, before it's the current page (no Live Text), and kept as you swipe to it, so its
    // handlers read these instead of capturing them; otherwise long-press did nothing there
    // until the viewer was opened on that photo.
    val currentLiveText by rememberUpdatedState(liveText)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val doubleClick = remember { FillOnDoubleClick { viewport } }
    // A mouse over a line of text: the text cursor, as over any text that can be selected.
    var overText by remember { mutableStateOf(false) }
    Box(modifier.fillMaxSize().onSizeChanged { viewport = it }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    val change = event.changes.firstOrNull() ?: continue
                    if (change.type != androidx.compose.ui.input.pointer.PointerType.Mouse) continue
                    val live = currentLiveText
                    overText = live != null && live.item?.id == item.id &&
                        live.isTextAt(state.zoomableState.transformedContentBounds, change.position)
                }
            }
        }
        .pointerHoverIcon(if (overText) androidx.compose.ui.input.pointer.PointerIcon.Text else androidx.compose.ui.input.pointer.PointerIcon.Default)) {
    // Squares behind see-through parts (#27), fixed to the screen while the picture moves over
    // them. An opaque picture covers them completely.
    if (com.subhashh.lumen.data.Checkerboard.mayBeTransparent(item)) {
        val squares = rememberCheckerboardBrush()
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val bounds = state.zoomableState.transformedContentBounds
            if (bounds.width > 0f && bounds.height > 0f) drawRect(squares, topLeft = bounds.topLeft, size = bounds.size)
        }
    }
    ZoomableAsyncImage(
        model = remember(item.version) {
            ImageRequest.Builder(context)
                .data(item.uri)
                .versioned(item)
                // Sharp from the first frame when the open transition already decoded it at
                // screen size; neighbors not decoded yet start from the grid thumbnail.
                .placeholderMemoryCacheKey(bestPlaceholderKey(SingletonImageLoader.get(context), item))
                .build()
        },
        contentDescription = null,
        state = state,
        onClick = { p ->
            val bounds = state.zoomableState.transformedContentBounds
            val live = currentLiveText
            when {
                // A tap away from a selection drops it, like iOS.
                live?.selection != null -> live.clear()
                live?.showAll == true && live.openAt(context, bounds, p) -> Unit
                else -> currentOnTap()
            }
        },
        onDoubleClick = doubleClick,
        // Long-press on text selects the word there; anywhere else lifts the subject out.
        onLongClick = { p ->
            val bounds = state.zoomableState.transformedContentBounds
            if (currentLiveText?.selectAt(bounds, p) == true) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            } else if (bounds.contains(p) && bounds.width > 0f && bounds.height > 0f) {
                currentOnLongPress?.let { press ->
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    press(Offset((p.x - bounds.left) / bounds.width, (p.y - bounds.top) / bounds.height), p, bounds)
                }
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
    if (liveText != null && liveText.item?.id == item.id) {
        LiveTextLayer(liveText, state.zoomableState.transformedContentBounds)
    }
    // Not over a zoomed photo: the line is traced at the mask's 512 px and would be off.
    if (outline != null && (state.zoomableState.zoomFraction ?: 0f) <= 0.01f) {
        OutlineSweep(outline, state.zoomableState.transformedContentBounds)
    }
    }
}

/** Two by two squares, repeated across whatever it fills. */
@Composable
private fun rememberCheckerboardBrush(): androidx.compose.ui.graphics.Brush {
    val density = androidx.compose.ui.platform.LocalDensity.current
    return remember(density) {
        val cell = with(density) { 12.dp.roundToPx() }.coerceAtLeast(4)
        val tile = android.graphics.Bitmap.createBitmap(cell * 2, cell * 2, android.graphics.Bitmap.Config.ARGB_8888).apply {
            eraseColor(com.subhashh.lumen.data.Checkerboard.Light)
            val canvas = android.graphics.Canvas(this)
            val paint = android.graphics.Paint().apply { color = com.subhashh.lumen.data.Checkerboard.Dark }
            canvas.drawRect(0f, 0f, cell.toFloat(), cell.toFloat(), paint)
            canvas.drawRect(cell.toFloat(), cell.toFloat(), cell * 2f, cell * 2f, paint)
        }
        androidx.compose.ui.graphics.ShaderBrush(
            androidx.compose.ui.graphics.ImageShader(
                tile.asImageBitmap(),
                androidx.compose.ui.graphics.TileMode.Repeated,
                androidx.compose.ui.graphics.TileMode.Repeated,
            ),
        )
    }
}
