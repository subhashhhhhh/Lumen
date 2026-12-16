package com.subhashh.lumen.ui.viewer

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.subhashh.lumen.R
import com.subhashh.lumen.data.GridThumbnail
import com.subhashh.lumen.data.MediaItem
import com.subhashh.lumen.ui.images.ImageKeys
import com.subhashh.lumen.ui.images.bestPlaceholderKey
import com.subhashh.lumen.ui.images.version

/** The photos of the stack on screen: the one shown is bigger, with a white edge; tap another to see it. */
@Composable
fun StackStrip(stack: List<MediaItem>, current: MediaItem, onPick: (MediaItem) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val at = stack.indexOfFirst { it.id == current.id }.coerceAtLeast(0)
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (at - 2).coerceAtLeast(0))
    LaunchedEffect(at) {
        // Only when it's cut off or out of sight: a short stack stays put.
        val info = list.layoutInfo
        val cell = info.visibleItemsInfo.firstOrNull { it.index == at }
        val whole = cell != null && cell.offset >= info.viewportStartOffset && cell.offset + cell.size <= info.viewportEndOffset
        if (info.totalItemsCount > 0 && !whole) list.animateScrollToItem((at - 2).coerceAtLeast(0))
    }
    LazyRow(
        state = list,
        modifier = modifier.fillMaxWidth().height(SelectedSize),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(stack, key = { it.id }) { item ->
            val chosen = item.id == current.id
            val size by animateDpAsState(if (chosen) SelectedSize else Size, spring(dampingRatio = 0.8f, stiffness = 700f), label = "stackThumb")
            val shape = RoundedCornerShape(8.dp)
            Box(
                Modifier
                    .size(size)
                    .clip(shape)
                    .then(if (chosen) Modifier.border(2.dp, Color.White, shape) else Modifier)
                    .semantics { selected = chosen }
                    .clickable {
                        if (chosen) return@clickable
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onPick(item)
                    },
            ) {
                AsyncImage(
                    model = remember(item.version) {
                        ImageRequest.Builder(context)
                            .data(GridThumbnail(item, ThumbPx))
                            .size(ThumbPx, ThumbPx)
                            .memoryCacheKey(ImageKeys.thumb(item, ThumbPx))
                            .placeholderMemoryCacheKey(bestPlaceholderKey(SingletonImageLoader.get(context), item))
                            .build()
                    },
                    contentDescription = stringResource(R.string.viewer_stack_photo, stack.indexOf(item) + 1, stack.size),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(size),
                )
            }
        }
    }
}

private val Size = 40.dp
private val SelectedSize = 52.dp

/** Android's own thumbnail size, and big enough to stand in while the photo itself decodes. */
private const val ThumbPx = 320
