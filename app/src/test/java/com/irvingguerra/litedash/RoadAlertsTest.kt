package com.irvingguerra.litedash

import com.irvingguerra.litedash.feature.map.AlertKind
import com.irvingguerra.litedash.feature.map.RoadAlert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RoadAlertsTest {
    private val alerts = listOf(
        RoadAlert(100.0, AlertKind.BUMP),
        RoadAlert(900.0, AlertKind.CAMERA, 60),
        RoadAlert(1000.0, AlertKind.STOP),
        RoadAlert(3000.0, AlertKind.TOLL),
    )
    private val all: (AlertKind) -> Boolean = { true }

    @Test
    fun showsTheNextOneOnlyWithinItsRange() {
        assertEquals(AlertKind.BUMP to 100.0, nextRoadAlert(alerts, 0.0, all)?.let { it.first.kind to it.second })
        // Pasado el tope (más de 15 m): el radar aún está a 690 m, fuera de sus 600 m.
        assertNull(nextRoadAlert(alerts, 210.0, all))
        assertEquals(AlertKind.CAMERA, nextRoadAlert(alerts, 400.0, all)?.first?.kind)
        // El tope sigue a la vista hasta 15 m después (el GPS va atrás).
        assertEquals(AlertKind.BUMP, nextRoadAlert(alerts, 110.0, all)?.first?.kind)
    }

    @Test
    fun skipsTheOnesTurnedOff() {
        // Radares apagados (de fábrica): a 400 m no hay nada; a 850 m, el alto de los 1000 m.
        val noCameras: (AlertKind) -> Boolean = { it != AlertKind.CAMERA }
        assertNull(nextRoadAlert(alerts, 400.0, noCameras))
        assertEquals(AlertKind.STOP, nextRoadAlert(alerts, 850.0, noCameras)?.first?.kind)
    }

    @Test
    fun theTollIsAnnouncedFromFarAway() {
        assertEquals(AlertKind.TOLL to 1000.0, nextRoadAlert(alerts, 2000.0, all)?.let { it.first.kind to it.second })
        assertNull(nextRoadAlert(alerts, 1900.0, all))
        assertNull(nextRoadAlert(emptyList(), 0.0, all))
    }
}
