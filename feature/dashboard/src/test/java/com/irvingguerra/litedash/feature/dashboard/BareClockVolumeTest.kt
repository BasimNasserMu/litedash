package com.irvingguerra.litedash.feature.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hasta la 1.10.2 el Reloj y el Volumen no dibujaban tarjeta: al actualizar se marcan sin tarjeta para verse igual. */
class BareClockVolumeTest {
    @Test
    fun onlyClockAndVolumeWithCardAreMarkedBare() {
        val layout = formatLayout(
            listOf(
                Tile("a", TileTypes.CLOCK, 0, 0, 4, 2),
                Tile("b", TileTypes.VOLUME, 4, 0, 4, 1),
                Tile("c", TileTypes.WEATHER, 0, 2, 4, 2),
                Tile("d", TileTypes.CLOCK, 4, 2, 4, 2, plain = true),
            ),
        )
        val all = mapOf("page_layout_1_37x12" to layout, "page_saved_at_1_37x12" to 1L)
        val out = rewriteTiles(all) { t -> t.copy(plain = true).takeIf { t.type in setOf(TileTypes.CLOCK, TileTypes.VOLUME) && !t.plain } }
        val tiles = parseLayout(out.getValue("page_layout_1_37x12")).associateBy { it.id }
        assertTrue(tiles.getValue("a").plain)
        assertTrue(tiles.getValue("b").plain)
        assertEquals(false, tiles.getValue("c").plain)
        assertTrue(tiles.getValue("d").plain)
    }
}
