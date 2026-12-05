package com.irvingguerra.litedash.feature.link

import org.json.JSONObject
import java.io.IOException
import java.net.Socket

/** Las piezas del saludo (§3) que comparten la conexión de control y la de video (§5n). */
internal object LinkHello {
    /** Una línea en claro (solo en el saludo). */
    fun writePlain(open: Socket, message: JSONObject) {
        open.getOutputStream().run {
            write((message.toString() + "\n").toByteArray(Charsets.UTF_8))
            flush()
        }
    }

    /** El `hello` de la pantalla; [video] = la segunda conexión, la del video. */
    fun hello(id: String, nc: ByteArray, video: Boolean = false): JSONObject =
        JSONObject().put("t", "hello").put("v", LinkProtocol.VERSION).put("id", id).put("nc", Base64.encode(nc))
            .apply { if (video) put("ch", "video") }

    /** Revisa el `hello` del celular (versión y que tenga la llave); regresa su `ns` o lanza. */
    fun check(answer: JSONObject, key: ByteArray, nc: ByteArray): ByteArray {
        if (answer.optString("t") != "hello" || answer.optInt("v") != LinkProtocol.VERSION) throw IOException("saludo desconocido")
        val ns = Base64.decode(answer.getString("ns"))
        if (ns.size != LinkProtocol.NONCE_BYTES) throw IOException("saludo desconocido")
        if (!LinkProtocol.sameMac(LinkProtocol.phoneMac(key, nc, ns), Base64.decode(answer.getString("mac")))) throw IOException("la llave no coincide")
        return ns
    }

    /** La prueba de la pantalla (`auth`). */
    fun auth(open: Socket, key: ByteArray, nc: ByteArray, ns: ByteArray) {
        writePlain(open, JSONObject().put("t", "auth").put("mac", Base64.encode(LinkProtocol.screenMac(key, nc, ns))))
    }
}
