package com.irvingguerra.litedash

import com.irvingguerra.litedash.feature.dashboard.Tile
import com.irvingguerra.litedash.feature.dashboard.TileTypes
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HolidayLightsTest {
    private fun tile(type: String, plain: Boolean = false) = Tile("t", type, 0, 0, 4, 3, plain = plain)

    @Test
    fun onlyCardsWideEnoughGetALightString() {
        assertTrue(hasLightString(tile(TileTypes.CLOCK), 200f, 96f))
        // Justo en el mínimo todavía cabe; un pixel menos, ya no.
        assertTrue(hasLightString(tile(TileTypes.CLOCK), 96f, 96f))
        assertFalse(hasLightString(tile(TileTypes.CLOCK), 95f, 96f))
    }

    @Test
    fun noCardNoLightString() {
        // Sin tarjeta no hay orilla de dónde colgarla: el auto, la carretera, la imagen y los «sin fondo».
        assertFalse(hasLightString(tile(TileTypes.CAR), 400f, 96f))
        assertFalse(hasLightString(tile(TileTypes.ROAD), 400f, 96f))
        assertFalse(hasLightString(tile(TileTypes.IMAGE), 400f, 96f))
        assertFalse(hasLightString(tile(TileTypes.CLOCK, plain = true), 400f, 96f))
    }
}
