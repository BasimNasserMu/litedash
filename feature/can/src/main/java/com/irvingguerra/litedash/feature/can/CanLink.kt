package com.irvingguerra.litedash.feature.can

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbManager
import java.io.IOException

/**
 * Un adaptador CAN que solo escucha. Hoy el Waveshare por USB; después la LilyGO (otra clase, misma forma).
 * No hay forma de mandar tramas: a propósito.
 */
interface CanLink {
    /** Abre y arranca el canal del auto. Lanza [IOException] si el adaptador no contesta. */
    fun open()

    /**
     * Lee hasta que alguien llame [close] o el adaptador se desconecte (entonces lanza [IOException]).
     * [onFrames] corre en el hilo de lectura.
     */
    fun run(onFrames: (List<CanFrame>) -> Unit)

    fun close()

    /** Lo que el adaptador dijo de sí mismo al abrir (para la pantalla), o null. */
    val info: String?
}

/**
 * Waveshare USB-CAN-FD-B por [UsbManager] (sin la librería del fabricante, que no corre en Android). Canal 1 del
 * adaptador = bus del auto a [bitrate], en modo solo escuchar.
 */
class WaveshareUsbLink(
    private val manager: UsbManager,
    private val device: UsbDevice,
    private val bitrate: Int = 500_000,
) : CanLink {
    private var connection: UsbDeviceConnection? = null
    private lateinit var cmdOut: UsbEndpoint
    private lateinit var cmdIn: UsbEndpoint
    private lateinit var ch1In: UsbEndpoint
    private lateinit var ch2In: UsbEndpoint

    @Volatile private var closing = false

    override var info: String? = null
        private set

    override fun open() {
        val intf = (0 until device.interfaceCount).map(device::getInterface).firstOrNull { it.endpointCount >= 5 }
            ?: throw IOException("Waveshare: no bulk interface")
        val eps = (0 until intf.endpointCount).map(intf::getEndpoint).filter { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK }
        fun ep(address: Int) = eps.firstOrNull { it.address == address } ?: throw IOException("Waveshare: endpoint 0x%02X missing".format(address))
        cmdOut = ep(WaveshareProtocol.EP_COMMAND_OUT)
        cmdIn = ep(WaveshareProtocol.EP_COMMAND_IN)
        ch1In = ep(WaveshareProtocol.EP_CH1_IN)
        ch2In = ep(WaveshareProtocol.EP_CH2_IN)
        val c = manager.openDevice(device) ?: throw IOException("Waveshare: openDevice failed (permission?)")
        if (!c.claimInterface(intf, true)) {
            c.close()
            throw IOException("Waveshare: claimInterface failed")
        }
        connection = c
        closing = false
        // Lo que haya quedado en la cola de una sesión anterior.
        drain(cmdIn)
        command(WaveshareProtocol.CMD_OPEN, WaveshareProtocol.openData())
        info = command(WaveshareProtocol.CMD_GET_DEV_INFO).let { d ->
            String(d.map { b -> if (b in 32..126) b.toInt().toChar() else ' ' }.toCharArray()).trim().replace(Regex(" +"), " ")
        }
        // Primero INIT, luego START: un INIT después de un START deja el canal mudo.
        command(WaveshareProtocol.CMD_INIT, WaveshareProtocol.initData(0, bitrate))
        command(WaveshareProtocol.CMD_START, WaveshareProtocol.startData(0))
    }

    override fun run(onFrames: (List<CanFrame>) -> Unit) {
        val c = connection ?: throw IOException("Waveshare: not open")
        // El adaptador manda bloques de estado por los dos canales (~5000 por segundo cada uno) y se traba si uno
        // no se vacía. Leerlos todos sería gastar CPU en nada: entre lectura y lectura se espera un poco y el
        // adaptador junta lo que llegue (probado en banco: mismas tramas, 60 veces menos lecturas USB).
        val other = Thread({
            val buf = ByteArray(BUFFER)
            while (!closing) {
                c.bulkTransfer(ch2In, buf, buf.size, TIMEOUT_MS)
                Thread.sleep(DRAIN_PAUSE_MS)
            }
        }, "can-ch2-drain").apply { isDaemon = true; start() }
        val buf = ByteArray(BUFFER)
        var silent = 0L
        try {
            while (!closing) {
                val n = c.bulkTransfer(ch1In, buf, buf.size, TIMEOUT_MS)
                if (n > 0) {
                    silent = 0
                    val frames = WaveshareProtocol.frames(buf, n)
                    if (frames.isNotEmpty()) onFrames(frames) else Thread.sleep(PAUSE_MS)
                } else if (++silent * TIMEOUT_MS > GONE_MS) {
                    // Ni los bloques de estado (llegan cada pocos ms): se desenchufó o se colgó.
                    throw IOException("Waveshare: no data for ${GONE_MS / 1000} s")
                }
            }
        } finally {
            other.join(TIMEOUT_MS * 2L)
        }
    }

    override fun close() {
        closing = true
        val c = connection ?: return
        connection = null
        runCatching { command(WaveshareProtocol.CMD_RESET, WaveshareProtocol.resetData(0), c) }
        runCatching { command(WaveshareProtocol.CMD_CLOSE, WaveshareProtocol.closeData(), c) }
        runCatching { c.close() }
    }

    /** Manda un comando permitido y espera su respuesta; regresa los datos de la respuesta. */
    private fun command(cmd: Int, data: ByteArray = ByteArray(0), c: UsbDeviceConnection = connection ?: throw IOException("Waveshare: not open")): ByteArray {
        val p = WaveshareProtocol.packet(cmd, data)
        if (c.bulkTransfer(cmdOut, p, p.size, 1_000) != p.size) throw IOException("Waveshare: write 0x%04X failed".format(cmd))
        val buf = ByteArray(512)
        val n = c.bulkTransfer(cmdIn, buf, buf.size, 3_000)
        val r = WaveshareProtocol.reply(buf, maxOf(n, 0)) ?: throw IOException("Waveshare: no reply to 0x%04X".format(cmd))
        if (r.cmd != cmd || !r.checksumOk) throw IOException("Waveshare: bad reply to 0x%04X".format(cmd))
        return r.data
    }

    private fun drain(ep: UsbEndpoint) {
        val c = connection ?: return
        val buf = ByteArray(512)
        repeat(4) { if (c.bulkTransfer(ep, buf, buf.size, 20) <= 0) return }
    }

    private companion object {
        const val BUFFER = 2048
        const val TIMEOUT_MS = 200
        const val GONE_MS = 3_000
        /** Espera tras un bloque de estado sin tramas: el adaptador junta hasta ~50 tramas por lectura. */
        const val PAUSE_MS = 5L
        const val DRAIN_PAUSE_MS = 10L
    }
}
