package com.irvingguerra.litedash.feature.can

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Líneas como las manda la LilyGO (probado en banco con CorollaCAN/tools/lilygo_check.py --bench). */
class SlcanProtocolTest {
    private fun hex(s: String) = s.split(' ').filter { it.isNotEmpty() }.map { it.toInt(16).toByte() }.toByteArray()

    @Test fun standardFrame() {
        val f = SlcanProtocol.parse("t1C480ED000000000002A", 7)!!
        assertEquals(0x1C4, f.id)
        assertFalse(f.extended)
        assertArrayEquals(hex("0E D0 00 00 00 00 00 2A"), f.data)
        assertEquals(7L, f.timeUs)
    }

    @Test fun extendedEmptyAndTimestampedFrames() {
        val e = SlcanProtocol.parse("T18DAF1103021003", 0)!!
        assertEquals(0x18DAF110, e.id)
        assertTrue(e.extended)
        assertArrayEquals(hex("02 10 03"), e.data)
        assertEquals(0, SlcanProtocol.parse("t0010", 0)!!.data.size)
        // Con marca de tiempo (Z1) sobran 4 dígitos al final.
        assertArrayEquals(hex("DE AD"), SlcanProtocol.parse("t7FF2DEAD1A2B", 0)!!.data)
        assertEquals(0, SlcanProtocol.parse("r7FF4", 0)!!.data.size)
    }

    @Test fun garbageIsIgnored() {
        for (bad in listOf("", "V1013", "vtcan485-lo 1.0", "t12", "t1239", "t1232DE", "tXYZ0", "t8000", "TFFFFFFFF0"))
            assertNull(bad, SlcanProtocol.parse(bad, 0))
    }

    @Test fun commandsNeverTransmit() {
        val all = listOf(SlcanProtocol.CLOSE, SlcanProtocol.VERSION, SlcanProtocol.OPEN) +
            SlcanProtocol.BITRATES.keys.map(SlcanProtocol::bitrate)
        for (c in all) {
            assertFalse(c[0].toInt().toChar() in "tTrR")
            assertEquals('\r'.code.toByte(), c.last())
        }
        assertArrayEquals("S6\r".toByteArray(), SlcanProtocol.bitrate(500_000))
        assertTrue(runCatching { SlcanProtocol.bitrate(33_333) }.isFailure)
    }

    @Test fun splitterJoinsChunksAndDropsBell() {
        val s = SlcanProtocol.LineSplitter()
        val got = mutableListOf<String>()
        val stream = "\u0007\rt0B48000000000000011F4\rt1C4".toByteArray()
        s.feed(stream, stream.size) { got += it.toString() }
        val rest = "80ED000000000002A\r".toByteArray()
        s.feed(rest, rest.size) { got += it.toString() }
        assertEquals(listOf("t0B48000000000000011F4", "t1C480ED000000000002A"), got)
    }
}
