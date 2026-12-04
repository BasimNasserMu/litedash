package com.irvingguerra.litedash

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeBarTest {
    @Test
    fun horizontalGrowsToTheRight() {
        assertEquals(0f, volumeFraction(0f, 100, horizontal = true), 0.001f)
        assertEquals(0.5f, volumeFraction(50f, 100, horizontal = true), 0.001f)
        assertEquals(1f, volumeFraction(100f, 100, horizontal = true), 0.001f)
    }

    @Test
    fun verticalGrowsUpward() {
        assertEquals(0f, volumeFraction(100f, 100, horizontal = false), 0.001f)
        assertEquals(0.5f, volumeFraction(50f, 100, horizontal = false), 0.001f)
        assertEquals(1f, volumeFraction(0f, 100, horizontal = false), 0.001f)
    }

    @Test
    fun staysInsideTheBar() {
        assertEquals(0f, volumeFraction(-20f, 100, horizontal = true), 0.001f)
        assertEquals(1f, volumeFraction(120f, 100, horizontal = true), 0.001f)
        assertEquals(0f, volumeFraction(20f, 0, horizontal = false), 0.001f)
    }

    // #76: dejar presionado el widget para acomodar el inicio movía el volumen (15 → 9) con el primer toque.
    @Test
    fun issue76_pressingDoesNotChangeTheVolumeUntilReleaseOrDrag() {
        // Dejar presionado: el dedo casi no se mueve y luego el gesto de acomodar se queda con los eventos.
        val hold = VolumeTouch(slop = 10f, start = Offset(50f, 5f))
        assertFalse(hold.move(Offset(53f, 6f), consumed = false))
        assertFalse(hold.move(Offset(80f, 6f), consumed = true))
        assertFalse(hold.up(consumed = true))
        // Aunque al final el dedo se levante sin que nadie lo consuma, ya estaba cancelado.
        assertFalse(VolumeTouch(10f, Offset.Zero).apply { move(Offset(1f, 0f), consumed = true) }.up(consumed = false))

        // Un toque corto cambia el volumen solo al soltar.
        val tap = VolumeTouch(10f, Offset(50f, 5f))
        assertFalse(tap.move(Offset(52f, 5f), consumed = false))
        assertTrue(tap.up(consumed = false))

        // Arrastrar de verdad lo cambia desde que pasa el umbral; al soltar no se repite.
        val drag = VolumeTouch(10f, Offset(50f, 5f))
        assertFalse(drag.move(Offset(55f, 5f), consumed = false))
        assertTrue(drag.move(Offset(70f, 5f), consumed = false))
        assertTrue(drag.dragging)
        assertTrue(drag.move(Offset(90f, 5f), consumed = true))
        assertFalse(drag.up(consumed = false))
    }
}
