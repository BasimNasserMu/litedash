package com.irvingguerra.litedash.feature.map

import kotlin.math.abs

/** La calle por la que vas: su estado ([pack]), su tramo ([edge]) y su límite ([limitKmh] km/h; 0 = la calle no lo dice). */
data class RoadHere(val pack: String, val edge: Int, val limitKmh: Int)

/**
 * El tramo de [graph] por el que vas en ([lat], [lon]): el más cercano a [MATCH_M] metros que va hacia [headingDeg] (en
 * cualquiera de sus dos sentidos: el límite es el mismo). Se descartan hasta [MATCH_TRIES] tramos que no van hacia donde vas
 * (la calle que cruza, una lateral en curva); sin rumbo, el más cercano.
 */
internal fun roadMatch(graph: RoadGraph, lat: Double, lon: Double, headingDeg: Float?): Snap? {
    val skip = HashSet<Int>()
    repeat(MATCH_TRIES) {
        val s = graph.snap(lat, lon, MATCH_M, skip) ?: return null
        if (headingDeg == null || alongRoad(s.bearing, headingDeg)) return s
        skip += s.edge
    }
    return null
}

/** ¿Vas por una calle que apunta a [roadDeg] yendo hacia [headingDeg]? (En cualquiera de sus dos sentidos.) */
internal fun alongRoad(roadDeg: Float, headingDeg: Float): Boolean {
    var d = abs(roadDeg - headingDeg) % 360f
    if (d > 180f) d = 360f - d
    return d <= MATCH_ANGLE || d >= 180f - MATCH_ANGLE
}

/** Hasta dónde se busca la calle por la que vas (el GPS en el auto suele andar a 5–15 m). */
private const val MATCH_M = 30.0

/** Cuántos tramos que no van hacia donde vas se descartan antes de rendirse. */
private const val MATCH_TRIES = 4

/** Lo más que se desvía tu rumbo de la calle y sigue contando como ir por ella (grados). */
private const val MATCH_ANGLE = 40f
