package com.irvingguerra.litedash.feature.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reporte 002D43 (ac8227l, 1.8.1): el Bluetooth de la pantalla se caía y volvía; el OBD reintentaba en cada vuelta (51). */
class FlakyBluetoothTest {
    private val min = 60_000L

    @Test fun report002D43_varios_apagones_seguidos_es_inestable() {
        val now = 30 * min
        assertTrue(bluetoothFlaky(listOf(now - 9 * min, now - 6 * min, now - 3 * min, now - 1 * min), now))
    }

    @Test fun report002D43_apagar_el_auto_no_es_inestable() {
        val now = 30 * min
        // Uno o tres apagones (apagar y prender el auto) siguen con la política de siempre.
        assertFalse(bluetoothFlaky(listOf(now - 1 * min), now))
        assertFalse(bluetoothFlaky(listOf(now - 5 * min, now - 3 * min, now - 1 * min), now))
    }

    @Test fun report002D43_se_cura_solo_pasada_la_ventana() {
        val now = 60 * min
        assertFalse(bluetoothFlaky(listOf(now - 40 * min, now - 35 * min, now - 30 * min, now - 25 * min), now))
    }

    @Test fun report002D43_inestable_espera_la_pausa_y_estable_no_cambia() {
        assertEquals(ObdTiming.RECONNECT_MS, flakyDelay(ObdTiming.RECONNECT_MS, flaky = false))
        assertEquals(ObdTiming.FLAKY_PAUSE_MS, flakyDelay(ObdTiming.RECONNECT_MS, flaky = true))
        assertEquals(ObdTiming.FLAKY_PAUSE_MS, flakyDelay(ObdTiming.WANTED_MAX_MS, flaky = true))
    }
}
