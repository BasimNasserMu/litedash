package com.irvingguerra.litedash.feature.can

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Bytes reales del adaptador (prueba en banco CH1↔CH2, CorollaCAN/tools/ws_usb_bench.py). */
class WaveshareProtocolTest {
    private fun hex(s: String) = s.split(' ').filter { it.isNotEmpty() }.map { it.toInt(16).toByte() }.toByteArray()

    @Test fun startPacketMatchesTheLibrary() {
        // START canal 0, igual al que arma la librería del fabricante.
        val p = WaveshareProtocol.packet(WaveshareProtocol.CMD_START, WaveshareProtocol.startData(0))
        assertEquals("be ef 00 04 01 01 80 03 55 80 03 00", p.joinToString(" ") { "%02x".format(it) }.substring(0, 35))
        assertEquals(0xDE.toByte(), p[p.size - 2])
        assertEquals(0xAD.toByte(), p[p.size - 1])
        val r = WaveshareProtocol.reply(p)!!
        assertTrue(r.checksumOk)
        assertEquals(WaveshareProtocol.CMD_START, r.cmd)
    }

    @Test fun sendIsNotPossible() {
        val refused = runCatching { WaveshareProtocol.packet(0x8004, ByteArray(26)) }
        assertTrue(refused.isFailure)
    }

    @Test fun initIsAlwaysListenOnly() {
        for (rate in WaveshareProtocol.BITRATES.keys) {
            val d = WaveshareProtocol.initData(0, rate)
            assertEquals(WaveshareProtocol.MODE_LISTEN_ONLY.toByte(), d[4])
            assertEquals(0.toByte(), d[30])   // sin resistencia
        }
        assertArrayEquals(hex("00 02 5e 17"), WaveshareProtocol.initData(0, 500_000).copyOfRange(18, 22))
    }

    @Test fun replyWithBadChecksumIsFlagged() {
        val p = WaveshareProtocol.packet(WaveshareProtocol.CMD_CLOSE, WaveshareProtocol.closeData())
        p[8] = 0x56
        assertFalse(WaveshareProtocol.reply(p)!!.checksumOk)
        assertNull(WaveshareProtocol.reply(ByteArray(8)))
    }

    @Test fun classicRecordsDecode() {
        val buf = hex(
            "46 02 8c 04 00 00 08 ff 11 22 33 44 55 66 77 88 55 6a 31 6a 00 " +
                "fe cf fc 1f 00 00 02 ff de ad 77 88 00 00 00 00 55 26 3d 6a 00 " +
                "02 c0 07 00 00 00 00 ff 00 00 00 00 00 00 00 00 55 ea 48 6a 00 " +
                "10 f1 da 58 00 00 03 ff 02 10 03 2a 00 00 00 00 55 1b 61 6a 00",
        )
        val f = WaveshareProtocol.frames(buf)
        assertEquals(listOf(0x123, 0x7FF, 0x001, 0x18DAF110), f.map { it.id })
        assertEquals(listOf(false, false, false, true), f.map { it.extended })
        assertArrayEquals(hex("11 22 33 44 55 66 77 88"), f[0].data)
        assertArrayEquals(hex("de ad"), f[1].data)            // lo que sigue (77 88) es basura vieja
        assertEquals(0, f[2].data.size)
        assertArrayEquals(hex("02 10 03"), f[3].data)
        assertEquals(0x006A316AL * 100, f[0].timeUs)
        assertEquals(3004L, (f[1].timeUs - f[0].timeUs) / 100)   // 0.3 s entre envíos
    }

    @Test fun statusBlocksAreIgnored() {
        assertTrue(WaveshareProtocol.frames(ByteArray(8)).isEmpty())
        assertTrue(WaveshareProtocol.frames(ByteArray(29)).isEmpty())
    }
}
