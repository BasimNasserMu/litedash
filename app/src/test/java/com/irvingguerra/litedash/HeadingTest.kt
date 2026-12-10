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

    // Sin velocidad del GPS (Bastian 2026-12-02): estacionado, el punto «camina» y el mapa no debe girar solo.
    private val second = 1_000_000_000L

    @Test fun bastian20261202TheFirstReadingOnlyStartsTheCourse() =
        assertEquals(CourseStep.START_OVER, courseStep(null, 5f, 0L, second))

    @Test fun bastian20261202AnImpreciseReadingStartsOver() =
        assertEquals(CourseStep.START_OVER, courseStep(50f, 21f, second, 2 * second))

    @Test fun bastian20261202ReadingsTooFarApartStartOver() =
        assertEquals(CourseStep.START_OVER, courseStep(50f, 5f, second, 12 * second))

    @Test fun bastian20261202WithoutTheReadingClockTheGapIsNotChecked() =
        assertEquals(CourseStep.TURN, courseStep(50f, 5f, 0L, 120 * second))

    @Test fun bastian20261202AShortDriftWaits() {
        assertEquals(CourseStep.WAIT, courseStep(7.9f, 5f, second, 2 * second))
        // Con 10 m de error hacen falta 15 m (1.5 veces el error), no 8.
        assertEquals(CourseStep.WAIT, courseStep(14f, 10f, second, 2 * second))
    }

    @Test fun bastian20261202EnoughGoodAdvanceTurnsTheMap() {
        assertEquals(CourseStep.TURN, courseStep(8f, 5f, second, 2 * second))
        assertEquals(CourseStep.TURN, courseStep(15f, 10f, second, 2 * second))
        assertEquals(CourseStep.TURN, courseStep(30f, 20f, second, 11 * second))
    }
}
