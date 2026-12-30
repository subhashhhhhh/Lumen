package com.subhashh.lumen.ui.places

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subhashh.lumen.R
import com.subhashh.lumen.data.GeoPoint
import com.subhashh.lumen.data.MediaItem
import com.subhashh.lumen.data.Place
import com.subhashh.lumen.ui.collections.Cover
import com.subhashh.lumen.ui.components.isWideWindow
import com.subhashh.lumen.ui.components.pressable
import com.subhashh.lumen.ui.theme.LocalDarkTheme
import com.subhashh.lumen.ui.theme.LocalMotion
import com.subhashh.lumen.ui.theme.Lumen
import kotlinx.coroutines.launch
import kotlin.math.hypot

/**
 * The globe with the whole screen to itself: drag to spin, pinch or double-tap to come closer, tap
 * photos to go to them. The places stand in a card at the bottom (at the side in a wide window);
 * with one chosen, the card is about it.
 */
@Composable
internal fun GlobeScreen(
    globe: GlobeState,
    places: List<Place>,
    /** Not under the page of a place opened from it: Back is that page's then. */
    onTop: Boolean,
    /** The library's items by id, for the photos of the chosen place. */
    library: Map<Long, MediaItem>,
    statusTop: Dp,
    navBottom: Dp,
    onOpen: (key: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val wide = isWideWindow()
    val scope = rememberCoroutineScope()
    val still = LocalMotion.current.reduce
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val place = places.firstOrNull { it.key == chosen }
    val hits = remember { GlobeHits() }
    LaunchedEffect(places) { globe.face(globeCenter(places)) }
    BackHandler(enabled = onTop && place != null) {
        chosen = null
        scope.launch { globe.fly(GeoPoint(globe.latitude, globe.longitude), 1f, still) }
    }

    val pin = with(LocalDensity.current) { (if (wide) 64.dp else 50.dp).toPx() }
    val choose = { p: Place ->
        chosen = p.key
        // Close enough for its photo to stand by itself, apart from the next place's.
        val next = places.filter { it.key != p.key }.minOfOrNull { apart(it.city.center, p.city.center) } ?: 1f
        val alone = pin * 1.25f / (next.coerceAtLeast(1e-3f) * hits.radius / globe.zoom)
        scope.launch { globe.fly(p.city.center, maxOf(globe.zoom, 3.2f, minOf(alone, 9f)), still) }
        Unit
    }
    val tapped by rememberUpdatedState { at: Offset ->
        val hit = hits.at(at)
        when {
            hit == null -> chosen = null
            hit.places.size == 1 || globe.zoom >= GlobeState.MaxZoom * 0.95f -> choose(hit.places.first())
            else -> {
                chosen = null
                scope.launch { globe.fly(middleOf(hit.places), globe.zoom * 2.6f, still) }
            }
        }
    }
    val flight = globe.flight
    val paper = MaterialTheme.colorScheme.background

    // The page it opened from shows through until the globe has grown.
    Box(modifier.fillMaxSize().drawBehind { drawRect(paper, alpha = flight.pageAlpha()) }) {
        Globe(
            globe, places, pin = if (wide) 64.dp else 50.dp, counts = true,
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    if (flight.flying && flight.spot() == null) alpha = flight.at.coerceIn(0f, 1f)
                }
                .pointerInput(globe) {
                    var lastTap = 0L
                    var lastAt = Offset.Zero
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        if (flight.closing) return@awaitEachGesture
                        scope.launch { globe.hold() }
                        val speed = VelocityTracker()
                        speed.addPosition(down.uptimeMillis, down.position)
                        var moved = Offset.Zero
                        var pinched = false
                        var dragging = false
                        var up = down.uptimeMillis
                        while (true) {
                            val event = awaitPointerEvent()
                            val fingers = event.changes.count { it.pressed }
                            up = event.changes.maxOf { it.uptimeMillis }
                            if (fingers == 0) break
                            if (event.changes.any { it.isConsumed }) return@awaitEachGesture
                            val pan = event.calculatePan()
                            if (fingers > 1) {
                                // A finger lifting out of a pinch mustn't send the globe spinning.
                                pinched = true
                                dragging = true
                                globe.zoom(event.calculateZoom(), event.calculateCentroid(useCurrent = false).let { if (it == Offset.Unspecified) Offset.Zero else it - hits.center }, hits.radius)
                            }
                            moved += pan
                            if (!dragging && moved.getDistance() > viewConfiguration.touchSlop) dragging = true
                            if (dragging) {
                                globe.turn(pan, hits.radius)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                                if (fingers == 1) event.changes.first { it.pressed }.let { speed.addPosition(it.uptimeMillis, it.position) }
                            }
                        }
                        if (dragging) {
                            val v = speed.calculateVelocity()
                            if (!pinched) scope.launch { globe.fling(Offset(v.x, v.y), hits.radius) }
                        } else if (up - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) {
                            val at = down.position
                            if (hits.at(at) == null && up - lastTap < 320 && (at - lastAt).getDistance() < 48.dp.toPx()) {
                                lastTap = 0L
                                globe.pointAt(at - hits.center, hits.radius)?.let { scope.launch { globe.fly(it, globe.zoom * 2.2f, still) } }
                            } else {
                                lastTap = up
                                lastAt = at
                                tapped(at)
                            }
                        }
                    }
                },
            selected = chosen.takeUnless { flight.closing },
            flight = flight,
            zoomable = true,
            hits = hits,
            place = { size ->
                if (wide) {
                    val room = size.width - (PanelWidth + 16.dp).toPx()
                    Offset(room / 2f, size.height / 2f) to minOf(size.height * 0.4375f, room * 0.42f)
                } else Offset(size.width / 2f, size.height * 0.42f) to minOf(size.width * 0.4125f, size.height * 0.3f)
            },
        )

        val panel = if (wide) Modifier.align(Alignment.CenterEnd).padding(top = statusTop + 8.dp, bottom = navBottom + 16.dp, end = 16.dp).width(PanelWidth).fillMaxHeight()
        else Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = navBottom + 8.dp).fillMaxWidth()
        val slide = with(LocalDensity.current) { 48.dp.toPx() }
        // Comes in from the edge it stands at.
        Column(
            panel
                .graphicsLayer {
                    val away = 1f - flight.chrome()
                    alpha = 1f - away
                    if (wide) translationX = slide * away else translationY = slide * away
                }
                .sheet(),
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        place?.city?.name ?: stringResource(R.string.collections_places),
                        color = Lumen.colors.text, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = Lumen.type.strong,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (place != null) Text(
                        stringResource(R.string.places_country_count, place.city.country, place.count.formatted()),
                        color = Lumen.colors.secondary, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (place == null) Text(places.size.formatted(), color = Lumen.colors.secondary, fontSize = 15.sp)
                else OpenButton { onOpen(place.key) }
            }
            val photos = remember(place, library) {
                place?.mediaIds.orEmpty().mapNotNull { library[it] }.sortedByDescending { it.takenAt }.take(PhotosShown)
            }
            val edge = PaddingValues(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 18.dp)
            if (wide) {
                LazyVerticalGrid(
                    GridCells.Fixed(if (place == null) 3 else 2), contentPadding = edge,
                    horizontalArrangement = Arrangement.spacedBy(if (place == null) 10.dp else 6.dp), verticalArrangement = Arrangement.spacedBy(if (place == null) 14.dp else 6.dp),
                ) {
                    if (place == null) items(places, key = { it.key }) { PlaceThumb(it, Modifier.fillMaxWidth()) { choose(it) } }
                    else items(photos, key = { it.id }) { PhotoThumb(it, Modifier.fillMaxWidth()) { onOpen(place.key) } }
                }
            } else if (place == null) {
                LazyRow(contentPadding = edge, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(places, key = { it.key }) { PlaceThumb(it, Modifier.width(92.dp)) { choose(it) } }
                }
            } else {
                LazyRow(contentPadding = edge, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(photos, key = { it.id }) { PhotoThumb(it, Modifier.size(104.dp)) { onOpen(place.key) } }
                }
            }
        }
    }
}

/** How far apart two points are, as an angle in radians: times the globe's radius, about their distance on screen. */
private fun apart(a: GeoPoint, b: GeoPoint): Float =
    GlobeView(a).project(b).let { (x, y, near) -> if (near < 0f) 1f else hypot(x, y) }

/** The card's surface: Lumen's dark or light frost, Material's tonal container. Solid: what's under it is only a map. */
@Composable
private fun Modifier.sheet(): Modifier {
    val shape = RoundedCornerShape(28.dp)
    val dark = LocalDarkTheme.current
    return if (Lumen.material) shadow(6.dp, shape).background(MaterialTheme.colorScheme.surfaceContainer)
    else shadow(10.dp, shape)
        .background(if (dark) Color(0xFF2A2A2D) else Color.White)
        .border(1.dp, if (dark) Color(0x24FFFFFF) else Color(0x14000000), shape)
}

@Composable
private fun OpenButton(onClick: () -> Unit) {
    val material = Lumen.material
    val scheme = MaterialTheme.colorScheme
    Text(
        stringResource(R.string.common_open),
        color = if (material) scheme.onSecondaryContainer else Color.White,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .pressable(onClick, pressedScale = 0.94f, shape = CircleShape)
            .clip(CircleShape)
            .background(if (material) scheme.secondaryContainer else Lumen.colors.accent)
            .padding(horizontal = 18.dp, vertical = 10.dp),
    )
}

@Composable
private fun PlaceThumb(place: Place, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.pressable(onClick, pressedScale = 0.94f), horizontalAlignment = Alignment.CenterHorizontally) {
        Thumb(place.cover, if (Lumen.material) 20.dp else 12.dp, Modifier.fillMaxWidth())
        Text(
            place.city.name, color = Lumen.colors.text, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun PhotoThumb(item: MediaItem, modifier: Modifier, onClick: () -> Unit) =
    Thumb(item, if (Lumen.material) 16.dp else 10.dp, modifier.pressable(onClick, pressedScale = 0.96f))

@Composable
private fun Thumb(item: MediaItem, corner: Dp, modifier: Modifier) =
    Box(modifier.aspectRatio(1f).clip(RoundedCornerShape(corner)).background(Lumen.colors.field)) { Cover(item) }

private val PanelWidth = 360.dp
/** The strip is a taste; Open has them all. */
private const val PhotosShown = 24
