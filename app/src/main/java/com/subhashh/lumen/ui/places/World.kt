package com.subhashh.lumen.ui.places

import android.content.Context
import com.subhashh.lumen.data.GeoPoint
import com.subhashh.lumen.data.Place
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.util.Locale
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Part of the world, as points on a ball one unit in radius: x, y, z, x, y, z… Land has [triangles]
 * between them, by point; a border or coast is a line from each to the next.
 */
internal class Piece(val points: FloatArray, val triangles: ShortArray?) {
    /** Where its middle is, and how far it reaches from there (radians), to skip what's out of view. */
    val x: Float
    val y: Float
    val z: Float
    val reach: Float

    init {
        var sx = 0f
        var sy = 0f
        var sz = 0f
        for (i in points.indices step 3) {
            sx += points[i]
            sy += points[i + 1]
            sz += points[i + 2]
        }
        val length = sqrt(sx * sx + sy * sy + sz * sz).coerceAtLeast(1e-6f)
        x = sx / length
        y = sy / length
        z = sz / length
        var nearest = 1f
        for (i in points.indices step 3) nearest = minOf(nearest, points[i] * x + points[i + 1] * y + points[i + 2] * z)
        reach = acos(nearest.coerceIn(-1f, 1f))
    }
}

/** The world at one sharpness. */
internal class WorldMap(val land: List<Piece>, val lines: List<Piece>)

/** A name written on the globe once it's close enough: a country ([country]) or a big city. */
internal class WorldName(val text: String, val country: Boolean, val x: Float, val y: Float, val z: Float, val size: Float)

/** The world the globe shows, bundled with the app (see tools/places): drawing it never goes online. */
internal class World(val map: WorldMap, val detail: WorldMap, val names: List<WorldName>) {
    companion object {
        @Volatile private var loaded: World? = null
        private var language: Locale? = null

        val ready: World? get() = loaded?.takeIf { language == Locale.getDefault() }

        suspend fun load(context: Context): World = ready ?: withContext(Dispatchers.IO) {
            val locale = Locale.getDefault()
            World(map(context, "globe.bin"), map(context, "globe-detail.bin"), names(context)).also {
                language = locale
                loaded = it
            }
        }

        private fun map(context: Context, file: String): WorldMap =
            DataInputStream(context.assets.open(file).buffered(1 shl 16)).use { data ->
                fun points() = FloatArray(data.readShort() * 3).also { points ->
                    for (i in points.indices step 3) {
                        val lon = Math.toRadians(data.readShort() / 100.0)
                        val lat = Math.toRadians(data.readShort() / 100.0)
                        points[i] = (cos(lat) * cos(lon)).toFloat()
                        points[i + 1] = (cos(lat) * sin(lon)).toFloat()
                        points[i + 2] = sin(lat).toFloat()
                    }
                }
                WorldMap(
                    land = List(data.readShort().toInt()) { val points = points(); Piece(points, ShortArray(data.readShort().toInt()) { data.readShort() }) },
                    lines = List(data.readShort().toInt()) { Piece(points(), null) },
                )
            }

        private fun names(context: Context): List<WorldName> =
            context.assets.open("globe-names.tsv").bufferedReader().useLines { lines ->
                lines.map { line ->
                    val f = line.split('\t')
                    val country = f[0] == "C"
                    val lat = Math.toRadians(f[2].toDouble())
                    val lon = Math.toRadians(f[3].toDouble())
                    WorldName(
                        if (country) Locale("", f[1]).displayCountry else f[1], country,
                        (cos(lat) * cos(lon)).toFloat(), (cos(lat) * sin(lon)).toFloat(), sin(lat).toFloat(), f[4].toFloat(),
                    )
                }.toList()
            }
    }
}

/** The globe seen from straight above a point: where the world's points fall on a disc one unit in radius. */
internal class GlobeView(latitude: Double, longitude: Double) {
    constructor(center: GeoPoint) : this(center.latitude, center.longitude)

    private val sinLat = sin(Math.toRadians(latitude)).toFloat()
    private val cosLat = cos(Math.toRadians(latitude)).toFloat()
    private val sinLon = sin(Math.toRadians(longitude)).toFloat()
    private val cosLon = cos(Math.toRadians(longitude)).toFloat()

    /** To the right. */
    fun x(px: Float, py: Float): Float = -sinLon * px + cosLon * py

    /** Down. */
    fun y(px: Float, py: Float, pz: Float): Float = sinLat * (cosLon * px + sinLon * py) - cosLat * pz

    /** Towards the viewer: 1 in the middle, 0 at the edge, below it on the far side. */
    fun near(px: Float, py: Float, pz: Float): Float = cosLat * (cosLon * px + sinLon * py) + sinLat * pz

    fun project(p: GeoPoint): Triple<Float, Float, Float> {
        val lat = Math.toRadians(p.latitude)
        val lon = Math.toRadians(p.longitude)
        val px = (cos(lat) * cos(lon)).toFloat()
        val py = (cos(lat) * sin(lon)).toFloat()
        val pz = sin(lat).toFloat()
        return Triple(x(px, py), y(px, py, pz), near(px, py, pz))
    }
}

/** The side of the globe with the most photos on it, kept off the poles. */
internal fun globeCenter(places: List<Place>): GeoPoint = middleOf(places).let { it.copy(latitude = it.latitude.coerceIn(-35.0, 35.0)) }

/** The middle of [places], leaning towards those with more photos. */
internal fun middleOf(places: List<Place>): GeoPoint {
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
    return GeoPoint(Math.toDegrees(asin(z / length)), Math.toDegrees(atan2(y, x)))
}
