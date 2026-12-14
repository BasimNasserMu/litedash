package com.irvingguerra.litedash.feature.can

/** Una trama recibida del bus. [timeUs]: reloj del adaptador (µs), no el del teléfono. */
class CanFrame(val id: Int, val extended: Boolean, val data: ByteArray, val timeUs: Long)

/**
 * Protocolo USB del Waveshare USB-CAN-FD-B (VID 04D8, PID 0053), sacado de su librería de Linux y probado en el
 * adaptador (CorollaCAN/docs/waveshare-usb-protocol.md). Sin Android: se prueba en la JVM.
 *
 * SOLO ESCUCHA, por construcción: aquí solo se arman OPEN, GET_DEV_INFO, INIT (siempre en modo listen-only),
 * START, RESET y CLOSE. El comando de enviar (0x8004) no existe en este archivo y [packet] rechaza cualquier
 * otro: el adaptador nunca pone nada en el bus del auto.
 */
object WaveshareProtocol {
    const val VENDOR_ID = 0x04D8
    const val PRODUCT_ID = 0x0053

    /** Comandos (OUT) y sus respuestas (IN). */
    const val EP_COMMAND_OUT = 0x01
    const val EP_COMMAND_IN = 0x81

    /** Tramas recibidas: canal 0 (CH1, el del auto) y canal 1 (CH2). Hay que vaciar los dos o el adaptador se traba. */
    const val EP_CH1_IN = 0x82
    const val EP_CH2_IN = 0x83

    const val CMD_OPEN = 0x8001
    const val CMD_INIT = 0x8002
    const val CMD_START = 0x8003
    const val CMD_GET_DEV_INFO = 0x8005
    const val CMD_RESET = 0x8009
    const val CMD_CLOSE = 0x800A
    private val ALLOWED = setOf(CMD_OPEN, CMD_INIT, CMD_START, CMD_GET_DEV_INFO, CMD_RESET, CMD_CLOSE)

    /** Modo del controlador: 1 = solo escuchar (no da ACK, no manda errores, no transmite). Fijo. */
    const val MODE_LISTEN_ONLY = 1

    /** Tipo de aparato que la librería pone en RESET (USBCANFD-200U). */
    private const val DEVICE_TYPE = 41

    /** Velocidad nominal → palabra de tiempos (reloj de 60 MHz), de la tabla de la librería. */
    val BITRATES = mapOf(
        1_000_000 to 0x00022E0B, 800_000 to 0x00023A0E, 500_000 to 0x00025E17,
        250_000 to 0x0014BE2F, 125_000 to 0x0114BE2F, 100_000 to 0x0314761D, 50_000 to 0x0314EE3B,
    )

    /** Fase de datos a 2 Mbit/s (no se usa con CAN clásico, pero el INIT la lleva). */
    private const val DATA_BITRATE_2M = 0x01010A02

    private val DLC_LENGTH = intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 12, 16, 20, 24, 32, 48, 64)

    private const val CLASSIC_RECORD = 21
    private const val FD_RECORD = 76
    private const val MARKER = 0x55

    /** Un paquete de comando: BE EF | n | 1 | 1 | cmd | datos | suma | DE AD, todo big-endian. */
    fun packet(cmd: Int, data: ByteArray = ByteArray(0)): ByteArray {
        require(cmd in ALLOWED) { "command 0x%04X not allowed (listen-only)".format(cmd) }
        val n = data.size
        val out = ByteArray(12 + n)
        put16(out, 0, 0xBEEF)
        put16(out, 2, n)
        out[4] = 1
        out[5] = 1
        put16(out, 6, cmd)
        data.copyInto(out, 8)
        put16(out, 8 + n, checksum(cmd, data, 1, 1))
        put16(out, 10 + n, 0xDEAD)
        return out
    }

    /** n + cmd + cmd + (todos<<8) + (este<<8) + Σ palabras big-endian de los datos + 0xBEAD (16 bits). */
    fun checksum(cmd: Int, data: ByteArray, all: Int, current: Int): Int {
        var s = data.size + cmd + cmd + (all shl 8) + (current shl 8) + 0xBEAD
        for (i in 0 until data.size / 2) s += (u8(data[2 * i]) shl 8) or u8(data[2 * i + 1])
        return s and 0xFFFF
    }

    class Reply(val cmd: Int, val data: ByteArray, val checksumOk: Boolean)

    /** Lee una respuesta; null = no es un paquete (corto, sin BE EF o largo imposible). */
    fun reply(buf: ByteArray, length: Int = buf.size): Reply? {
        if (length < 12 || get16(buf, 0) != 0xBEEF) return null
        val n = get16(buf, 2)
        if (n > 500 || length < 12 + n) return null
        val cmd = get16(buf, 6)
        val data = buf.copyOfRange(8, 8 + n)
        val ok = get16(buf, 8 + n) == checksum(cmd, data, u8(buf[4]), u8(buf[5])) && get16(buf, 10 + n) == 0xDEAD
        return Reply(cmd, data, ok)
    }

    /** OPEN: 32 bytes que empiezan con DE FF. La librería mete un reto; la respuesta solo prueba que es original. */
    fun openData(): ByteArray = ByteArray(32).also { it[0] = 0xDE.toByte(); it[1] = 0xFF.toByte() }

    /** INIT de un canal en modo solo escuchar, aceptando todo, sin resistencia de terminación. */
    fun initData(channel: Int, bitrate: Int): ByteArray {
        val timing = requireNotNull(BITRATES[bitrate]) { "unsupported bitrate $bitrate" }
        val p = ByteArray(32)
        p[0] = 0x55
        p[1] = 0x02
        p[2] = channel.toByte()
        p[3] = 1                                   // controlador CAN FD (también lee CAN clásico)
        p[4] = MODE_LISTEN_ONLY.toByte()
        p[5] = 0                                   // filtro
        put32(p, 6, 0)                             // acc_code
        put32(p, 10, -1)                           // acc_mask: todo pasa
        put32(p, 18, timing)
        put32(p, 22, DATA_BITRATE_2M)
        // 26..29 brp = 0; 30 banderas (0x80 FD no ISO, 0x40 resistencia) = 0: el auto ya está terminado.
        return p
    }

    fun startData(channel: Int) = byteArrayOf(0x55, 0x80.toByte(), 0x03, if (channel != 0) 1 else 0)

    fun resetData(channel: Int) = byteArrayOf(0x55, 0x09, DEVICE_TYPE.toByte(), 0, channel.toByte(), 0, 0, 0)

    fun closeData() = byteArrayOf(0x55, 0x0A)

    /**
     * Las tramas de una lectura del canal. Llegan registros de 21 bytes (CAN clásico) o de 76 (FD); lo demás
     * (los bloques de estado de 8 bytes en ceros que manda todo el tiempo) se ignora, igual que la librería.
     */
    fun frames(buf: ByteArray, length: Int = buf.size): List<CanFrame> {
        if (length < 8) return emptyList()
        val fdf = u8(buf[6]) and 0x20 != 0
        val size = when {
            length % CLASSIC_RECORD == 0 && !fdf -> CLASSIC_RECORD
            length % FD_RECORD == 0 && fdf -> FD_RECORD
            else -> return emptyList()
        }
        val out = ArrayList<CanFrame>(length / size)
        var o = 0
        while (o + size <= length) {
            record(buf, o, size)?.let(out::add)
            o += size
        }
        return out
    }

    /**
     * Un registro. Cabecera M_CAN little-endian: palabra 0 = id (bit 30 = extendido), palabra 1 = DLC en los bits
     * 16-19. Del id estándar solo valen los 11 bits de arriba y de los datos solo los primeros DLC: el resto trae
     * basura de tramas anteriores. Tiempo: u32 al final, en pasos de 100 µs.
     */
    private fun record(b: ByteArray, o: Int, size: Int): CanFrame? {
        if (size == CLASSIC_RECORD && u8(b[o + 16]) != MARKER) return null
        val w0 = le32(b, o)
        val w1 = le32(b, o + 4)
        val extended = w0 and 0x40000000 != 0
        val id = if (extended) w0 and 0x1FFFFFFF else (w0 ushr 18) and 0x7FF
        val len = minOf(DLC_LENGTH[(w1 ushr 16) and 0xF], if (size == CLASSIC_RECORD) 8 else 64)
        val ts = le32(b, o + size - 4).toLong() and 0xFFFFFFFFL
        return CanFrame(id, extended, b.copyOfRange(o + 8, o + 8 + len), ts * 100)
    }

    private fun u8(b: Byte) = b.toInt() and 0xFF
    private fun get16(b: ByteArray, o: Int) = (u8(b[o]) shl 8) or u8(b[o + 1])
    private fun le32(b: ByteArray, o: Int) = u8(b[o]) or (u8(b[o + 1]) shl 8) or (u8(b[o + 2]) shl 16) or (u8(b[o + 3]) shl 24)

    private fun put16(b: ByteArray, o: Int, v: Int) {
        b[o] = (v ushr 8).toByte()
        b[o + 1] = v.toByte()
    }

    private fun put32(b: ByteArray, o: Int, v: Int) {
        b[o] = (v ushr 24).toByte()
        b[o + 1] = (v ushr 16).toByte()
        b[o + 2] = (v ushr 8).toByte()
        b[o + 3] = v.toByte()
    }
}
