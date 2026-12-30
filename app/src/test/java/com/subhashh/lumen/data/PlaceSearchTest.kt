package com.subhashh.lumen.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Plain JVM: which words find a place. Finding the photos is in [SearchIndexSearchTest]. */
class PlaceSearchTest {

    private fun city(name: String, region: String, country: String) = PlaceLookup.City(name, region, country, GeoPoint(0.0, 0.0))

    @Test
    fun foundByCityRegionAndCountry() {
        val words = city("Agra", "Uttar Pradesh", "IN").words
        assertTrue(words.containsAll(listOf("agra", "uttar", "pradesh", "india")))
    }

    @Test
    fun foundWithoutAccentsAndByShortNames() {
        assertTrue(city("Malmö", "Skåne", "SE").words.containsAll(listOf("malmö", "malmo", "skane")))
        assertTrue("usa" in city("Portland", "Oregon", "US").words)
        assertTrue("uk" in city("Bath", "England", "GB").words)
    }

    @Test
    fun placesMatchFromTheStartOnly() {
        assertEquals(4, SearchIndex.placeScore("goa", "goa"))
        assertEquals(3, SearchIndex.placeScore("pat", "patiala"))
        assertEquals(1, SearchIndex.placeScore("patialla", "patiala"))
        // Two letters, letters inside it, and a typo in a short word say nothing about a place.
        assertEquals(0, SearchIndex.placeScore("in", "india"))
        assertEquals(0, SearchIndex.placeScore("land", "portland"))
        assertEquals(0, SearchIndex.placeScore("aura", "agra"))
    }

    @Test
    fun namesAreKeptWhole() {
        val names = city("New York City", "New York", "US").names
        assertTrue(names.containsAll(listOf(listOf("new", "york", "city"), listOf("new", "york"), listOf("usa"))))
        assertTrue(listOf("new", "york", "city", "usa").all { it in city("New York City", "New York", "US").words })
        // No region: nothing, rather than an empty name that every search would match.
        assertTrue(city("Monaco", "", "MC").names.none { it.isEmpty() })
    }

    @Test
    fun datesAndKindsNeedNoLooking() {
        for (word in listOf("2022", "march", "videos", "screenshot", "favourites")) assertTrue(word, SearchIndex.isDateOrKind(word))
        for (word in listOf("flowers", "marching", "beach")) assertTrue(word, !SearchIndex.isDateOrKind(word))
    }

    private fun place(name: String, region: String, country: String, vararg ids: Long) =
        city(name, region, country) to ids.toSet()

    private val been = listOf(
        place("Agra", "Uttar Pradesh", "IN", 1, 2),
        place("Patiala", "Punjab", "IN", 3),
        place("New York City", "New York", "US", 4),
        place("Paris", "Île-de-France", "FR", 5),
    )

    private fun somewhere(query: String) = Places.somewhereIn(been, query)

    @Test
    fun somethingSomewhereIsSplit() {
        assertEquals(Places.Somewhere("flowers", setOf(1, 2)), somewhere("flowers in agra"))
        assertEquals(Places.Somewhere("flowers", setOf(1, 2)), somewhere("Agra flowers"))
        assertEquals(Places.Somewhere("my cat's bed", setOf(3)), somewhere("my cat's bed in Patiala"))
        assertEquals(Places.Somewhere("beach", setOf(1, 2, 3)), somewhere("beach in India"))
        assertEquals(Places.Somewhere("taxi", setOf(4)), somewhere("taxi in the USA"))
        assertEquals(Places.Somewhere("cats", setOf(4)), somewhere("cats in new york"))
        assertEquals(Places.Somewhere("cats", setOf(1, 2)), somewhere("cats in uttar pradesh"))
        assertEquals(Places.Somewhere("paris poster", setOf(1, 2)), somewhere("paris poster in agra"))
    }

    @Test
    fun otherSearchesAreLeftWhole() {
        // Nothing to look for in the pictures: the index has it all.
        for (query in listOf("", "agra", "in agra", "agra 2022", "videos in agra", "photos from india")) assertEquals(query, null, somewhere(query))
        // Not a place, or not one written out.
        for (query in listOf("flowers", "flowers in agr", "new car", "flowers in london")) assertEquals(query, null, somewhere(query))
    }
}
