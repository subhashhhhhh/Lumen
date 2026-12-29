package com.subhashh.lumen.ui.library

import androidx.compose.material3.toShape
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.shape.RoundedCornerShape
import com.subhashh.lumen.ui.theme.Lumen
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.subhashh.lumen.ui.selection.dragToSelect
import com.subhashh.lumen.ui.components.pinchColumns
import com.subhashh.lumen.ui.images.version
import com.subhashh.lumen.ui.icons.LumenIcons
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.material3.Icon
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.subhashh.lumen.ui.images.bestPlaceholderKey
import coil3.SingletonImageLoader
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.subhashh.lumen.data.MediaItem
import com.subhashh.lumen.data.isRaw
import com.subhashh.lumen.ui.images.ImageKeys
import com.subhashh.lumen.data.GridThumbnail
import com.subhashh.lumen.ui.transition.PhotoTransition
import com.subhashh.lumen.ui.transition.transitionCell
import android.text.format.DateFormat
import androidx.compose.ui.res.stringResource
import com.subhashh.lumen.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Grid densities, from most zoomed in to most zoomed out. */
internal val ColumnSteps = listOf(1, 2, 3, 4, 5, 6, 8)
private const val DefaultColumnStep = 4 // 5 columns

@Composable
fun LibraryScreen(
    title: String,
    items: List<MediaItem>,
    gridState: LazyGridState,
    contentPadding: PaddingValues,
    transition: PhotoTransition,
    onOpen: (index: Int) -> Unit,
    /** Selected ids while selecting; null when not in selection mode. */
    selection: Set<Long>?,
    onSelectionChange: (Set<Long>?) -> Unit,
    modifier: Modifier = Modifier,
    /** Extra space above the title, e.g. for an album's back button. */
    titleTopPadding: Dp = 16.dp,
    /** The title and month over the top of the grid. Material's Photos page goes without. */
    showHeader: Boolean = true,
    /** Square crops, whole photos letterboxed, or a mosaic of whole photos ([GridStyle]). */
    gridStyle: GridStyle = GridStyle.Square,
    emptyText: String = stringResource(R.string.main_no_photos_or_videos),
    /** Columns, saved by the caller so the choice survives restarts. */
    columns: Int = ColumnSteps[DefaultColumnStep],
    onColumnsChange: (Int) -> Unit = {},
    /** Open scrolled to the end (newest at the bottom, the default order) rather than the top. */
    startAtEnd: Boolean = true,
    /** The month under the title; meaningless when sorted by name or size. */
    showMonth: Boolean = true,
    /** What the fast-scroll handle says for an item: its month by default. */
    scrollLabel: (MediaItem) -> String = { MonthFormat.format(Date(it.takenAt)) },
    /** Date headers mixed into the grid; none when null. Callers scrolling the grid use its [GridSections.gridIndexOf]. */
    sections: GridSections? = null,
    /** Settings → Library → Curved Edge Display. */
    curvedEdge: Boolean = false,
    /**
     * An album's or person's cover across the top, scrolling with the grid; [contentPadding]'s
     * top should leave [heroHeight] for it. The title shows once it's scrolled away.
     */
    hero: (@Composable (Modifier) -> Unit)? = null,
    heroHeight: Dp = 0.dp,
    /**
     * A header of the page's own over the top of the grid, scrolling away with it (it can be
     * tapped, unlike [hero]); [contentPadding]'s top should leave room for it.
     */
    topContent: (@Composable (Modifier) -> Unit)? = null,
    /**
     * A column of the page's own beside the grid, [sideWidth] wide (an album's cover and details
     * in a wide window), in place of [hero].
     */
    side: (@Composable (Modifier) -> Unit)? = null,
    sideWidth: Dp = 0.dp,
    /** This grid answers a keyboard's arrows, Enter, Shift and Ctrl+A (see [gridKeys]). */
    keyboard: Boolean = false,
    /** How many photos are under a cell, when it's a stack; else 0. */
    stackSize: (id: Long) -> Int = { 0 },
) {
    if (side == null) {
        LibraryContent(title, items, gridState, contentPadding, transition, onOpen, selection, onSelectionChange, modifier, titleTopPadding, showHeader, gridStyle, emptyText, columns, onColumnsChange, startAtEnd, showMonth, scrollLabel, sections, curvedEdge, hero, heroHeight, topContent, 0.dp, keyboard, stackSize)
        return
    }
    Row(modifier.fillMaxSize()) {
        side(Modifier.width(sideWidth).fillMaxHeight())
        LibraryContent(title, items, gridState, contentPadding, transition, onOpen, selection, onSelectionChange, Modifier.weight(1f), titleTopPadding, showHeader, gridStyle, emptyText, columns, onColumnsChange, startAtEnd, showMonth, scrollLabel, sections, curvedEdge, null, 0.dp, topContent, sideWidth, keyboard, stackSize)
    }
}

@Composable
private fun LibraryContent(
    title: String,
    items: List<MediaItem>,
    gridState: LazyGridState,
    contentPadding: PaddingValues,
    transition: PhotoTransition,
    onOpen: (index: Int) -> Unit,
    selection: Set<Long>?,
    onSelectionChange: (Set<Long>?) -> Unit,
    modifier: Modifier,
    titleTopPadding: Dp,
    showHeader: Boolean,
    gridStyle: GridStyle,
    emptyText: String,
    columns: Int,
    onColumnsChange: (Int) -> Unit,
    startAtEnd: Boolean,
    showMonth: Boolean,
    scrollLabel: (MediaItem) -> String,
    sections: GridSections?,
    curvedEdge: Boolean,
    hero: (@Composable (Modifier) -> Unit)?,
    heroHeight: Dp,
    topContent: (@Composable (Modifier) -> Unit)?,
    /** Width taken beside the grid by a side column. */
    besides: Dp,
    keyboard: Boolean,
    stackSize: (id: Long) -> Int,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    // Decode thumbnails for the cell size actually shown, so fewer, bigger cells stay sharp.
    // Columns for this window: more on a tablet or desktop window, the same cell size as a phone's.
    val shown = com.subhashh.lumen.ui.components.scaledColumns(columns, besides)
    val gridWidth = com.subhashh.lumen.ui.components.pageWidth(besides)
    val cellPx = with(LocalDensity.current) { gridWidth.roundToPx() } / shown
    val thumbBucket = ImageKeys.thumbBucket(cellPx)
    // A wide window flows (days side by side, see GridSections.flowed): the caller's sections
    // already do when it scrolls the grid itself; without any, they're made flowing here.
    val wide = com.subhashh.lumen.ui.components.isWideWindow()
    val grid = sections ?: remember(items, wide, shown) {
        GridSections.of(context, items, SectionMode.None).let { if (wide) it.flowed(shown) else it }
    }
    val entries = grid.entries
    val flow = grid.flow
    val mosaic = if (flow == null && gridStyle == GridStyle.Mosaic) remember(entries, shown) { mosaicLayout(entries, shown) } else null
    val unit = gridWidth / MosaicUnits
    // A keyboard's highlight, and Shift / Ctrl with a mouse.
    val keys = rememberGridKeys()
    GridKeyShortcuts(keys, keyboard, gridState, entries, selection, onSelectionChange, onOpen, columns, onColumnsChange)
    val ring = Lumen.colors.accent

    // iOS Photos opens at the newest photo, which sits at the bottom of the grid. Only on first
    // load — later refreshes (a deletion, returning to the app) must keep the scroll position.
    var scrolledToNewest by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(items.isNotEmpty()) {
        if (items.isNotEmpty() && !scrolledToNewest) {
            gridState.scrollToItem(if (startAtEnd) entries.lastIndex else 0)
            scrolledToNewest = true
        }
    }

    val visibleMonth by remember(grid) {
        derivedStateOf {
            val info = gridState.layoutInfo.visibleItemsInfo
            if (info.isEmpty()) return@derivedStateOf ""
            val middle = info[info.size / 2].index
            grid.itemAt(middle)?.let { MonthFormat.format(Date(it.takenAt)) }.orEmpty()
        }
    }

    val density = LocalDensity.current
    val edgeTop = with(density) { contentPadding.calculateTopPadding().toPx() }
    val edgeBottom = with(density) { contentPadding.calculateBottomPadding().toPx() }
    val currentSelection by rememberUpdatedState(selection)
    // The release of a long-press reaches the cell's tap handler before the drag handler ends
    // the gesture; without this it would count as a tap and undo the selection it just made.
    val longPressActive = remember { booleanArrayOf(false) }

    Box(modifier.fillMaxSize()) {
        if (hero != null) {
            val heroPx = with(density) { heroHeight.roundToPx() }
            // Behind the grid, moved by the grid's scroll: no extra grid item, so grid indices
            // (drag-select, the viewer's close flight) stay those of the photos.
            hero(
                Modifier
                    .height(heroHeight)
                    .offset {
                        val first = gridState.firstVisibleItemIndex == 0
                        IntOffset(0, if (first) -gridState.firstVisibleItemScrollOffset else -heroPx)
                    },
            )
        }
        LazyVerticalGrid(
            // A mosaic is cut into many narrow columns, each photo spanning its share; its gaps
            // are the cells' own padding (spacing here would come between every column).
            columns = GridCells.Fixed(if (mosaic != null || flow != null) MosaicUnits else shown),
            state = gridState,
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(if (mosaic != null || flow != null) 0.dp else 2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .fillMaxSize()
                .pinchColumns(ColumnSteps, columns, onColumnsChange)
                .dragToSelect(
                    gridState = gridState,
                    // Headers have no id: a range drag skips them.
                    ids = { entries.map { (it as? GridEntry.Cell)?.item?.id } },
                    selection = { currentSelection.orEmpty() },
                    onSelectionChange = onSelectionChange,
                    onStart = {
                        longPressActive[0] = true
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    },
                    onEnd = { longPressActive[0] = false },
                    edgeTop = edgeTop,
                    edgeBottom = edgeBottom,
                ),
        ) {
            items(
                count = entries.size,
                key = { i ->
                    when (val entry = entries[i]) {
                        is GridEntry.Header -> "h${entry.key}"
                        is GridEntry.Labels -> "l${entry.key}"
                        is GridEntry.Cell -> entry.item.id
                    }
                },
                span = { i ->
                    when {
                        entries[i] is GridEntry.Header || entries[i] is GridEntry.Labels -> GridItemSpan(maxLineSpan)
                        flow != null -> GridItemSpan(flow.spans[i])
                        mosaic != null -> GridItemSpan(mosaic.spans[i])
                        else -> GridItemSpan(1)
                    }
                },
                contentType = { i ->
                    when (entries[i]) {
                        is GridEntry.Header -> 0
                        is GridEntry.Labels -> 2
                        is GridEntry.Cell -> 1
                    }
                },
            ) { i ->
                val entry = entries[i]
                if (entry is GridEntry.Header) {
                    SectionHeader(entry.label)
                    return@items
                }
                if (entry is GridEntry.Labels) {
                    RowLabels(entry, unit)
                    return@items
                }
                val cell = entry as GridEntry.Cell
                val item = cell.item
                val index = cell.itemIndex
                Thumbnail(
                    item = item,
                    bucket = thumbBucket,
                    fit = flow == null && gridStyle == GridStyle.AspectRatio,
                    square = mosaic == null && flow == null,
                    showDuration = columns <= 5,
                    stack = stackSize(item.id),
                    selected = selection?.let { item.id in it },
                    onClick = click@{
                        if (longPressActive[0]) return@click
                        if (keys.click(i, entries, selection, onSelectionChange)) return@click
                        val current = selection
                        if (current == null) {
                            onOpen(index)
                        } else {
                            onSelectionChange(if (item.id in current) current - item.id else current + item.id)
                        }
                    },
                    modifier = when {
                        // A new day's photo keeps its gap (in its own span) on its left.
                        flow != null -> Modifier.padding(start = unit * flow.leads[i] + 1.dp, end = 1.dp).height(gridWidth * flow.heights[i])
                        mosaic != null -> Modifier.padding(horizontal = 1.dp).height(gridWidth * mosaic.heights[i])
                        else -> Modifier
                    }
                        .transitionCell(transition, item.id)
                        .drawWithContent {
                            drawContent()
                            if (keys.visible && keys.highlight == i) {
                                val w = 3.dp.toPx()
                                drawRect(ring, topLeft = androidx.compose.ui.geometry.Offset(w / 2, w / 2), size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w), style = androidx.compose.ui.graphics.drawscope.Stroke(w))
                            }
                        },
                )
            }
        }

        if (topContent != null) {
            topContent(
                Modifier.offset {
                    // Rides the grid's first row; gone once that row is.
                    IntOffset(0, if (gridState.firstVisibleItemIndex == 0) -gridState.firstVisibleItemScrollOffset else -edgeTop.toInt() * 2)
                },
            )
        }

        if (items.isEmpty()) {
            Text(
                emptyText,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                modifier = Modifier.align(Alignment.Center),
            )
        }

        FastScroller(
            gridState = gridState,
            itemCount = entries.size,
            label = { index -> grid.itemAt(index)?.let(scrollLabel).orEmpty() },
            topInset = contentPadding.calculateTopPadding(),
            bottomInset = contentPadding.calculateBottomPadding(),
            modifier = Modifier.align(Alignment.TopEnd),
            curvedEdge = curvedEdge,
        )

        val collapseFrom = with(density) { (heroHeight - 240.dp).toPx() }
        val collapseOver = with(density) { 80.dp.toPx() }
        // Under a cover, the title (with its scrim) arrives as the cover leaves; while
        // selecting it's needed for the count.
        val headerShown = {
            when {
                hero == null || currentSelection != null -> 1f
                gridState.firstVisibleItemIndex > 0 -> 1f
                else -> ((gridState.firstVisibleItemScrollOffset - collapseFrom) / collapseOver).coerceIn(0f, 1f)
            }
        }
        if (showHeader) LibraryHeader(
            title = title,
            subtitle = if (showMonth) visibleMonth else "",
            topPadding = titleTopPadding,
            modifier = Modifier
                .align(Alignment.TopStart)
                .graphicsLayer { alpha = headerShown() },
        )
    }
}

/** A flowing grid's dates over a row, each over the first photo of its day (see GridSections.flowed). */
@Composable
private fun RowLabels(entry: GridEntry.Labels, unit: Dp) {
    Box(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp)) {
        for (label in entry.labels) {
            Text(
                label.text,
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 15.sp,
                fontWeight = Lumen.type.emphasis,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier
                    .offset(x = unit * label.start + 3.dp)
                    .width((unit * (label.end - label.start) - 8.dp).coerceAtLeast(0.dp)),
            )
        }
    }
}

/** A date header across the grid: "October 2026", "Yesterday". */
@Composable
private fun SectionHeader(label: String) {
    Text(
        label,
        color = MaterialTheme.colorScheme.onBackground,
        fontSize = 17.sp,
        fontWeight = Lumen.type.emphasis,
        modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 18.dp, bottom = 8.dp),
    )
}

@Composable
internal fun Thumbnail(
    item: MediaItem,
    bucket: Int,
    fit: Boolean,
    /** False in a mosaic, where the caller sizes the cell to the photo's shape. */
    square: Boolean = true,
    showDuration: Boolean,
    /** null when not selecting. */
    selected: Boolean?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Photos under this one, when it's a stack; else 0. */
    stack: Int = 0,
) {
    val context = LocalContext.current
    // Selected cells shrink a little inside their slot, like iOS.
    val scale by animateFloatAsState(
        if (selected == true) 0.86f else 1f,
        spring(dampingRatio = 0.7f, stiffness = 700f),
        label = "selectScale",
    )
    // Material: a selected photo also rounds its corners, as Android's own galleries do.
    val material = Lumen.material
    // Lumen's tick takes the bottom right corner while selecting: the length (or RAW, GIF) moves
    // to the left one, so a video can still be told from a photo, and the heart waits.
    val badgeAside = !material && selected != null
    // Only while selecting: an animation per cell isn't free, and the grid makes cells as it scrolls.
    val corner = if (material && selected != null) {
        animateFloatAsState(
            if (selected) 1f else 0f,
            spring(dampingRatio = 0.7f, stiffness = 700f),
            label = "selectCorner",
        ).value
    } else {
        0f
    }
    // A mouse over the photo: a light wash, and the pointer as a hand.
    val hoverSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val hovered by hoverSource.collectIsHoveredAsState()
    Box(
        modifier
            .then(if (square) Modifier.aspectRatio(1f) else Modifier)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hoverSource, indication = androidx.compose.foundation.LocalIndication.current, onClick = onClick)
            .drawWithContent {
                drawContent()
                if (hovered) drawRect(Color.White.copy(alpha = 0.14f))
            },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    if (corner > 0.01f) {
                        shape = RoundedCornerShape(SelectedCorner.toPx() * corner)
                        clip = true
                    }
                }
                // Letterboxed cells stay clear around the photo; square crops get a loading tint.
                .then(
                    when {
                        // See-through pictures: the theme's background, as in the viewer.
                        com.subhashh.lumen.data.SeeThrough.possible(item) -> Modifier.background(MaterialTheme.colorScheme.background)
                        fit -> Modifier
                        else -> Modifier.background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                    },
                ),
        ) {
            AsyncImage(
                model = remember(item.version, bucket) {
                    ImageRequest.Builder(context)
                        // Saved on disk after the first time (see GridThumbnail), so a relaunch
                        // doesn't decode originals again.
                        .data(GridThumbnail(item, bucket))
                        .size(bucket, bucket)
                        .memoryCacheKey(ImageKeys.thumb(item, bucket))
                        // While a bigger size decodes after a pinch, keep showing the one we have.
                        .placeholderMemoryCacheKey(bestPlaceholderKey(SingletonImageLoader.get(context), item))
                        .build()
                },
                contentDescription = null,
                contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (item.mimeType == "image/gif") {
                // GIFs play in their cells, like Fossify and Aves: decoded at cell size over the
                // cached still, which stays visible until the first frame is ready.
                AsyncImage(
                    model = remember(item.version, bucket) {
                        ImageRequest.Builder(context)
                            .data(item.uri)
                            .size(bucket, bucket)
                            .memoryCacheKey("anim:${item.version}:$bucket")
                            .build()
                    },
                    contentDescription = null,
                    contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (material && showDuration && item.isVideo) {
                // Material: the length and a play mark at the top right, as Android galleries show videos.
                Row(Modifier.align(Alignment.TopEnd).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (item.durationMs > 0) Text(formatDuration(item.durationMs), style = OverlayText)
                    Icon(
                        LumenIcons.Play,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.padding(start = 3.dp).size(16.dp).shadow(3.dp, CircleShape, clip = false),
                    )
                }
            } else if (showDuration && ((item.isVideo && item.durationMs > 0) || item.mimeType == "image/gif" || item.isRaw)) {
                Text(
                    // GIFs move and RAW files are special; say so, as iOS does.
                    text = when {
                        item.isVideo -> formatDuration(item.durationMs)
                        item.isRaw -> stringResource(R.string.main_badge_raw)
                        else -> stringResource(R.string.main_badge_gif)
                    },
                    style = OverlayText,
                    modifier = Modifier
                        .align(if (badgeAside) Alignment.BottomStart else Alignment.BottomEnd)
                        .padding(4.dp),
                )
            }
            if (stack > 1 && showDuration) {
                Icon(
                    LumenIcons.Stack,
                    contentDescription = stringResource(R.string.main_stack_of, stack),
                    tint = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .size(16.dp)
                        .shadow(3.dp, CircleShape, clip = false),
                )
            }
            if (item.isFavorite && showDuration && !badgeAside) {
                // A small white heart, bottom-left, like iOS Photos.
                Icon(
                    LumenIcons.HeartFilled,
                    contentDescription = stringResource(R.string.common_favorite),
                    tint = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(5.dp)
                        .size(14.dp)
                        .shadow(3.dp, CircleShape, clip = false),
                )
            }
        }
        // Material marks the top corner, as Android galleries do.
        if (selected != null) SelectionMark(selected, if (material) Modifier.align(Alignment.TopStart).padding(8.dp) else Modifier.align(Alignment.BottomEnd).padding(6.dp))
    }
}

/** iOS-style marker: an empty ring when selectable, a filled check when selected. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SelectionMark(selected: Boolean, modifier: Modifier = Modifier) {
    if (selected && Lumen.material) {
        // Material: a tick on the primary colour that grows into place.
        val still = com.subhashh.lumen.ui.theme.LocalMotion.current.reduce
        val pop = remember { androidx.compose.animation.core.Animatable(if (still) 1f else 0.2f) }
        androidx.compose.runtime.LaunchedEffect(Unit) { pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 520f)) }
        Box(
            modifier
                .size(28.dp)
                .graphicsLayer {
                    scaleX = pop.value
                    scaleY = pop.value
                    // Turns into place as it grows.
                    rotationZ = -60f * (1f - pop.value)
                }
                .background(MaterialTheme.colorScheme.primary, androidx.compose.material3.MaterialShapes.Cookie9Sided.toShape()),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                LumenIcons.Check,
                contentDescription = stringResource(R.string.main_selected),
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(16.dp),
            )
        }
    } else if (selected) {
        val material = false
        Box(
            modifier
                .size(if (material) 24.dp else 22.dp)
                .clip(CircleShape)
                .background(if (material) MaterialTheme.colorScheme.onPrimary else Color.White),
        ) {
            Icon(
                LumenIcons.Selected,
                contentDescription = stringResource(R.string.main_selected),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxSize(),
            )
        }
    } else {
        Icon(
            LumenIcons.Unselected,
            contentDescription = null,
            tint = Color.White,
            modifier = modifier
                .size(22.dp)
                .shadow(2.dp, CircleShape, clip = false),
        )
    }
}

/** A selected photo's corners in the Material style. */
private val SelectedCorner = 16.dp

@Composable
internal fun LibraryHeader(
    title: String,
    subtitle: String,
    topPadding: Dp,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            // Stays dark behind the title and subtitle, then eases out well below them. An
            // eased curve rather than a linear one: a linear fade is already thin at the text
            // and leaves a visible edge where it ends.
            .background(Brush.verticalGradient(*HeaderScrim))
            .statusBarsPadding()
            .padding(top = topPadding, start = 20.dp, end = 20.dp, bottom = 72.dp),
    ) {
        Text(
            title,
            style = if (Lumen.material) OverlayText.copy(fontSize = 36.sp, lineHeight = 44.sp, fontWeight = FontWeight.Medium)
            else OverlayText.copy(fontSize = 34.sp, fontWeight = FontWeight.Bold),
        )
        if (subtitle.isNotEmpty()) {
            Text(subtitle, style = OverlayText.copy(fontSize = 15.sp, color = Color(0xCCFFFFFF)))
        }
    }
}

private val HeaderScrim = arrayOf(
    0.00f to Color.Black.copy(alpha = 0.70f),
    0.45f to Color.Black.copy(alpha = 0.58f),
    0.62f to Color.Black.copy(alpha = 0.40f),
    0.78f to Color.Black.copy(alpha = 0.18f),
    0.90f to Color.Black.copy(alpha = 0.06f),
    1.00f to Color.Transparent,
)

private val MonthFormat = SimpleDateFormat(DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMMMyyyy"), Locale.getDefault())

private val OverlayText = TextStyle(
    color = Color.White,
    fontSize = 12.sp,
    fontWeight = FontWeight.SemiBold,
    shadow = Shadow(color = Color.Black.copy(alpha = 0.5f), blurRadius = 4f),
)

private fun formatDuration(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
