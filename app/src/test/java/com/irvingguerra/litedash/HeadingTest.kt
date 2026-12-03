package com.irvingguerra.litedash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** El rumbo que mueve el mapa (Bastian, Facebook 2026-12-02: el mapa no miraba hacia donde iba el auto). */
class HeadingTest {
    @Test fun theGpsBearingWinsWhenItIsReal() = assertEquals(135f, pickHeading(135f, 90f))

    @Test fun aStuckZeroFromTheGpsUsesTheCourseInstead() = assertEquals(90f, pickHeading(0f, 90f))

    @Test fun aStuckZeroWithoutCourseKeepsTheLastBearing() = assertNull(pickHeading(0f, null))

    @Test fun withoutGpsBearingTheCourseIsUsed() = assertEquals(270f, pickHeading(null, 270f))
}
