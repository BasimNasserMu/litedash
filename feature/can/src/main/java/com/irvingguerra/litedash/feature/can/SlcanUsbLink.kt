package com.irvingguerra.litedash.feature.can

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.SystemClock
import java.io.IOException

/**
 * LilyGO T-CAN485 por [UsbManager]: su CH9102F es un puerto serie CDC estándar y habla [SlcanProtocol]. La placa
 * solo escucha (firmware de CorollaCAN): aquí solo se le dice cerrar, versión, velocidad y abrir.
 */
class SlcanUsbLink(
    private val manager: UsbManager,
    private val device: UsbDevice,
    private val bitrate: Int = 500_000,
) : CanLink {
    private var connection: UsbDeviceConnection? = null
    private val claimed = mutableListOf<UsbInterface>()
    private lateinit var input: UsbEndpoint
    private lateinit var output: UsbEndpoint

    @Volatile private var closing = false

    override var info: String? = null
        private set

    override fun open() {
        val c = manager.openDevice(device) ?: throw IOException("LilyGO: openDevice failed (permission?)")
        connection = c
        closing = false
        var control: UsbInterface? = null
        var inEp: UsbEndpoint? = null
        var outEp: UsbEndpoint? = null
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            when (iface.interfaceClass) {
                UsbConstants.USB_CLASS_COMM -> control = iface
                UsbConstants.USB_CLASS_CDC_DATA -> for (k in 0 until iface.endpointCount) {
                    val ep = iface.getEndpoint(k)
                    if (ep.type != UsbConstants.USB_ENDPOINT_XFER_BULK) continue
                    if (ep.direction == UsbConstants.USB_DIR_IN) inEp = inEp ?: ep else outEp = outEp ?: ep
                }
                else -> continue
            }
            if (!c.claimInterface(iface, true)) fail("claimInterface ${iface.id} failed")
            claimed += iface
        }
        input = inEp ?: fail("no CDC data endpoints")
        output = outEp ?: fail("no CDC data endpoints")
        val ctl = control?.id ?: 0
        // 8N1 a 921600. DTR y RTS apagados: en esta placa mueven el reinicio del ESP32 (EN e IO0).
        val coding = le32(SlcanProtocol.BAUD) + byteArrayOf(0, 0, 8)
        if (c.controlTransfer(0x21, 0x20, 0, ctl, coding, coding.size, 1_000) < 0) fail("line coding failed")
        c.controlTransfer(0x21, 0x22, 0x00, ctl, null, 0, 1_000)

        // Por si quedó abierta de una sesión anterior: cerrar y tirar lo que traía.
        write(SlcanProtocol.CLOSE)
        drain()
        val version = ask(SlcanProtocol.VERSION)
        if (version == null || !version.startsWith("v")) fail("no SLCAN reply (firmware not flashed?)")
        info = "LilyGO T-CAN485 · ${version.drop(1)}"
        if (ask(SlcanProtocol.bitrate(bitrate)) == null) fail("bitrate $bitrate refused")
        if (ask(SlcanProtocol.OPEN) == null) fail("open refused")
    }

    override fun run(onFrames: (List<CanFrame>) -> Unit) {
        val c = connection ?: throw IOException("LilyGO: not open")
        val buf = ByteArray(BUFFER)
        val lines = SlcanProtocol.LineSplitter()
        var fastFails = 0
        while (!closing) {
            val start = SystemClock.uptimeMillis()
            val n = c.bulkTransfer(input, buf, buf.size, TIMEOUT_MS)
            if (n > 0) {
                fastFails = 0
                val now = SystemClock.elapsedRealtimeNanos() / 1_000
                val frames = ArrayList<CanFrame>(n / 20 + 1)
                lines.feed(buf, n) { line -> SlcanProtocol.parse(line, now)?.let(frames::add) }
                if (frames.isNotEmpty()) onFrames(frames)
                continue
            }
            // Auto apagado = sin tramas, y eso es normal: −1 tras esperar no es error. −1 al instante, varias veces
            // seguidas, es que la placa se desconectó.
            if (SystemClock.uptimeMillis() - start >= TIMEOUT_MS / 2) {
                fastFails = 0
                continue
            }
            if (++fastFails >= 10) throw IOException("LilyGO: USB read failing (unplugged?)")
            Thread.sleep(50)
        }
    }

    override fun close() {
        closing = true
        val c = connection ?: return
        connection = null
        runCatching { c.bulkTransfer(output, SlcanProtocol.CLOSE, SlcanProtocol.CLOSE.size, 200) }
        claimed.forEach { runCatching { c.releaseInterface(it) } }
        claimed.clear()
        runCatching { c.close() }
    }

    private fun fail(why: String): Nothing {
        close()
        throw IOException("LilyGO: $why")
    }

    private fun write(bytes: ByteArray) {
        val c = connection ?: throw IOException("LilyGO: not open")
        if (c.bulkTransfer(output, bytes, bytes.size, 1_000) != bytes.size) fail("write failed")
    }

    /** Lo que llegue en [ms] sin quedarse con nada (respuestas viejas, tramas de antes de cerrar). */
    private fun drain(ms: Long = 150) {
        val c = connection ?: return
        val buf = ByteArray(BUFFER)
        val until = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < until) c.bulkTransfer(input, buf, buf.size, 50)
    }

    /** Manda un comando y espera su respuesta: el texto antes del `\r` ("" = OK), o null si dijo BELL o calló. */
    private fun ask(cmd: ByteArray): String? {
        val c = connection ?: throw IOException("LilyGO: not open")
        write(cmd)
        val buf = ByteArray(256)
        val got = StringBuilder()
        val until = SystemClock.uptimeMillis() + 1_000
        while (SystemClock.uptimeMillis() < until) {
            val n = c.bulkTransfer(input, buf, buf.size, 100)
            for (i in 0 until maxOf(n, 0)) {
                when (val ch = buf[i].toInt().toChar()) {
                    '\u0007' -> return null
                    '\r' -> return got.toString()
                    else -> got.append(ch)
                }
            }
        }
        return null
    }

    private companion object {
        const val BUFFER = 4096
        const val TIMEOUT_MS = 200
        fun le32(n: Int) = ByteArray(4) { (n shr (8 * it)).toByte() }
    }
}
