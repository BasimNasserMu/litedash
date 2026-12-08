package com.irvingguerra.litedash.feature.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Las vueltas redondeadas de la ruta ([Route.rounded]); la esquina sola la cubre `GuidanceTest`. */
class RouteCurvesTest {
    private val lat0 = 19.43
    private val lon0 = -99.13

    private fun e6(d: Double) = Math.round(d * 1e6).toInt()

    /** Una ruta por [pts] (lat, lon en grados) a 10 m/s, con una vuelta en cada punto de en medio. */
    private fun route(vararg pts: Double): Route {
        val p = IntArray(pts.size) { e6(pts[it]) }
        val n = p.size / 2
        val m = DoubleArray(n)
        for (i in 1 until n) m[i] = m[i - 1] + flatMeters(p, i - 1, i)
        val turns = (0 until n).map { i ->
            val type = when (i) { 0 -> ManeuverType.DEPART; n - 1 -> ManeuverType.ARRIVE; else -> ManeuverType.RIGHT }
            Maneuver(type, 0f, "", i, m[i])
        }
        return Route(p, m.last(), m.last() / 10, "", turns, m, DoubleArray(n) { m[it] / 10 })
    }

    @Test
    fun straightRouteStaysTheSame() {
        val r = route(lat0, lon0, lat0 + 0.001, lon0, lat0 + 0.002, lon0)
        assertSame(r, r.rounded())
    }

    @Test
    fun twoCloseTurnsMakeOneCurveAndKeepBothTurns() {
        // Al norte, a la derecha ~20 m y otra vez al norte: las dos vueltas se enciman en un solo pedazo de curva.
        val dLon = 20 / (RoadGraph.M_PER_DEG * kotlin.math.cos(Math.toRadians(lat0)))
        val r = route(lat0, lon0, lat0 + 0.001, lon0, lat0 + 0.001, lon0 + dLon, lat0 + 0.002, lon0 + dLon)
        val round = r.rounded()
        assertTrue(round.pointCount > r.pointCount)
        assertEquals(r.maneuvers.size, round.maneuvers.size)
        // Las vueltas siguen en orden y sobre la ruta nueva.
        for (k in 1 until round.maneuvers.size) assertTrue(round.maneuvers[k].point >= round.maneuvers[k - 1].point)
        assertEquals(round.pointCount - 1, round.maneuvers.last().point)
        // Metros y segundos crecientes; el último segundo es el de la ruta de antes.
        for (i in 1 until round.pointCount) assertTrue(round.atM[i] >= round.atM[i - 1] && round.atS[i] >= round.atS[i - 1])
        assertEquals(r.atS.last(), round.atS.last(), 1e-9)
        assertEquals(round.distanceM, round.atM.last(), 1e-6)
        // Empieza y termina en el mismo lugar.
        assertEquals(r.points[0], round.points[0])
        assertEquals(r.points[1], round.points[1])
        assertEquals(r.points[r.points.size - 2], round.points[round.points.size - 2])
        assertEquals(r.points[r.points.size - 1], round.points[round.points.size - 1])
    }
}
