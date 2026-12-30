package com.subhashh.lumen.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * Offline reverse geocoding: nearest town of 5,000+ people from a bundled GeoNames table
 * (assets/places.tsv, see tools/places). No network, so photo locations never leave the device.
 */
object PlaceLookup {

    private class Table(
        val lat: FloatArray,
        val lon: FloatArray,
        val name: Array<String>,
        val region: IntArray,
        val country: Array<String>,
        /** For a suburb, the row of its city; -1 for a place of its own. */
        val city: IntArray,
        val regions: Array<String>,
    )

    /** A city or town photos are grouped by: a suburb's photos count as its city's. */
    data class City(val name: String, val region: String, val countryCode: String, val center: GeoPoint) {
        /** Stays the same when the table is rebuilt, unlike a row number. */
        val key: String get() = "$countryCode|$region|$name"
        val country: String get() = Locale("", countryCode).displayCountry
        /** "Quebec, Canada". */
        val area: String get() = listOf(region, country).filter { it.isNotBlank() && it != name }.distinct().joinToString(", ")

        /** Its name, region and country (in the phone's language and in English), with and without accents, each as its words. */
        val names: Set<List<String>> by lazy {
            listOf(name, region, country, Locale("", countryCode).getDisplayCountry(Locale.ENGLISH), ShortCountries[countryCode].orEmpty())
                .flatMapTo(LinkedHashSet()) { listOf(SearchIndex.terms(it), SearchIndex.terms(Accents.replace(Normalizer.normalize(it, Normalizer.Form.NFD), ""))) }
                .filterTo(LinkedHashSet()) { it.isNotEmpty() }
        }

        /** What it can be searched by. */
        val words: Set<String> by lazy { names.flatMapTo(LinkedHashSet()) { it } }
    }

    private val Accents = Regex("\\p{Mn}+")
    /** What people type instead of the country's name. */
    private val ShortCountries = mapOf("US" to "USA", "GB" to "UK", "AE" to "UAE")

    private val mutex = Mutex()
    private var table: Table? = null

    /** "Repalle, Andhra Pradesh, India"; just region and country when no town is close. */
    suspend fun describe(context: Context, point: GeoPoint): String? {
        val t = load(context)
        val (best, km) = nearest(t, point) ?: return null
        if (km > MaxDistanceKm) return null
        val country = Locale("", t.country[best]).displayCountry
        val region = t.regions[t.region[best]]
        val parts = if (km <= TownRadiusKm) listOf(t.name[best], region, country) else listOf(region, country)
        return parts.filter { it.isNotBlank() }.distinct().joinToString(", ")
    }

    /** The city each of [points] is in; none for one far from any town. Off the main thread: it's a long table. */
    suspend fun cities(context: Context, points: Collection<GeoPoint>): Map<GeoPoint, City> {
        val t = load(context)
        return withContext(Dispatchers.Default) {
            // Photos taken around one spot (about a kilometre) share an answer.
            val spots = HashMap<Pair<Int, Int>, Int>()
            val cities = HashMap<Int, City>()
            buildMap {
                for (p in points) {
                    ensureActive()
                    val spot = (p.latitude * 100).roundToInt() to (p.longitude * 100).roundToInt()
                    val at = spots.getOrPut(spot) {
                        val (row, km) = nearest(t, p) ?: return@getOrPut -1
                        if (km > CityRadiusKm) -1 else t.city[row].takeIf { it >= 0 } ?: row
                    }
                    if (at < 0) continue
                    put(p, cities.getOrPut(at) {
                        City(t.name[at], t.regions[t.region[at]], t.country[at], GeoPoint(t.lat[at].toDouble(), t.lon[at].toDouble()))
                    })
                }
            }
        }
    }

    /** The closest town's row, and how many kilometres away it is. */
    private fun nearest(t: Table, point: GeoPoint): Pair<Int, Float>? {
        val cosLat = cos(Math.toRadians(point.latitude)).toFloat()
        val lat = point.latitude.toFloat()
        val lon = point.longitude.toFloat()
        var best = -1
        var bestDistance = Float.MAX_VALUE
        for (i in t.lat.indices) {
            val dLat = t.lat[i] - lat
            var dLon = t.lon[i] - lon
            if (dLon > 180f) dLon -= 360f else if (dLon < -180f) dLon += 360f
            dLon *= cosLat
            val d = dLat * dLat + dLon * dLon
            if (d < bestDistance) {
                bestDistance = d
                best = i
            }
        }
        return if (best < 0) null else best to kotlin.math.sqrt(bestDistance) * KmPerDegree
    }

    private suspend fun load(context: Context): Table = mutex.withLock {
        table ?: withContext(Dispatchers.IO) { parse(context) }.also { table = it }
    }

    private fun parse(context: Context): Table =
        context.assets.open("places.tsv").bufferedReader().useLines { lines ->
            val it = lines.iterator()
            val (regionCount, placeCount) = it.next().split('\t').map(String::toInt)
            val regions = Array(regionCount) { _ -> it.next() }
            val lat = FloatArray(placeCount)
            val lon = FloatArray(placeCount)
            val name = arrayOfNulls<String>(placeCount)
            val region = IntArray(placeCount)
            val country = arrayOfNulls<String>(placeCount)
            val city = IntArray(placeCount)
            for (i in 0 until placeCount) {
                val f = it.next().split('\t')
                lat[i] = f[0].toFloat()
                lon[i] = f[1].toFloat()
                name[i] = f[2]
                region[i] = f[3].toInt()
                country[i] = f[4]
                city[i] = f.getOrNull(5)?.toInt() ?: -1
            }
            @Suppress("UNCHECKED_CAST")
            Table(lat, lon, name as Array<String>, region, country as Array<String>, city, regions)
        }

    private const val KmPerDegree = 111.2f

    /** Beyond this, name the region rather than a town the photo wasn't really in. */
    private const val TownRadiusKm = 25f

    /** A park or a stretch of road is grouped with a town this far off at most. */
    private const val CityRadiusKm = 60f

    /** Open sea or remote areas: no name at all. */
    private const val MaxDistanceKm = 300f
}
