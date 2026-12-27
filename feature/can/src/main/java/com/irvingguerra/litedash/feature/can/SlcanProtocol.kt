package com.irvingguerra.litedash.feature.can

/**
 * SLCAN (texto Lawicel) de la LilyGO T-CAN485 con el firmware solo-escucha de CorollaCAN
 * (CorollaCAN/firmware/tcan485). La placa trae un CH9102F (USB CDC, VID 1A86, PID 55D4) a [BAUD].
 * Sin Android: se prueba en la JVM.
 *
 * SOLO ESCUCHA, por construcción: aquí solo se arman cerrar, versión, velocidad y abrir. No hay forma de armar
 * una trama de salida (t/T/r/R); además el controlador CAN de la placa va en modo listen-only y el firmware
 * rechaza esos comandos.
 */
object SlcanProtocol {
    const val VENDOR_ID = 0x1A86
    const val PRODUCT_ID = 0x55D4
    const val BAUD = 921_600

    /** Velocidades del bus que la placa acepta (comando Sn). */
    val BITRATES = mapOf(125_000 to '4', 250_000 to '5', 500_000 to '6', 1_000_000 to '8')

    val CLOSE = cmd("C")
    val VERSION = cmd("v")
    val OPEN = cmd("L")

    fun bitrate(rate: Int): ByteArray = cmd("S" + (BITRATES[rate] ?: throw IllegalArgumentException("bitrate $rate")))

    private fun cmd(s: String): ByteArray {
        // Candado: nada que empiece con t/T/r/R (mandar una trama) puede salir de aquí.
        require(s.isNotEmpty() && s[0] !in "tTrR") { "transmit is not allowed" }
        return (s + "\r").toByteArray(Charsets.US_ASCII)
    }

    /** Una línea `t`/`T` (datos) o `r`/`R` (remota, sin datos) a [CanFrame]; cualquier otra cosa da null. */
    fun parse(line: CharSequence, timeUs: Long): CanFrame? {
        if (line.isEmpty()) return null
        val kind = line[0]
        if (kind !in "tTrR") return null
        val extended = kind == 'T' || kind == 'R'
        val idLen = if (extended) 8 else 3
        if (line.length < 2 + idLen) return null
        val id = hex(line, 1, idLen) ?: return null
        // 8 dígitos caben en Int pero pueden dar negativo (FFFFFFFF = −1): se revisa también eso.
        if (id < 0 || !extended && id > 0x7FF || extended && id > 0x1FFF_FFFF) return null
        val dlc = hex(line, 1 + idLen, 1) ?: return null
        if (dlc > 8) return null
        val remote = kind == 'r' || kind == 'R'
        val data = ByteArray(if (remote) 0 else dlc)
        val start = 2 + idLen
        if (!remote) {
            // Lo que sobre después de los datos es la marca de tiempo (Z1): se ignora.
            if (line.length < start + 2 * dlc) return null
            for (i in 0 until dlc) data[i] = (hex(line, start + 2 * i, 2) ?: return null).toByte()
        }
        return CanFrame(id, extended, data, timeUs)
    }

    private const val DIGITS = "0123456789ABCDEF"

    /** [f] como línea SLCAN (`t1C48…\r`), para el puente local ([CanBridge]). Lo contrario de [parse]. */
    fun format(f: CanFrame): ByteArray {
        val idLen = if (f.extended) 8 else 3
        val n = minOf(f.data.size, 8)
        val out = ByteArray(1 + idLen + 1 + 2 * n + 1)
        var i = 0
        out[i++] = (if (f.extended) 'T' else 't').code.toByte()
        for (k in idLen - 1 downTo 0) out[i++] = DIGITS[(f.id shr (4 * k)) and 0xF].code.toByte()
        out[i++] = DIGITS[n].code.toByte()
        for (k in 0 until n) {
            val b = f.data[k].toInt() and 0xFF
            out[i++] = DIGITS[b shr 4].code.toByte()
            out[i++] = DIGITS[b and 0xF].code.toByte()
        }
        out[i] = '\r'.code.toByte()
        return out
    }

    private fun hex(s: CharSequence, from: Int, len: Int): Int? {
        var v = 0
        for (i in from until from + len) {
            val d = Character.digit(s[i], 16)
            if (d < 0) return null
            v = (v shl 4) or d
        }
        return v
    }

    /** Junta los bytes que llegan por USB en líneas terminadas en `\r` (las respuestas BELL se descartan). */
    class LineSplitter(private val maxLine: Int = 64) {
        private val line = StringBuilder()

        fun feed(buf: ByteArray, n: Int, onLine: (CharSequence) -> Unit) {
            for (i in 0 until n) {
                when (val c = buf[i].toInt().toChar()) {
                    '\r' -> {
                        if (line.isNotEmpty()) onLine(line)
                        line.setLength(0)
                    }
                    '\n', '\u0007' -> Unit
                    else -> if (line.length < maxLine) line.append(c) else line.setLength(0)
                }
            }
        }
    }
}
