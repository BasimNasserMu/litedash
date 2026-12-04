package com.irvingguerra.litedash

import android.content.Context
import com.irvingguerra.litedash.feature.link.PhoneLink
import com.irvingguerra.litedash.feature.map.PlaceCategory
import com.irvingguerra.litedash.feature.map.PlaceKind
import com.irvingguerra.litedash.feature.map.SearchHit
import com.irvingguerra.litedash.feature.navigation.TurnInstruction

/**
 * Lo que manda el celular para navegar (PROTOCOLO_LINK.md §5l y §5m): un lugar compartido desde Maps, Waze o cualquier
 * app abre el mapa en grande con su ruta lista para «Ir» (con un texto, el buscador), y la siguiente vuelta de la app
 * que navega en el celular se ve donde se ve la de una app de la pantalla.
 */
internal fun wirePhoneNavigation(link: PhoneLink, context: Context, deps: () -> Dependencies) {
    // El celular repite el mismo id si reenvía: un lugar ya atendido no vuelve a abrir el mapa.
    val seen = ArrayDeque<String>()
    link.onPlace = place@{ place ->
        if (place.id in seen) return@place
        seen.addLast(place.id)
        if (seen.size > SEEN_MAX) seen.removeFirst()
        val lat = place.lat
        val lon = place.lon
        if (lat != null && lon != null) {
            PlaceRequests.place = SearchHit(place.name, null, null, place.address, PlaceKind.PLACE, PlaceCategory.OTHER, lat, lon, null, false)
            PlaceRequests.route = true
        } else {
            PlaceRequests.route = false
            PlaceRequests.query = place.query
        }
        // LiteDash es la pantalla de inicio: Android la deja ponerse al frente aunque otra app se vea.
        MainActivity.bringToFront(context)
    }
    link.onTurn = { turn ->
        deps().navigation.phone = turn?.let { TurnInstruction("phone:${it.app}", it.title, it.text, it.detail, it.arrow) }
    }
}

/** Cuántos ids de lugares se recuerdan para no repetir. */
private const val SEEN_MAX = 8
