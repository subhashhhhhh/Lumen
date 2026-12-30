package com.subhashh.lumen.data

import android.content.Context
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** A city and the photos taken there: a card in Collections → Places, and a page of its own. */
@Immutable
data class Place(
    val city: PlaceLookup.City,
    /** The newest photo; a video only when there's no photo. */
    val cover: MediaItem,
    val mediaIds: Set<Long>,
) {
    val key: String get() = CollectionKeys.place(city.key)
    val count: Int get() = mediaIds.size
}

/** Finds where the library's photos were taken, on the phone: from the files, and a bundled list of towns. */
object Places {

    /**
     * Reads the locations of items [PlaceStore] hasn't seen in this version, newest first, saving as
     * it goes; [onSaved] after each batch. Without the permission Android hides every location, so
     * nothing is read then: it would be remembered as "taken nowhere".
     */
    suspend fun read(context: Context, items: List<MediaItem>, onSaved: suspend () -> Unit) = withContext(Dispatchers.IO) {
        if (!MediaDetailsLoader.canReadLocation(context)) return@withContext
        val store = PlaceStore.of(context)
        val known = store.all()
        val waiting = items.filter { known[it.id]?.modified != it.modified }.sortedByDescending { it.takenAt }
        for (batch in waiting.chunked(BatchSize)) {
            ensureActive()
            val found = batch.chunked((BatchSize + Readers - 1) / Readers).map { part ->
                async { part.map { it.id to PlaceStore.Entry(it.modified, locationOf(context, it)) } }
            }.awaitAll().flatten().toMap()
            store.put(found)
            if (found.values.any { it.point != null } || batch.any { known[it.id]?.point != null }) onSaved()
        }
    }

    private fun locationOf(context: Context, item: MediaItem): GeoPoint? = try {
        MediaDetailsLoader.location(context, item)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // Gone meanwhile, or not a file Android can read: no location, until it changes.
        null
    }

    /** Lets go of items that are no longer on the phone; [present] is everything that is, the trash included. */
    fun prune(context: Context, present: Set<Long>) {
        val store = PlaceStore.of(context)
        val gone = store.all().keys.filterNot(present::contains)
        if (gone.isNotEmpty()) store.remove(gone)
    }

    /** [library]'s items by city, the most photographed first. */
    suspend fun of(context: Context, library: List<MediaItem>): List<Place> {
        val points = withContext(Dispatchers.IO) { PlaceStore.of(context).all() }
        val located = library.mapNotNull { item -> points[item.id]?.point?.let { item to it } }
        if (located.isEmpty()) return emptyList()
        val cities = PlaceLookup.cities(context, located.mapTo(HashSet()) { it.second })
        return withContext(Dispatchers.Default) { group(located.mapNotNull { (item, point) -> cities[point]?.let { item to it } }) }
    }

    internal fun group(items: List<Pair<MediaItem, PlaceLookup.City>>): List<Place> =
        items.groupBy({ it.second }, { it.first })
            .map { (city, there) ->
                Place(city, (there.filterNot { it.isVideo }.ifEmpty { there }).maxBy { it.takenAt }, there.mapTo(HashSet()) { it.id })
            }
            .sortedWith(compareByDescending<Place> { it.count }.thenByDescending { it.cover.takenAt })

    /** Those whose city, region or country [query] names, every word of it; in [places]' order. */
    fun matching(places: List<Place>, query: String): List<Place> {
        val terms = SearchIndex.terms(query)
        if (terms.isEmpty()) return emptyList()
        return places.filter { place ->
            val words = place.city.words
            terms.all { term -> words.any { SearchIndex.placeScore(term, it) > 0 } }
        }
    }

    /** A search for something somewhere ("flowers in Agra"): the [rest] of it, and the photos taken there. */
    data class Somewhere(val rest: String, val mediaIds: Set<Long>)

    /**
     * [query] split into a place and what's looked for there; null when it names none of [places], or
     * nothing besides one that needs looking for in the pictures ("Agra", "Agra 2022", "videos in Agra").
     * The place has to be written out: half a word is still being typed, and "new" isn't New York.
     */
    fun somewhere(places: List<Place>, query: String): Somewhere? = somewhereIn(places.map { it.city to it.mediaIds }, query)

    internal fun somewhereIn(places: List<Pair<PlaceLookup.City, Set<Long>>>, query: String): Somewhere? {
        // Each word, with which of the query's own (as typed, "cat's") it came from.
        val typed = query.trim().split(Regex("\\s+"))
        val words = typed.flatMapIndexed { at, word -> SearchIndex.terms(word).map { it to at } }
        var start = 0
        var length = 0
        val there = HashSet<Long>()
        for ((city, ids) in places) for (name in city.names) for (at in words.indices) {
            val n = name.indices.takeWhile { at + it < words.size && words[at + it].first == name[it] }.size
            // All of it, or its first words ("New York" for New York City).
            if (n < name.size && n < 2) continue
            if (n < length) continue
            if (n > length || at != start) {
                // The longest name wins, and the last of equals: "a paris poster in agra".
                if (n == length && at < start) continue
                there.clear()
                start = at
                length = n
            }
            there += ids
        }
        if (length == 0) return null
        val from = words[start].second
        val to = words[start + length - 1].second
        var before = typed.take(from)
        if (before.lastOrNull()?.lowercase() == "the") before = before.dropLast(1)
        if (before.lastOrNull()?.lowercase() in SearchIndex.PlaceJoiners) before = before.dropLast(1)
        val rest = (before + typed.drop(to + 1)).joinToString(" ").trim(' ', ',')
        if (SearchIndex.terms(rest).all(SearchIndex::isDateOrKind)) return null
        return Somewhere(rest, there)
    }

    /** What to find each photo by, for [SearchIndex.withPlaces]. */
    fun words(places: List<Place>): Map<Long, Collection<String>> = buildMap {
        for (place in places) {
            val words = place.city.words
            for (id in place.mediaIds) put(id, words)
        }
    }

    private const val BatchSize = 120
    /** At once: more wouldn't be faster, and the grid's own reading goes on meanwhile. */
    private const val Readers = 3
}
