package com.irvingguerra.litedash.feature.link

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SpsFixTest {
    // SPS reales: los dos primeros de ffmpeg (Constrained Baseline, como el codificador de Connect, sin VUI);
    // el tercero de libx264 High con B-frames (VUI con reordenamiento).
    private val portrait = hex("6742c028d900b40c9b0110000003001000000303c0f1832480")
    private val landscape = hex("6742c028d9006405bb0110000003001000000303c0f1832480")
    private val high = hex("67640032acd94044012de5f0110000030001000003003c0f183196")
    // El de arriba sin VUI (así lo dan muchos codificadores de celular): la restricción se agrega entera.
    private val bare = hex("6742c028d900b40c99")

    @Test
    fun readsTheSizeOfEachStream() {
        size(portrait, 720, 1600)
        size(landscape, 1600, 720)
        size(high, 1080, 2400)
        size(bare, 720, 1600)
    }

    @Test
    fun rewrittenSpsShowsEachFrameAtOnceAndKeepsTheRest() {
        for (sps in listOf(portrait, landscape, high, bare)) {
            val before = SpsFix.read(sps)!!
            val fixed = SpsFix.rewrite(sps)!!
            val after = SpsFix.read(fixed)!!
            assertEquals(0, after.reorder)
            assertEquals(maxOf(before.refs, 1), after.buffering)
            assertEquals(before.width, after.width)
            assertEquals(before.height, after.height)
            assertEquals(before.profile, after.profile)
            assertEquals(before.level, after.level)
            assertEquals(before.refs, after.refs)
            // Dos pasadas = el mismo resultado (nada se acumula).
            assertArrayEquals(fixed, SpsFix.rewrite(fixed))
        }
    }

    @Test
    fun keepsTheVuiTimingOfAnSpsThatHadOne() {
        val fixed = SpsFix.rewrite(high)!!
        // El de libx264 traía reordenamiento: ahora no.
        assertEquals(true, (SpsFix.read(high)!!.reorder ?: 0) > 0)
        assertEquals(0, SpsFix.read(fixed)!!.reorder)
    }

    @Test
    fun addsTheRestrictionToAnSpsWithoutVui() {
        assertNull(SpsFix.read(bare)!!.reorder)
        // Comprobado con `ffmpeg -bsf:v trace_headers`: reorder 0, buffering 3 (= referencias) y el video decodifica.
        assertEquals("6742c028d900b40c9a01b41108c9", SpsFix.rewrite(bare)!!.toHex())
    }

    @Test
    fun leavesAloneWhatIsNotAnSps() {
        assertNull(SpsFix.rewrite(hex("68cb8cb2")))
        assertNull(SpsFix.rewrite(hex("6742")))
        assertNull(SpsFix.read(hex("67ff")))
    }

    @Test
    fun emulationBytesGoAndComeBack() {
        val raw = hex("0000000001000002000003ff")
        val escaped = SpsFix.escape(raw)
        assertEquals("000003000003010000030200000303ff", escaped.toHex())
        assertArrayEquals(raw, SpsFix.unescape(escaped))
    }

    private fun size(sps: ByteArray, width: Int, height: Int) {
        val info = SpsFix.read(sps)
        assertNotNull(info)
        assertEquals(width, info!!.width)
        assertEquals(height, info.height)
    }

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
}
