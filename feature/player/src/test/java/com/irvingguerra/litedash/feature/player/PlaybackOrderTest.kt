package com.irvingguerra.litedash.feature.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackOrderTest {
    /**
     * Cierre de Play «lateinit property app has not been initialized» en PlaybackService.onStartCommand →
     * Player.stop → Player.abandonFocus (10501899, API 34; 10502699, API 27): un botón del aviso arrancó el proceso
     * solo para el servicio, sin [Player.init]. Ningún botón debe llegar al reproductor así.
     */
    @Test
    fun playStoreCrash_lateinitApp_noticeButtonsWithoutPlayerOnlyDismiss() {
        for (action in listOf("toggle", "next", "previous", "stop")) {
            assertEquals(action, Order.DISMISS, orderOf(action, playerReady = false))
        }
    }

    @Test
    fun withThePlayerReadyEachButtonDoesItsThing() {
        assertEquals(Order.TOGGLE, orderOf("toggle", true))
        assertEquals(Order.NEXT, orderOf("next", true))
        assertEquals(Order.PREVIOUS, orderOf("previous", true))
        assertEquals(Order.STOP, orderOf("stop", true))
        assertEquals(Order.NONE, orderOf(null, true))
        assertEquals(Order.NONE, orderOf(null, false))
    }
}
