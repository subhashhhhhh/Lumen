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
}
