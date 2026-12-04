package com.irvingguerra.litedash.feature.link

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONObject

/**
 * La siguiente vuelta de Google Maps o Waze en el celular (mensaje `turn`, PROTOCOLO_LINK.md §5m): la distancia
 * ([title]), la maniobra ([text]), la llegada ([detail]) y la flecha que dibuja la app.
 */
class PhoneTurn(val app: String, val title: String, val text: String, val detail: String, val arrow: Bitmap?)

/** Lo que dice un `turn` ya acotado (sin la flecha, que se lee aparte). null = ya no navega. */
internal class TurnText(val app: String, val title: String, val text: String, val detail: String) {
    companion object {
        const val TITLE_MAX = 200
        const val TEXT_MAX = 300
        private const val APP_MAX = 64

        fun parse(m: JSONObject): TurnText? {
            val title = m.optString("title").trim().take(TITLE_MAX)
            val text = m.optString("text").trim().take(TEXT_MAX)
            if (title.isEmpty() && text.isEmpty()) return null
            return TurnText(m.optString("app").take(APP_MAX), title, text, m.optString("detail").trim().take(TITLE_MAX))
        }

        /** Sin `arrow` = la misma flecha de antes; `""` = ya no hay; con texto = una nueva (base64 de un PNG). */
        fun arrowChange(m: JSONObject): String? = if (m.has("arrow")) m.optString("arrow") else null
    }
}

/**
 * Arma la vuelta con los `turn` (en el hilo de la conexión): guarda la última flecha, que solo viaja cuando cambia, y
 * la decodifica con tope de tamaño (la manda otra app del celular: no se confía en ella).
 */
internal class TurnReader {
    private var arrow: Bitmap? = null

    fun heard(m: JSONObject): PhoneTurn? {
        TurnText.arrowChange(m)?.let { arrow = decode(it) }
        val text = TurnText.parse(m) ?: run {
            arrow = null
            return null
        }
        return PhoneTurn(text.app, text.title, text.text, text.detail, arrow)
    }

    private fun decode(base64: String): Bitmap? {
        if (base64.isEmpty() || base64.length > ARROW_MAX) return null
        val bytes = runCatching { Base64.decode(base64) }.getOrNull() ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth !in 1..ARROW_SIDE || bounds.outHeight !in 1..ARROW_SIDE) return null
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    private companion object {
        /** El celular la manda a ≤ 96 px; se acepta algo más por si otra versión la manda más grande. */
        const val ARROW_SIDE = 256
        const val ARROW_MAX = 96 * 1024
    }
}
