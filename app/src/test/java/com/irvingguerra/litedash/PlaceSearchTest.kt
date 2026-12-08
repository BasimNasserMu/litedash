package com.irvingguerra.litedash

import com.irvingguerra.litedash.feature.map.FIT_MAX_ZOOM
import com.irvingguerra.litedash.feature.map.FIT_MIN_ZOOM
import com.irvingguerra.litedash.feature.map.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceSearchTest {
    @Test
    fun plainCoordinatesAreAPointWithoutName() {
        val g = parseGeo("19.41,-99.16")!!
        assertNull(g.query)
        assertEquals(19.41, g.place!!.lat, 1e-9)
        assertEquals(-99.16, g.place!!.lon, 1e-9)
        assertEquals("", g.place!!.name)
    }

    @Test
    fun coordinatesInsideQueryKeepTheirName() {
        val g = parseGeo("0,0?q=19.41,-99.16(Plaza)")!!
        assertEquals("Plaza", g.place!!.name)
        assertEquals(19.41, g.place!!.lat, 1e-9)
        assertEquals(-99.16, g.place!!.lon, 1e-9)
    }

    @Test
    fun anAddressIsSearchedAndAnEncodedAmpersandStaysInIt() {
        assertEquals("Av. Insurgentes&100", parseGeo("0,0?q=Av.+Insurgentes%26100")!!.query)
        assertEquals("Café Roma", parseGeo("0,0?z=12&q=Caf%C3%A9%20Roma")!!.query)
    }

    @Test
    fun nothingUsefulIsNull() {
        assertNull(parseGeo("0,0"))
        assertNull(parseGeo(""))
        assertNull(parseGeo("abc"))
        assertNull(parseGeo("0,0?q="))
    }

    @Test
    fun outOfRangeCoordinatesAreNotAPlace() {
        assertNull(parseGeo("91,10"))
        assertNull(parseGeo("10,181"))
        // Dentro de q, fuera de rango no es un punto: queda como texto que buscar.
        assertEquals("95,10", parseGeo("0,0?q=95,10")!!.query)
    }

    @Test
    fun aLongQueryIsCut() {
        assertEquals(QUERY_MAX, parseGeo("0,0?q=" + "a".repeat(500))!!.query!!.length)
    }

    @Test
    fun placesRoundTripAndBadEntriesAreSkipped() {
        val list = listOf(pointHit("Casa", 19.4, -99.1), pointHit("Oficina", 20.6, -103.3))
        val back = placesFromJson(placesToJson(list))
        assertEquals(listOf("Casa", "Oficina"), back.map { it.name })
        assertEquals(20.6, back[1].lat, 1e-9)
        assertEquals(emptyList<Any>(), placesFromJson("no es json"))
        assertEquals(emptyList<Any>(), placesFromJson(null))
        assertEquals(1, placesFromJson("""[{"name":"sin lugar"},{"name":"bien","lat":1,"lon":2}]""").size)
    }

    @Test
    fun samePlaceIsByNameAndDistance() {
        assertTrue(samePlace(pointHit("Casa", 19.4, -99.1), pointHit("casa", 19.4005, -99.1)))
        assertTrue(!samePlace(pointHit("Casa", 19.4, -99.1), pointHit("Casa", 19.41, -99.1)))
        assertTrue(!samePlace(pointHit("Casa", 19.4, -99.1), pointHit("Trabajo", 19.4, -99.1)))
    }

    @Test
    fun foldTextKeepsTheLength() {
        assertEquals("mexico", foldText("México"))
        assertEquals("Ñandú".length, foldText("Ñandú").length)
        assertEquals("nandu", foldText("Ñandú"))
    }

    @Test
    fun aRouteOfOneSpotDoesNotZoomForever() {
        val route = Route(intArrayOf(19_410_000, -99_160_000, 19_410_000, -99_160_000), 0.0, 0.0, "")
        val fit = routeFit(route, 400f, 300f, 2f)
        assertTrue(fit.exact.isFinite())
        assertTrue(fit.exact in FIT_MIN_ZOOM.toDouble()..FIT_MAX_ZOOM.toDouble())
        assertEquals(19.41, fit.lat, 1e-9)
        assertEquals(-99.16, fit.lon, 1e-9)
    }
}
