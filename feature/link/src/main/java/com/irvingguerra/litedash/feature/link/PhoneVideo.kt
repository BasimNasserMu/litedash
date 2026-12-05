package com.irvingguerra.litedash.feature.link

import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom

/**
 * La segunda conexión, la del video del celular (PROTOCOLO_LINK §5n): saluda con `"ch":"video"` a la misma dirección de
 * la sesión, con la misma llave, y lee cuadros hasta que se cierre. Todo en su propio hilo; [onFrame] corre en ese
 * hilo (el decodificador mete el cuadro ahí mismo), [onEnd] una sola vez al terminar, también ahí.
 */
internal class PhoneVideo(
    private val key: ByteArray,
    private val id: String,
    private val address: String,
    /** Amarra el socket a la red de la sesión (la del celular). */
    private val bind: (Socket) -> Unit,
    private val onFrame: (VideoReader.Frame) -> Unit,
    /** null = se cerró a pedido; [IDLE] = el celular aún no proyecta; si no, el motivo. */
    private val onEnd: (String?) -> Unit,
) {
    @Volatile private var closed = false
    @Volatile private var socket: Socket? = null

    fun start() {
        Thread(::run, "phone-video").apply { isDaemon = true }.start()
    }

    fun close() {
        closed = true
        runCatching { socket?.close() }
    }

    private fun run() {
        val open = Socket()
        socket = open
        val reason = try {
            if (closed) return onEnd(null)
            bind(open)
            val host = address.substringBeforeLast(':')
            val port = address.substringAfterLast(':').toInt()
            open.connect(InetSocketAddress(host, port), CONNECT_MS)
            open.tcpNoDelay = true
            open.receiveBufferSize = RECEIVE_BUFFER
            open.soTimeout = HELLO_MS
            val input = BufferedInputStream(open.getInputStream(), RECEIVE_BUFFER)
            val nc = ByteArray(LinkProtocol.NONCE_BYTES).also(SecureRandom()::nextBytes)
            LinkHello.writePlain(open, LinkHello.hello(id, nc, video = true))
            val answer = JSONObject(LineReader(input).readLine(LinkProtocol.HELLO_LINE_MAX) ?: throw IOException("el celular cerró"))
            if (answer.optString("t") == "error") {
                answer.optString("code").let { if (it == IDLE) IDLE else throw IOException("el celular contestó: $it") }
            } else {
                val ns = LinkHello.check(answer, key, nc)
                LinkHello.auth(open, key, nc, ns)
                // Sin tope de silencio: con la pantalla del celular quieta hay codificadores que no mandan nada. Si el
                // enlace de control se cae, el widget suelta el video y [close] corta esta lectura.
                open.soTimeout = 0
                val reader = VideoReader(DataInputStream(input), LinkProtocol.videoKey(key, nc, ns))
                while (!closed) onFrame(reader.next() ?: break)
                if (closed) null else "el celular cerró el video"
            }
        } catch (e: Exception) {
            if (closed) null else e.message ?: e.javaClass.simpleName
        } finally {
            runCatching { open.close() }
        }
        onEnd(reason)
    }

    companion object {
        const val IDLE = "idle"
        private const val CONNECT_MS = 2_000
        private const val HELLO_MS = 5_000
        private const val RECEIVE_BUFFER = 256 * 1024
    }
}
