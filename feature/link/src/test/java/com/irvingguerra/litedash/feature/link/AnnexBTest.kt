package com.irvingguerra.litedash.feature.link

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class AnnexBTest {
    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private val sps = hex("6742c028d900b40c99")
    private val pps = hex("68cb8cb2")
    private val idr = hex("6588840021")

    @Test
    fun splitsThreeAndFourByteStartCodes() {
        val units = PhoneMirror.nals(hex("00000001") + sps + hex("000001") + pps + hex("00000001") + idr)
        assertEquals(3, units.size)
        assertArrayEquals(sps, units[0])
        assertArrayEquals(pps, units[1])
        assertArrayEquals(idr, units[2])
    }

    @Test
    fun aKeyFrameCarryingItsSpsGetsTheFixedOne() {
        val frame = hex("00000001") + sps + hex("00000001") + pps + hex("00000001") + idr
        val units = PhoneMirror.nals(PhoneMirror.withFixedSps(frame))
        assertArrayEquals(SpsFix.rewrite(sps), units[0])
        assertArrayEquals(pps, units[1])
        assertArrayEquals(idr, units[2])
    }

    @Test
    fun aKeyFrameWithoutSpsIsLeftAsIs() {
        val frame = hex("00000001") + idr
        assertSame(frame, PhoneMirror.withFixedSps(frame))
    }
}
