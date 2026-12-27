package com.irvingguerra.litedash.feature.can

import java.io.IOException

/** Una trama recibida del bus. [timeUs]: cuándo llegó a la pantalla (µs, reloj del sistema). */
class CanFrame(val id: Int, val extended: Boolean, val data: ByteArray, val timeUs: Long)

/**
 * Un adaptador CAN que solo escucha: la LilyGO T-CAN485 por USB ([SlcanUsbLink]).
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
