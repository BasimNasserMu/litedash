package com.irvingguerra.litedash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** El letrero del límite: que no brinque ([LimitFilter]) y cuándo se pone rojo ([overLimit]). */
class SpeedLimitUiTest {
    @Test
    fun aNewLimitOnAnotherStreetNeedsTwoReadings() {
        val f = LimitFilter()
        assertEquals(50, f.next(1, 50))
        // Otra calle con otro límite: a la primera lectura no cambia, a la segunda sí.
        assertEquals(50, f.next(2, 80))
        assertEquals(80, f.next(2, 80))
    }

    @Test
    fun aStrayReadingDoesNotStick() {
        val f = LimitFilter()
        f.next(1, 50)
        assertEquals(50, f.next(7, 30))
        assertEquals(50, f.next(1, 50))
    }

    @Test
    fun theSameStreetChangesAtOnce() {
        val f = LimitFilter()
        f.next(1, 50)
        assertEquals(60, f.next(1, 60))
    }

    @Test
    fun threeMissesHideIt() {
        val f = LimitFilter()
        f.next(1, 50)
        assertEquals(50, f.next(null, null))
        assertEquals(50, f.next(null, null))
        assertNull(f.next(null, null))
    }

    @Test
    fun noLimitOnTheStreetShowsNothing() {
        assertNull(LimitFilter().next(3, 0))
    }

    @Test
    fun overLimitHonoursTheMarginAndTheUnits() {
        assertFalse(overLimit(54f, 50, SpeedAlert.SMALL, miles = false))
        assertTrue(overLimit(56f, 50, SpeedAlert.SMALL, miles = false))
        assertFalse(overLimit(50.3f, 50, SpeedAlert.AT, miles = false))
        assertTrue(overLimit(51f, 50, SpeedAlert.AT, miles = false))
        assertFalse(overLimit(200f, 50, SpeedAlert.OFF, miles = false))
        assertFalse(overLimit(null, 50, SpeedAlert.AT, miles = false))
        // 89 km/h = 55 mph de límite; +3 mph de margen = 58 mph (93.3 km/h).
        assertEquals(55, limitShown(89, miles = true))
        assertFalse(overLimit(93f, 89, SpeedAlert.SMALL, miles = true))
        assertTrue(overLimit(95f, 89, SpeedAlert.SMALL, miles = true))
    }

    @Test
    fun storedAlertFallsBackToFive() {
        assertEquals(SpeedAlert.SMALL, SpeedAlert.of(null))
        assertEquals(SpeedAlert.SMALL, SpeedAlert.of("roto"))
        assertEquals(SpeedAlert.OFF, SpeedAlert.of("OFF"))
    }
}
