package com.subhashh.lumen.ui.places

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subhashh.lumen.data.GeoPoint
import com.subhashh.lumen.data.MediaItem
import com.subhashh.lumen.data.Place
import com.subhashh.lumen.ui.collections.Cover
import com.subhashh.lumen.ui.theme.LocalDarkTheme
import com.subhashh.lumen.ui.theme.Lumen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** Countries' outlines, bundled (assets/globe.bin, see tools/places): drawing the globe never goes online. */
internal object World {
    @Volatile private var outlines: List<FloatArray>? = null

    /** Each outline as longitude, latitude, longitude… in radians. */
    suspend fun outlines(context: Context): List<FloatArray> = outlines ?: withContext(Dispatchers.IO) {
        DataInputStream(context.assets.open("globe.bin").buffered()).use { file ->
            List(file.readShort().toInt()) {
                FloatArray(file.readShort() * 2) { Math.toRadians(file.readShort() / 100.0).toFloat() }
            }
        }
    }.also { outlines = it }
}

/** The globe seen from straight above [center]: where a point falls on a disc one unit in radius. */
internal class GlobeView(center: GeoPoint) {
    private val lon = Math.toRadians(center.longitude).toFloat()
    private val sinLat = sin(Math.toRadians(center.latitude)).toFloat()
    private val cosLat = cos(Math.toRadians(center.latitude)).toFloat()

    /** Right, down, and towards the viewer: below 0 it's on the far side. */
    inline fun <T> project(longitude: Float, latitude: Float, use: (x: Float, y: Float, near: Float) -> T): T {
        val turn = longitude - lon
        val s = sin(latitude)
        val c = cos(latitude)
        val ahead = c * cos(turn)
        return use(c * sin(turn), sinLat * ahead - cosLat * s, sinLat * s + cosLat * ahead)
    }

    fun project(p: GeoPoint): Triple<Float, Float, Float> =
        project(Math.toRadians(p.longitude).toFloat(), Math.toRadians(p.latitude).toFloat()) { x, y, near -> Triple(x, y, near) }
}

/** Places drawn as one pin where they'd overlap: the most photographed one's cover, and all their photos counted. */
@Immutable
internal data class GlobePin(val x: Float, val y: Float, val cover: MediaItem, val count: Int)

/**
 * [places] as pins on a globe [radius] in size, centred at 0, 0: those on this side, joined when
 * closer than [apart]. All three in the same unit.
 */
internal fun globePins(places: List<Place>, view: GlobeView, radius: Float, apart: Float): List<GlobePin> {
    val pins = ArrayList<GlobePin>()
    for (place in places) {
        val (x, y, near) = view.project(place.city.center)
        // At the very edge a pin would hang off the globe.
        if (near < 0.2f) continue
        val at = pins.indexOfFirst { hypot(it.x - x * radius, it.y - y * radius) < apart }
        if (at < 0) pins += GlobePin(x * radius, y * radius, place.cover, place.count)
        else pins[at] = pins[at].copy(count = pins[at].count + place.count)
    }
    return pins.sortedBy { it.y }
}

/** The side of the globe with the most photos on it, kept off the poles. */
internal fun globeCenter(places: List<Place>): GeoPoint {
    var x = 0.0
    var y = 0.0
    var z = 0.0
    for (p in places) {
        val lat = Math.toRadians(p.city.center.latitude)
        val lon = Math.toRadians(p.city.center.longitude)
        // Not in step with the count: thousands of photos at home shouldn't hide every trip.
        val weight = sqrt(p.count.toDouble())
        x += weight * cos(lat) * cos(lon)
        y += weight * cos(lat) * sin(lon)
        z += weight * sin(lat)
    }
    val length = sqrt(x * x + y * y + z * z)
    if (length < 1e-6) return GeoPoint(34.0, 5.0)
    return GeoPoint(Math.toDegrees(asin(z / length)).coerceIn(-35.0, 35.0), Math.toDegrees(atan2(y, x)))
}

@Immutable
private data class GlobeColors(val sea: Color, val land: Color, val border: Color)

private val DarkGlobe = GlobeColors(sea = Color(0xFF27324A), land = Color(0xFF3B3E46), border = Color(0xFF50545F))
private val LightGlobe = GlobeColors(sea = Color(0xFF9DBDFF), land = Color(0xFFDFE5D6), border = Color(0xFFA9AFA2))

/**
 * A still globe with [places]' photos where they were taken, [radius] in size with its middle
 * [centerY] from the top; it may run off the edges. Pins are [pin] wide, with a count when [counts].
 */
@Composable
internal fun Globe(places: List<Place>, radius: Dp, centerY: Dp, pin: Dp, counts: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val outlines by produceState(emptyList<FloatArray>()) { value = World.outlines(context) }
    val view = remember(places) { GlobeView(globeCenter(places)) }
    val colors = if (LocalDarkTheme.current) DarkGlobe else LightGlobe
    BoxWithConstraints(modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().drawWithCache {
                val r = radius.toPx()
                val center = Offset(size.width / 2f, centerY.toPx())
                val disc = Path().apply { addOval(androidx.compose.ui.geometry.Rect(center, r)) }
                val land = Path()
                for (outline in outlines) land.addOutline(outline, view, center, r)
                val border = Stroke(0.6.dp.toPx())
                onDrawBehind {
                    drawCircle(colors.sea, r, center)
                    clipPath(disc) {
                        drawPath(land, colors.land)
                        drawPath(land, colors.border, style = border)
                    }
                }
            },
        )
        val width = maxWidth
        val height = maxHeight
        val pins = remember(places, view, radius, pin) { globePins(places, view, radius.value, pin.value * 0.95f) }
        for (p in pins) {
            val x = width / 2 + p.x.dp
            val y = centerY + p.y.dp
            // Only whole ones: a card shows part of the globe, not half a photo at its edge.
            val margin = pin / 2 + if (counts) 9.dp else 2.dp
            if (x < margin || x > width - margin || y < margin || y > height - margin) continue
            Pin(p, pin, counts, Modifier.offset(x - pin / 2, y - pin / 2))
        }
    }
}

/** Adds a country, if any of it is on this side. What's beyond the edge is laid along it. */
private fun Path.addOutline(outline: FloatArray, view: GlobeView, center: Offset, r: Float) {
    var seen = false
    for (i in outline.indices step 2) if (view.project(outline[i], outline[i + 1]) { _, _, near -> near > 0f }) {
        seen = true
        break
    }
    if (!seen) return
    for (i in outline.indices step 2) view.project(outline[i], outline[i + 1]) { x, y, near ->
        val out = if (near >= 0f) 1f else 1.01f / hypot(x, y).coerceAtLeast(1e-4f)
        val px = center.x + x * out * r
        val py = center.y + y * out * r
        if (i == 0) moveTo(px, py) else lineTo(px, py)
    }
    close()
}

@Composable
private fun Pin(pin: GlobePin, side: Dp, count: Boolean, modifier: Modifier) {
    val material = Lumen.material
    val corner = side * if (material) 0.32f else 0.24f
    val edge = (side / 20).coerceAtLeast(2.dp)
    Box(modifier.size(side)) {
        Box(
            Modifier
                .fillMaxSize()
                .shadow(4.dp, RoundedCornerShape(corner))
                .background(Color.White)
                .padding(edge)
                .clip(RoundedCornerShape(corner - edge)),
        ) { Cover(pin.cover) }
        if (count) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(7.dp, (-8).dp)
                    .shadow(2.dp, CircleShape)
                    .background(if (material) Lumen.colors.accent else Color.White)
                    .height(22.dp)
                    .defaultMinSize(minWidth = 22.dp)
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    remember(pin.count) { java.text.NumberFormat.getIntegerInstance().format(pin.count) },
                    color = if (material) Lumen.colors.onAccent else Color.Black,
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}
