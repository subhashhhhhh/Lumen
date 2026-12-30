package com.subhashh.lumen.ui.places

import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import com.subhashh.lumen.data.GridThumbnail
import com.subhashh.lumen.data.Place
import com.subhashh.lumen.ui.images.version
import com.subhashh.lumen.ui.theme.LocalDarkTheme
import com.subhashh.lumen.ui.theme.Lumen
import kotlin.math.asin
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Places drawn as one pin where they'd overlap: the most photographed one's cover, and all their photos counted. */
@Immutable
internal data class GlobePin(val x: Float, val y: Float, val places: List<Place>, val count: Int)

/** [places] as pins on a globe [radius] in size, centred at 0, 0: those on this side, joined when closer than [apart]. */
internal fun globePins(places: List<Place>, view: GlobeView, radius: Float, apart: Float): List<GlobePin> {
    val pins = ArrayList<GlobePin>()
    for (place in places) {
        val (x, y, near) = view.project(place.city.center)
        // At the very edge a pin would hang off the globe.
        if (near < 0.12f) continue
        val at = pins.indexOfFirst { hypot(it.x - x * radius, it.y - y * radius) < apart }
        if (at < 0) pins += GlobePin(x * radius, y * radius, listOf(place), place.count)
        else pins[at] = pins[at].let { it.copy(places = it.places + place, count = it.count + place.count) }
    }
    return pins.sortedBy { it.y }
}

/** What the globe last drew, for finding what a tap landed on. */
@Stable
internal class GlobeHits {
    var center = Offset.Zero
    var radius = 1f
    var pins: List<GlobePin> = emptyList()
    var reach = 0f

    fun at(tap: Offset): GlobePin? = pins.lastOrNull {
        kotlin.math.abs(center.x + it.x - tap.x) <= reach && kotlin.math.abs(center.y + it.y - tap.y) <= reach
    }
}

@Immutable
private data class GlobeColors(val sea: Color, val land: Color, val border: Color, val name: Color, val halo: Color)

private val DarkGlobe = GlobeColors(sea = Color(0xFF27324A), land = Color(0xFF3B3E46), border = Color(0xFF5A5F6B), name = Color(0xFFD5D8E0), halo = Color(0xFF23262E))
private val LightGlobe = GlobeColors(sea = Color(0xFF9DBDFF), land = Color(0xFFDFE5D6), border = Color(0xFFA9AFA2), name = Color(0xFF2B2E33), halo = Color(0xFFF7F9F2))

/**
 * The globe, with [places]' photos where they were taken. [place] says where it goes in the space
 * it's given: its middle and its radius when it's whole. [zoomable]: closer as [state] says, with
 * countries' and cities' names; otherwise always whole.
 */
@Composable
internal fun Globe(
    state: GlobeState,
    places: List<Place>,
    pin: Dp,
    counts: Boolean,
    modifier: Modifier = Modifier,
    selected: String? = null,
    zoomable: Boolean = false,
    hits: GlobeHits? = null,
    /** Grows out of the small globe and back into it. */
    flight: GlobeFlight? = null,
    place: DrawScope.(size: Size) -> Pair<Offset, Float> = { it.center() to it.minDimension / 2f },
) {
    val context = LocalContext.current
    val world by produceState(World.ready) { value = World.load(context) }
    val colors = if (LocalDarkTheme.current) DarkGlobe else LightGlobe
    val covers = rememberCovers(state, places)
    val material = Lumen.material
    val accent = Lumen.colors.accent
    val onAccent = Lumen.colors.onAccent
    val text = rememberTextMeasurer(cacheSize = 256)
    val drawing = remember { GlobeDrawing() }
    val shown by rememberUpdatedState(places)
    val origin = remember { arrayOf(Offset.Zero) }
    Canvas(modifier.onPlaced { origin[0] = it.positionInRoot() }) {
        val (middle, whole) = place(size)
        val full = GlobeSpot(middle, whole * if (zoomable) state.zoom else 1f, pin.toPx(), if (counts) 1f else 0f)
        val spot = if (flight?.flying != true) full else {
            // No small globe on screen to land in: it shrinks a little where it is, and fades.
            val small = flight.spot()?.let { it.copy(center = it.center - origin[0]) } ?: full.copy(radius = full.radius * 0.6f)
            between(small, full, flight.at)
        }
        val center = spot.center
        val r = spot.radius
        val zoom = r / whole
        val view = GlobeView(state.latitude, state.longitude)
        drawCircle(colors.sea, r, center)
        world?.let { w ->
            with(drawing) { map(if (r > DetailFrom.toPx()) w.detail else w.map, view, center, r, colors) }
            if (zoomable && zoom > 1.7f) names(w, view, center, r, zoom, colors, text, drawing)
        }
        val side = spot.pin
        val pins = globePins(shown, view, r, side * 0.95f)
        val edge = side * 0.75f
        for (p in pins) {
            val at = center + Offset(p.x, p.y)
            if (at.x < -edge || at.y < -edge || at.x > size.width + edge || at.y > size.height + edge) continue
            val on = selected != null && p.places.any { it.key == selected }
            val top = if (on) p.places.first { it.key == selected } else p.places.first()
            pin(
                at, if (on) side * 1.2f else side, covers[top.cover.version], if (on) accent else Color.White, material, drawing,
                count = p.count.takeIf { spot.counts > 0f }, countAlpha = spot.counts,
                badge = if (on || material) accent else Color.White, onBadge = if (on || material) onAccent else Color.Black, text = text,
                name = if (zoomable && zoom > 2.4f && p.places.size == 1) top.city.name else null, colors = colors,
            )
        }
        hits?.let {
            it.center = center
            it.radius = r
            it.pins = pins
            it.reach = side * 0.62f
        }
    }
}

private fun Size.center() = Offset(width / 2f, height / 2f)

/** Above this radius the sharper outlines are drawn. */
private val DetailFrom = 420.dp

/**
 * What drawing reuses from frame to frame. The map is drawn as triangles, turned here and handed over
 * in a few large batches: as country shapes, each redrawn from scratch, a frame took over 30 ms.
 */
private class GlobeDrawing {
    val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    val clip = Path()
    /** Where names already are this frame, so none cover each other. */
    val taken = ArrayList<Rect>()

    private val paint = Paint()
    private val points = FloatArray(BatchPoints * 2)
    private val shades = IntArray(BatchPoints)
    private val indices = ShortArray(BatchPoints * 6)
    private var used = 0
    private var indexed = 0
    private var shaded = false
    private var shade = 0
    /** One line's points on screen. */
    private val run = FloatArray(128)

    private fun flush(canvas: android.graphics.Canvas) {
        if (indexed > 0) {
            canvas.drawVertices(
                android.graphics.Canvas.VertexMode.TRIANGLES, used * 2, points, 0, null, 0,
                if (shaded) shades else null, 0, indices, 0, indexed, paint,
            )
        }
        used = 0
        indexed = 0
    }

    fun DrawScope.map(map: WorldMap, view: GlobeView, center: Offset, r: Float, colors: GlobeColors) {
        // How much of the globe the screen can show, as an angle from its middle.
        val far = hypot(maxOf(center.x, size.width - center.x), maxOf(center.y, size.height - center.y))
        val field = if (far >= r) HalfPi else asin(far / r)
        val canvas = drawContext.canvas.nativeCanvas
        shaded = false
        paint.color = colors.land.toArgb()
        for (piece in map.land) {
            val angle = kotlin.math.acos(view.near(piece.x, piece.y, piece.z).coerceIn(-1f, 1f))
            if (angle - piece.reach > field) continue
            land(canvas, piece, view, center, r, crosses = angle + piece.reach > HalfPi)
        }
        flush(canvas)
        shaded = true
        val line = colors.border.toArgb()
        if (line != shade) {
            shade = line
            // Across a line: clear, full, clear, so its edges are smooth.
            for (i in shades.indices) shades[i] = if (i % 3 == 1) line else line and 0xFFFFFF
        }
        for (piece in map.lines) {
            val angle = kotlin.math.acos(view.near(piece.x, piece.y, piece.z).coerceIn(-1f, 1f))
            if (angle - piece.reach > field) continue
            line(canvas, piece, view, center, r)
        }
        flush(canvas)
    }

    /** [crosses]: some of it may be on the far side, which is laid along the globe's edge. */
    private fun land(canvas: android.graphics.Canvas, piece: Piece, view: GlobeView, center: Offset, r: Float, crosses: Boolean) {
        val p = piece.points
        val triangles = piece.triangles ?: return
        if (used + p.size / 3 > BatchPoints || indexed + triangles.size > indices.size) flush(canvas)
        val first = used
        var at = used * 2
        for (i in p.indices step 3) {
            var x = view.x(p[i], p[i + 1])
            var y = view.y(p[i], p[i + 1], p[i + 2])
            if (crosses && view.near(p[i], p[i + 1], p[i + 2]) < 0f) {
                val out = 1f / hypot(x, y).coerceAtLeast(1e-4f)
                x *= out
                y *= out
            }
            points[at++] = center.x + x * r
            points[at++] = center.y + y * r
        }
        used += p.size / 3
        for (t in triangles) indices[indexed++] = (first + t).toShort()
    }

    private fun DrawScope.line(canvas: android.graphics.Canvas, piece: Piece, view: GlobeView, center: Offset, r: Float) {
        val p = piece.points
        // Points closer than this on screen add nothing.
        val step = 0.9f * density
        var n = 0
        for (i in p.indices step 3) {
            if (view.near(p[i], p[i + 1], p[i + 2]) < 0f) {
                stroke(canvas, n)
                n = 0
                continue
            }
            val x = center.x + view.x(p[i], p[i + 1]) * r
            val y = center.y + view.y(p[i], p[i + 1], p[i + 2]) * r
            if (n > 0 && i < p.size - 3 && kotlin.math.abs(x - run[n * 2 - 2]) < step && kotlin.math.abs(y - run[n * 2 - 1]) < step) continue
            run[n * 2] = x
            run[n * 2 + 1] = y
            n++
        }
        stroke(canvas, n)
    }

    /** The first [n] points of [run] as a thin ribbon. */
    private fun DrawScope.stroke(canvas: android.graphics.Canvas, n: Int) {
        if (n < 2) return
        if (used + n * 3 > BatchPoints || indexed + n * 12 > indices.size) flush(canvas)
        val half = 0.8f * density
        val first = used
        for (k in 0 until n) {
            val a = maxOf(k - 1, 0) * 2
            val b = minOf(k + 1, n - 1) * 2
            val dx = run[b] - run[a]
            val dy = run[b + 1] - run[a + 1]
            val length = hypot(dx, dy).coerceAtLeast(1e-3f)
            val nx = -dy / length * half
            val ny = dx / length * half
            val x = run[k * 2]
            val y = run[k * 2 + 1]
            val at = (first + k * 3) * 2
            points[at] = x - nx
            points[at + 1] = y - ny
            points[at + 2] = x
            points[at + 3] = y
            points[at + 4] = x + nx
            points[at + 5] = y + ny
        }
        used += n * 3
        for (k in 0 until n - 1) {
            val v = first + k * 3
            for (o in Ribbon) indices[indexed++] = (v + o).toShort()
        }
    }

    private companion object {
        const val BatchPoints = 30_000
        /** Between one point's three and the next's: two strips of two triangles. */
        val Ribbon = intArrayOf(0, 1, 3, 1, 4, 3, 1, 2, 4, 2, 5, 4)
    }
}

private const val HalfPi = (Math.PI / 2).toFloat()

/** Countries by size, then cities by people, as many as fit without touching. */
private fun DrawScope.names(
    world: World, view: GlobeView, center: Offset, r: Float, zoom: Float, colors: GlobeColors,
    text: androidx.compose.ui.text.TextMeasurer, drawing: GlobeDrawing,
) {
    val taken = drawing.taken
    taken.clear()
    val gap = 6.dp.roundToPx()
    val shadow = androidx.compose.ui.graphics.Shadow(colors.halo, Offset.Zero, 3f * density)
    val countryStyle = TextStyle(color = colors.name, fontSize = CountrySize, fontWeight = FontWeight.Medium, shadow = shadow)
    val cityStyle = TextStyle(color = colors.name.copy(alpha = 0.78f), fontSize = CitySize, shadow = shadow)
    // The closer, the smaller the countries and cities that are named.
    val smallest = 260f / (zoom * zoom)
    val people = 26_000_000f / (zoom * zoom)
    for (name in world.names) {
        if (if (name.country) name.size < smallest else zoom < 3.5f || name.size < people) continue
        if (view.near(name.x, name.y, name.z) < 0.35f) continue
        val x = center.x + view.x(name.x, name.y) * r
        val y = center.y + view.y(name.x, name.y, name.z) * r
        if (x < 0f || y < 0f || x > size.width || y > size.height) continue
        val layout = text.measure(name.text, if (name.country) countryStyle else cityStyle, maxLines = 1)
        val w = layout.size.width
        val h = layout.size.height
        val left = (x - w / 2f).roundToInt()
        val top = (y - h / 2f).roundToInt()
        val box = Rect(left - gap, top - gap / 2, left + w + gap, top + h + gap / 2)
        if (taken.any { Rect.intersects(it, box) }) continue
        taken += box
        drawText(layout, topLeft = Offset(left.toFloat(), top.toFloat()))
        if (taken.size >= 40) break
    }
}

private val CountrySize = androidx.compose.ui.unit.TextUnit(13f, androidx.compose.ui.unit.TextUnitType.Sp)
private val CitySize = androidx.compose.ui.unit.TextUnit(11f, androidx.compose.ui.unit.TextUnitType.Sp)

/** A photo in a rounded frame, with how many there are at its corner and, up close, the place's name under it. */
private fun DrawScope.pin(
    at: Offset, side: Float, cover: ImageBitmap?, frame: Color, material: Boolean, drawing: GlobeDrawing,
    count: Int?, countAlpha: Float, badge: Color, onBadge: Color, text: androidx.compose.ui.text.TextMeasurer, name: String?, colors: GlobeColors,
) {
    val canvas = drawContext.canvas.nativeCanvas
    val paint = drawing.pinPaint
    val left = at.x - side / 2f
    val top = at.y - side / 2f
    val corner = side * if (material) 0.32f else 0.24f
    val edge = maxOf(side / 20f, 2.dp.toPx())
    paint.color = frame.toArgb()
    paint.setShadowLayer(5.dp.toPx(), 0f, 2.dp.toPx(), 0x66000000)
    canvas.drawRoundRect(left, top, left + side, top + side, corner, corner, paint)
    paint.clearShadowLayer()
    if (cover != null) {
        val inner = side - edge * 2
        drawing.clip.rewind()
        drawing.clip.addRoundRect(
            androidx.compose.ui.geometry.RoundRect(left + edge, top + edge, left + edge + inner, top + edge + inner, corner - edge, corner - edge),
        )
        val square = minOf(cover.width, cover.height)
        clipPath(drawing.clip) {
            drawImage(
                cover,
                srcOffset = IntOffset((cover.width - square) / 2, (cover.height - square) / 2),
                srcSize = IntSize(square, square),
                dstOffset = IntOffset((left + edge).roundToInt(), (top + edge).roundToInt()),
                dstSize = IntSize(inner.roundToInt() + 1, inner.roundToInt() + 1),
            )
        }
    }
    if (count != null) {
        val label = text.measure(java.text.NumberFormat.getIntegerInstance().format(count), TextStyle(color = onBadge, fontSize = BadgeSize, fontWeight = FontWeight.SemiBold), maxLines = 1)
        val h = 22.dp.toPx()
        val w = maxOf(h, label.size.width + 12.dp.toPx())
        val x = left + side + 7.dp.toPx() - w
        val y = top - 8.dp.toPx()
        paint.color = badge.copy(alpha = countAlpha).toArgb()
        paint.setShadowLayer(2.dp.toPx(), 0f, 1.dp.toPx(), Color.Black.copy(alpha = 0.3f * countAlpha).toArgb())
        canvas.drawRoundRect(x, y, x + w, y + h, h / 2f, h / 2f, paint)
        paint.clearShadowLayer()
        drawText(label, alpha = countAlpha, topLeft = Offset(x + (w - label.size.width) / 2f, y + (h - label.size.height) / 2f))
    }
    if (name != null) {
        val shadow = androidx.compose.ui.graphics.Shadow(colors.halo, Offset.Zero, 3f * density)
        val label = text.measure(name, TextStyle(color = colors.name, fontSize = CountrySize, fontWeight = FontWeight.SemiBold, shadow = shadow), maxLines = 1)
        drawText(label, topLeft = Offset(at.x - label.size.width / 2f, top + side + 3.dp.toPx()))
    }
}

private val BadgeSize = androidx.compose.ui.unit.TextUnit(12f, androidx.compose.ui.unit.TextUnitType.Sp)

/** Each place's cover, small, by the photo's version; they appear as they load. */
@Composable
private fun rememberCovers(state: GlobeState, places: List<Place>): Map<String, ImageBitmap> {
    val context = LocalContext.current
    val covers = state.covers
    val wanted = places.take(MaxCovers).map { it.cover }
    LaunchedEffect(wanted.map { it.version }) {
        val loader = SingletonImageLoader.get(context)
        covers.keys.retainAll(wanted.mapTo(HashSet()) { it.version })
        for (item in wanted) {
            if (item.version in covers) continue
            val request = ImageRequest.Builder(context)
                .data(GridThumbnail(item, CoverPx))
                .size(PinPx, PinPx)
                .memoryCacheKey("pin:${item.version}")
                .build()
            (loader.execute(request) as? SuccessResult)?.let { covers[item.version] = it.image.toBitmap().asImageBitmap() }
        }
    }
    return covers
}

/** As Collections' covers are saved, so pins read what's already on disk. */
private const val CoverPx = 512
private const val PinPx = 224
/** Beyond this many places the rest are inside other pins, or show without a photo until zoomed in. */
private const val MaxCovers = 300
