package com.subhashh.lumen.data

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class PlacesTest {

    private val context get() = RuntimeEnvironment.getApplication()
    private lateinit var store: PlaceStore

    private fun resetSingleton() {
        val field = PlaceStore::class.java.getDeclaredField("open").apply { isAccessible = true }
        (field.get(null) as PlaceStore?)?.close()
        field.set(null, null)
    }

    @Before
    fun open() {
        resetSingleton()
        store = PlaceStore.of(context)
    }

    @After
    fun close() = resetSingleton()

    private fun cityAt(lat: Double, lon: Double) = runBlocking {
        val p = GeoPoint(lat, lon)
        PlaceLookup.cities(context, listOf(p))[p]
    }

    @Test
    fun suburbsCountAsTheirCity() {
        assertEquals("Paris", cityAt(48.8049, 2.1204)?.name) // Versailles
        assertEquals("Berlin", cityAt(52.4983, 13.4066)?.name) // Kreuzberg
        assertEquals("Delhi", cityAt(28.6358, 77.2245)?.name) // New Delhi
    }

    @Test
    fun neighbouringCitiesStayApart() {
        assertEquals("Noida", cityAt(28.58, 77.33)?.name)
        assertEquals("Haarlem", cityAt(52.3808, 4.6368)?.name)
    }

    @Test
    fun namesAreSpelledAsPeopleWriteThem() {
        assertEquals("Patiala", cityAt(30.34, 76.38)?.name)
        assertEquals("Zürich", cityAt(47.37, 8.54)?.name)
    }

    @Test
    fun openSeaIsNoPlace() = assertNull(cityAt(30.0, -45.0))

    @Test
    fun storeKeepsItemsWithoutALocation() {
        store.put(mapOf(1L to PlaceStore.Entry(10, GeoPoint(48.85, 2.35)), 2L to PlaceStore.Entry(20, null)))
        assertEquals(PlaceStore.Entry(10, GeoPoint(48.85, 2.35)), store.all()[1])
        assertEquals(PlaceStore.Entry(20, null), store.all()[2])
        store.put(mapOf(1L to PlaceStore.Entry(11, null)))
        assertEquals(PlaceStore.Entry(11, null), store.all()[1])
    }

    @Test
    fun pruneDropsOnlyWhatIsGone() {
        store.put((1L..3L).associateWith { PlaceStore.Entry(1, null) })
        Places.prune(context, setOf(1, 3))
        assertEquals(setOf(1L, 3L), store.all().keys)
    }

    @Test
    fun groupsByCityMostPhotosFirst() = runBlocking {
        store.put(
            mapOf(
                1L to PlaceStore.Entry(1, GeoPoint(48.8566, 2.3522)),
                2L to PlaceStore.Entry(1, GeoPoint(48.8049, 2.1204)),
                3L to PlaceStore.Entry(1, GeoPoint(45.4408, 12.3155)),
                4L to PlaceStore.Entry(1, null),
            ),
        )
        // 5 has never been read. Paris's newest is a video, which isn't the cover while there's a photo.
        val places = Places.of(context, listOf(media(1), media(2, name = "clip.mp4"), media(3), media(4), media(5)))
        assertEquals(listOf("Paris", "Venice"), places.map { it.city.name })
        assertEquals(setOf(1L, 2L), places[0].mediaIds)
        assertEquals(1L, places[0].cover.id)
        assertTrue(CollectionKeys.isPlace(places[0].key))
    }

    @Test
    fun nothingIsRememberedWithoutThePermission() = runBlocking {
        Places.read(context, listOf(media(1))) {}
        assertTrue(store.all().isEmpty())
    }
}
