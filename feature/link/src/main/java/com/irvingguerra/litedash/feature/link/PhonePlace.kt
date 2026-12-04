package com.irvingguerra.litedash.feature.link

import org.json.JSONObject

/**
 * Un lugar que el celular compartió (mensaje `place`, PROTOCOLO_LINK.md §5l), ya revisado: un punto ([lat], [lon]) con
 * su nombre y dirección, o un texto que buscar ([query]). Nunca los dos vacíos.
 */
class PhonePlace(
    val id: String,
    val name: String,
    val address: String?,
    val lat: Double?,
    val lon: Double?,
    val query: String?,
) {
    internal companion object {
        private val ID = Regex("[0-9a-f]{32}")
        const val TEXT_MAX = 200

        /** null = no trae nada útil (o un id que no es de 32 hex). */
        fun parse(m: JSONObject): PhonePlace? {
            val id = m.optString("id")
            if (!ID.matches(id)) return null
            val name = m.optString("name").trim().take(TEXT_MAX)
            val address = m.optString("address").trim().take(TEXT_MAX).ifEmpty { null }
            val lat = m.optDouble("lat")
            val lon = m.optDouble("lon")
            val point = !lat.isNaN() && !lon.isNaN() && lat in -90.0..90.0 && lon in -180.0..180.0 && !(lat == 0.0 && lon == 0.0)
            if (point) return PhonePlace(id, name, address, lat, lon, null)
            val query = m.optString("query").trim().take(TEXT_MAX)
            if (query.isEmpty()) return null
            return PhonePlace(id, name, address, null, null, query)
        }
    }
}
