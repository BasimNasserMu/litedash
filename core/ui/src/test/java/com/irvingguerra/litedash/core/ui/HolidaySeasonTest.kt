package com.irvingguerra.litedash.core.ui

import java.util.Calendar
import java.util.GregorianCalendar
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HolidaySeasonTest {
    private fun on(year: Int, month: Int, day: Int) = holidaySeason(GregorianCalendar(year, month, day))

    @Test fun theHatIsOnFromDecemberFirstToThreeKingsDay() {
        assertFalse(on(2026, Calendar.NOVEMBER, 30))
        assertTrue(on(2026, Calendar.DECEMBER, 1))
        assertTrue(on(2026, Calendar.DECEMBER, 31))
        assertTrue(on(2027, Calendar.JANUARY, 6))
        assertFalse(on(2027, Calendar.JANUARY, 7))
        assertFalse(on(2027, Calendar.JULY, 15))
    }

    @Test fun aScreenWithItsClockUnsetHasNoSeason() {
        // Sin pila arrancan en un 1 de enero viejo: no es Navidad.
        assertFalse(on(1970, Calendar.JANUARY, 1))
        assertFalse(on(2015, Calendar.JANUARY, 1))
        assertFalse(on(2020, Calendar.DECEMBER, 25))
    }
}
