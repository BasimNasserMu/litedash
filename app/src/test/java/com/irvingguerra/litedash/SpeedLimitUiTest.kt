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

    @Test
    fun beepsOnceWhenRedAndAgainOnlyWayOver() {
        val b = OverBeep()
        assertFalse(b.next(over = false, wayOver = false, now = 0))
        assertTrue(b.next(over = true, wayOver = false, now = 1_000))
        // Rojo sin ir muy arriba: un solo pitido.
        assertFalse(b.next(over = true, wayOver = false, now = 7_000))
        // Muy arriba: cada 5 s.
        assertFalse(b.next(over = true, wayOver = true, now = 5_000 + 999))
        assertTrue(b.next(over = true, wayOver = true, now = 6_000))
        assertFalse(b.next(over = true, wayOver = true, now = 9_000))
        assertTrue(b.next(over = true, wayOver = true, now = 11_000))
        // Baja y vuelve a pasarse enseguida: no pita antes de 10 s.
        assertFalse(b.next(over = false, wayOver = false, now = 12_000))
        assertFalse(b.next(over = true, wayOver = false, now = 13_000))
        assertFalse(b.next(over = false, wayOver = false, now = 14_000))
        assertTrue(b.next(over = true, wayOver = false, now = 21_000))
    }

    @Test
    fun wayOverAddsItsMargin() {
        // Límite 50, rojo con +5 (55.5); muy arriba con otros +5 (60.5).
        assertTrue(overLimit(58f, 50, SpeedAlert.SMALL, miles = false))
        assertFalse(overLimit(58f, 50, SpeedAlert.SMALL, miles = false, extra = WAY_OVER_KMH))
        assertTrue(overLimit(61f, 50, SpeedAlert.SMALL, miles = false, extra = WAY_OVER_KMH))
    }

    @Test
    fun aSignThatGoesAwayForAMomentDoesNotBeepAgainBefore10s() {
        // SpeedBeep guarda el mismo OverBeep mientras el pitido esté prendido, también sin letrero (cuenta como «no vas
        // pasado»): que el letrero se vaya un momento (túnel, cruce) no adelanta el siguiente pitido.
        val b = OverBeep()
        assertTrue(b.next(over = true, wayOver = false, now = 0))
        assertFalse(b.next(over = false, wayOver = false, now = 2_000))
        assertFalse(b.next(over = true, wayOver = false, now = 4_000))
        assertFalse(b.next(over = false, wayOver = false, now = 6_000))
        assertTrue(b.next(over = true, wayOver = false, now = OverBeep.REARM_MS))
    }
}
