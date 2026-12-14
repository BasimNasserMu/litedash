package com.irvingguerra.litedash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CruiseEventsTest {
    private val e = CruiseEvents()
    private var t = 0L
    private fun step(main: Boolean?, engaged: Boolean?, set: Int?, after: Long = 2_000L): CruiseEvent? {
        t += after
        return e.update(main, engaged, set, t)
    }

    @Test fun firstDataIsSilent() {
        assertNull(step(true, true, 80))
        assertNull(step(true, true, 80))
    }

    @Test fun fullCycle() {
        step(false, false, 0)
        assertEquals(CruiseEvent(CruiseKind.READY, null), step(true, false, 0))
        assertEquals(CruiseEvent(CruiseKind.SET, 80), step(true, true, 80))
        assertEquals(CruiseEvent(CruiseKind.CANCELLED, 80), step(true, false, 80))
        assertEquals(CruiseEvent(CruiseKind.RESUMED, 80), step(true, true, 80))
        assertEquals(CruiseEvent(CruiseKind.OFF, null), step(false, false, 0))
    }

    @Test fun setSpeedArrivingOneFrameLateFixesTheSameBanner() {
        step(true, false, 0)
        assertEquals(CruiseEvent(CruiseKind.SET, 0), step(true, true, 0))
        assertEquals(CruiseEvent(CruiseKind.SET, 62), step(true, true, 62, after = 100))
    }

    @Test fun plusTapsAddUpInOneBanner() {
        step(true, false, 0)
        step(true, true, 80)
        assertEquals(CruiseEvent(CruiseKind.UP, 81, 1), step(true, true, 81))
        assertEquals(CruiseEvent(CruiseKind.UP, 85, 5), step(true, true, 85, after = 300))
        assertEquals(CruiseEvent(CruiseKind.DOWN, 75, 10), step(true, true, 75, after = 10_000))
    }

    @Test fun setAtANewSpeedAfterPauseIsNotResume() {
        step(true, false, 0)
        step(true, true, 80)
        step(true, false, 80)
        assertEquals(CruiseEvent(CruiseKind.SET, 60), step(true, true, 60))
    }

    @Test fun lostDataIsSilent() {
        step(true, true, 80)
        assertNull(step(null, null, null))
        assertNull(step(true, true, 80))
    }
}
