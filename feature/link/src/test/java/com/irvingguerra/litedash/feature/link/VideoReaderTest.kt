package com.irvingguerra.litedash.feature.link

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** La conexión de video (PROTOCOLO_LINK.md §5n): la llave del vector y cómo se leen los cuadros. */
class VideoReaderTest {
    private val key = ByteArray(32) { it.toByte() }
    private val nc = ByteArray(16) { (100 + it).toByte() }
    private val ns = ByteArray(16) { (200 + it).toByte() }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    @Test
    fun vectorVideoKey() {
        assertEquals("a8346e776bf8ca403cd9dcf7044200bc3873e084b0debf8e0850c8691bd08d98", hex(LinkProtocol.videoKey(key, nc, ns)))
    }

    /** Un cuadro como lo manda el celular: `u32 L` + AES-GCM(`tipo + pts + datos`) con el contador [counter]. */
    private fun frame(out: DataOutputStream, counter: Long, type: Int, pts: Long, data: ByteArray) {
        val text = ByteArray(9 + data.size)
        text[0] = type.toByte()
        for (i in 1..8) text[i] = (pts ushr (8 * (8 - i))).toByte()
        data.copyInto(text, 9)
        val nonce = ByteArray(12)
        for (i in 0 until 8) nonce[11 - i] = (counter ushr (8 * i)).toByte()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        val sealed = cipher.doFinal(text)
        out.writeInt(sealed.size)
        out.write(sealed)
    }

    private fun reader(write: (DataOutputStream) -> Unit): VideoReader {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use(write)
        return VideoReader(DataInputStream(ByteArrayInputStream(bytes.toByteArray())), key)
    }

    @Test
    fun framesInOrderAndACleanEnd() {
        val r = reader {
            frame(it, 0, VideoReader.CONFIG, 0, byteArrayOf(0, 0, 0, 1, 0x67))
            frame(it, 1, VideoReader.KEY, 1_234_567_890_123L, byteArrayOf(9, 8, 7))
        }
        val first = r.next()!!
        assertEquals(VideoReader.CONFIG, first.type)
        assertArrayEquals(byteArrayOf(0, 0, 0, 1, 0x67), first.data)
        val second = r.next()!!
        assertEquals(VideoReader.KEY, second.type)
        assertEquals(1_234_567_890_123L, second.pts)
        assertArrayEquals(byteArrayOf(9, 8, 7), second.data)
        // El celular cerró entre cuadros: no es un error.
        assertNull(r.next())
    }

    @Test
    fun aFrameOutOfOrderDoesNotOpen() {
        val r = reader { frame(it, 1, VideoReader.DELTA, 0, byteArrayOf(1)) }
        assertThrows(Exception::class.java) { r.next() }
    }

    @Test
    fun lengthsOutOfRangeCloseTheConnection() {
        // Menos que la etiqueta de GCM más tipo y pts.
        assertThrows(IOException::class.java) { reader { it.writeInt(24); it.write(ByteArray(24)) }.next() }
        assertThrows(IOException::class.java) { reader { it.writeInt(VideoReader.VIDEO_MAX_FRAME + 1) }.next() }
        assertThrows(IOException::class.java) { reader { it.writeInt(-1) }.next() }
    }

    @Test
    fun aFrameCutInHalfIsAnError() {
        assertThrows(EOFException::class.java) { reader { it.writeInt(40); it.write(ByteArray(10)) }.next() }
    }
}
