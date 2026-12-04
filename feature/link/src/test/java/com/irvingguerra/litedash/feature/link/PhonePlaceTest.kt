package com.irvingguerra.litedash.feature.link

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** `place` y `turn` del celular (PROTOCOLO_LINK.md §5l y §5m). */
class PhonePlaceTest {
    private val id = "0123456789abcdef0123456789abcdef"

    @Test
    fun aPointKeepsNameAndAddress() {
        val p = PhonePlace.parse(JSONObject("""{"id":"$id","name":" Café ","address":"Reforma 1","lat":19.43,"lon":-99.13}"""))!!
        assertEquals("Café", p.name)
        assertEquals("Reforma 1", p.address)
        assertEquals(19.43, p.lat!!, 0.0)
        assertNull(p.query)
    }

    @Test
    fun withoutAPointItSearchesTheText() {
        val p = PhonePlace.parse(JSONObject("""{"id":"$id","name":"","query":"Plaza Patria"}"""))!!
        assertNull(p.lat)
        assertEquals("Plaza Patria", p.query)
    }

    @Test
    fun zeroZeroOrOutOfRangeIsNoPoint() {
        assertNull(PhonePlace.parse(JSONObject("""{"id":"$id","lat":0,"lon":0}""")))
        assertNull(PhonePlace.parse(JSONObject("""{"id":"$id","lat":91,"lon":10}""")))
        assertEquals("x", PhonePlace.parse(JSONObject("""{"id":"$id","lat":91,"lon":10,"query":"x"}"""))!!.query)
    }

    @Test
    fun aBadIdIsIgnored() {
        assertNull(PhonePlace.parse(JSONObject("""{"id":"../x","lat":19.4,"lon":-99.1}""")))
    }

    @Test
    fun longTextIsCut() {
        val p = PhonePlace.parse(JSONObject().put("id", id).put("query", "a".repeat(500)))!!
        assertEquals(PhonePlace.TEXT_MAX, p.query!!.length)
    }

    @Test
    fun anEmptyTurnMeansNotNavigating() {
        assertNull(TurnText.parse(JSONObject("""{"app":"com.waze"}""")))
        val t = TurnText.parse(JSONObject("""{"app":"com.waze","title":"300 m","text":"Gira a la derecha","detail":"10:42"}"""))!!
        assertEquals("300 m", t.title)
        assertEquals("10:42", t.detail)
    }

    @Test
    fun theArrowTravelsOnlyWhenItChanges() {
        assertNull(TurnText.arrowChange(JSONObject("""{"title":"1 km"}""")))
        assertEquals("", TurnText.arrowChange(JSONObject("""{"title":"1 km","arrow":""}""")))
    }
}
