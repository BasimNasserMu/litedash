package com.irvingguerra.litedash.feature.can

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Puente local: las mismas tramas que LiteDash recibe de la LilyGO, en SLCAN por TCP en 127.0.0.1:[port]. Sirve
 * para que otra cosa en la misma pantalla (una terminal, un script con root) lea el bus mientras LiteDash tiene
 * el USB, sin Wi-Fi. Solo en loopback: desde la red no se alcanza.
 *
 * Mismo protocolo que la placa: `L`/`O` abre el flujo de ese cliente, `C` lo cierra, `v` versión. SOLO LECTURA:
 * t/T/r/R (mandar tramas) contestan BELL, y la velocidad no se cambia desde aquí (`S6` = la actual, OK).
 * Un cliente lento no frena a LiteDash: lo que no cabe en su cola se tira y se cuenta en [drops].
 */
class CanBridge(private val port: Int = PORT, private val version: () -> String?) {
    private class Client(val socket: Socket) {
        @Volatile var open = false
        val queue = ArrayBlockingQueue<ByteArray>(QUEUE)
    }

    private val clients = CopyOnWriteArrayList<Client>()
    private var server: ServerSocket? = null
    @Volatile private var running = false
    val drops = AtomicLong()

    /** Clientes conectados ahora (para la pantalla). */
    val clientCount: Int get() = clients.size

    @Synchronized fun start() {
        if (running) return
        running = true
        // Abrir el puerto también es red: en su hilo, no en el principal.
        Thread({
            val s = try {
                ServerSocket(port, 4, InetAddress.getLoopbackAddress())
            } catch (_: IOException) {
                running = false
                return@Thread // el puerto está ocupado: sin puente, LiteDash sigue igual
            }
            synchronized(this) {
                if (!running) { runCatching { s.close() }; return@Thread }
                server = s
            }
            while (running) {
                val sock = try { s.accept() } catch (_: IOException) { break }
                if (clients.size >= MAX_CLIENTS) {
                    runCatching { sock.getOutputStream().write("busy\r".toByteArray()); sock.close() }
                    continue
                }
                serve(Client(sock.apply { tcpNoDelay = true }))
            }
        }, "can-bridge").apply { isDaemon = true; start() }
    }

    @Synchronized fun stop() {
        running = false
        runCatching { server?.close() }
        server = null
        for (c in clients) runCatching { c.socket.close() }
        clients.clear()
    }

    /** Hilo de lectura del USB: copia las tramas a los clientes abiertos sin bloquearse. */
    fun publish(frames: List<CanFrame>) {
        if (clients.isEmpty()) return
        var lines: List<ByteArray>? = null
        for (c in clients) {
            if (!c.open) continue
            val l = lines ?: frames.map(SlcanProtocol::format).also { lines = it }
            for (line in l) if (!c.queue.offer(line)) drops.incrementAndGet()
        }
    }

    private fun serve(c: Client) {
        clients += c
        val out = c.socket.getOutputStream()
        val lock = Any()
        fun send(b: ByteArray) = synchronized(lock) { out.write(b); out.flush() }
        fun drop() {
            clients -= c
            runCatching { c.socket.close() }
        }
        // escritor: vacía la cola del cliente
        Thread({
            try {
                val batch = ArrayList<ByteArray>(256)
                while (running && !c.socket.isClosed) {
                    val first = c.queue.poll(200, TimeUnit.MILLISECONDS) ?: continue
                    batch.clear()
                    batch += first
                    c.queue.drainTo(batch, 255)
                    synchronized(lock) {
                        for (b in batch) out.write(b)
                        out.flush()
                    }
                }
            } catch (_: Exception) {
            } finally {
                drop()
            }
        }, "can-bridge-out").apply { isDaemon = true; start() }
        // lector: comandos del cliente
        Thread({
            try {
                val input = c.socket.getInputStream()
                val line = StringBuilder()
                while (running) {
                    val b = input.read()
                    if (b < 0) break
                    val ch = b.toChar()
                    if (ch != '\r' && ch != '\n') {
                        if (line.length < 32) line.append(ch)
                        continue
                    }
                    if (line.isEmpty()) continue
                    send(reply(c, line.toString()).toByteArray(Charsets.UTF_8))
                    line.setLength(0)
                }
            } catch (_: Exception) {
            } finally {
                drop()
            }
        }, "can-bridge-in").apply { isDaemon = true; start() }
    }

    private fun reply(c: Client, cmd: String): String = when (cmd[0]) {
        'O', 'L' -> { c.open = true; "\r" }
        'C' -> { c.open = false; c.queue.clear(); "\r" }
        'S' -> if (cmd == "S6") "\r" else BELL // el bus va a 500k; no se cambia desde el puente
        'v' -> "vlitedash-bridge ${version() ?: "no adapter"}\r"
        'V' -> "V1013\r"
        'N' -> "NLDB1\r"
        'F' -> "F00\r"
        'Z', 'M', 'm', 'X', 'W' -> "\r"
        else -> BELL // t/T/r/R incluidos: este puente no manda tramas
    }

    companion object {
        const val PORT = 35_001
        private const val MAX_CLIENTS = 4
        /** ~2 s del bus del auto por cliente. */
        private const val QUEUE = 2_500
        private const val BELL = "\u0007"
    }
}
