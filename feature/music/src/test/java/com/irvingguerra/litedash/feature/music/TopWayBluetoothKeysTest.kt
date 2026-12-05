package com.irvingguerra.litedash.feature.music

import org.junit.Assert.assertEquals
import org.junit.Test

/** Issue #68 (Allwinner A133, `com.tw.bt`): las teclas que la sesión de su app manda al MCU por `TWUtil.write(513, 1, código)`. */
class TopWayBluetoothKeysTest {
    @Test
    fun issue68_musicKeysMatchTheFactorySession() {
        assertEquals(20, TopWayRadio.musicKeyCode(Command.PLAY))
        assertEquals(20, TopWayRadio.musicKeyCode(Command.PAUSE))
        assertEquals(19, TopWayRadio.musicKeyCode(Command.NEXT))
        assertEquals(21, TopWayRadio.musicKeyCode(Command.PREVIOUS))
    }
}
