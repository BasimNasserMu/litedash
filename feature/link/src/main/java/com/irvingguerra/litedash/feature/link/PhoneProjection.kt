package com.irvingguerra.litedash.feature.link

import org.json.JSONObject

/** El celular proyecta su pantalla (`proj`, PROTOCOLO_LINK §5n): el tamaño del video. */
class PhoneProjection(val width: Int, val height: Int) {
    companion object {
        private const val SIDE_MAX = 4096

        /** null = ya no proyecta (o el mensaje no trae un tamaño que tenga sentido). */
        fun parse(m: JSONObject): PhoneProjection? {
            if (!m.optBoolean("on")) return null
            val w = m.optInt("w")
            val h = m.optInt("h")
            if (w !in 16..SIDE_MAX || h !in 16..SIDE_MAX) return null
            return PhoneProjection(w, h)
        }
    }
}
