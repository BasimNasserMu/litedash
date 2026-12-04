package com.irvingguerra.litedash.feature.map

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Los avisos del camino contra un estado real (solo en la Mac: LITEDASH_PROBE_LDM = un .ldm con marcas; PROBE_FAR = salir
 * del tramo de antes; PROBE_SENSE = solo marcas con sentido; PROBE_ROUTES = rutas a imprimir). Por cada tope, radar o alto, traza una ruta que pasa por él
 * y mide qué tan lejos de la marca queda el aviso (debe ser ≤ 15 m) y que de vuelta no se avise.
 */
class AlertBench {
    @Test
    fun probe() {
        val path = System.getenv("LITEDASH_PROBE_LDM") ?: return
        assumeTrue(File(path).isFile)
        val g = RoadGraph.open(File(path))!!
        val router = Router(g)
        // PROBE_ROUTES = «lat,lon,lat,lon;…»: imprime los avisos de esas rutas.
        System.getenv("PROBE_ROUTES")?.split(";")?.forEach { q ->
            val (a, b, c, e) = q.split(",").map { it.trim().toDouble() }
            val r = router.route(a, b, c, e).getOrNull()
            System.getenv("PROBE_DUMP")?.let { f -> r?.let { File(f).writeText((0 until it.pointCount).joinToString("\n") { j -> "${it.atM[j]} ${it.points[2 * j] / 1e6} ${it.points[2 * j + 1] / 1e6}" }) } }
            println("RUTA $q: ${r?.distanceM?.toInt()} m ${r?.alerts?.map { it.kind.name + "@" + it.atM.toInt() + (if (it.value > 0) "(${it.value})" else "") }}")
        }
        val halfOf = IntArray(g.edgeCount) { -1 }
        for (h in 0 until g.halfCount) if (!g.halfReversed(h) && halfOf[g.halfEdge(h)] < 0) halfOf[g.halfEdge(h)] = h
        var tried = 0; var ok = 0; var wrongWay = 0; var wrongWayHit = 0
        for (e in 0 until g.edgeCount) {
            if (tried >= 40) break
            val h = halfOf[e]; if (h < 0 || g.lengthM(e) < 250) continue
            g.marks(e, edge = true) { pos, type, sense, _ ->
                if ((type != 5 && type != 4 && type != 2) || (System.getenv("PROBE_SENSE") != null && sense == 0)) return@marks
                if (tried >= 40) return@marks
                val from = g.halfOrigin(h); val to = g.halfTarget(h)
                val pl = PointList(); pl.add(g.latE6(from), g.lonE6(from)); g.addShape(e, from, to, false, pl)
                val pts = IntArray(pl.size * 2) { if (it % 2 == 0) pl.lat(it / 2) else pl.lon(it / 2) }
                val cum = DoubleArray(pl.size); for (i in 1 until pl.size) cum[i] = cum[i - 1] + flatMeters(pts, i - 1, i)
                fun at(m: Double): Pair<Double, Double> {
                    var i = 1; while (i < pl.size - 1 && cum[i] < m) i++
                    val f = ((m - cum[i - 1]) / (cum[i] - cum[i - 1]).coerceAtLeast(1e-9)).coerceIn(0.0, 1.0)
                    return (pts[2*i-2] + (pts[2*i]-pts[2*i-2]) * f) / 1e6 to (pts[2*i-1] + (pts[2*i+1]-pts[2*i-1]) * f) / 1e6
                }
                val total = cum.last()
                val markM = pos / 65535.0 * total
                if (markM < 60 || markM > total - 60) return@marks
                val (ml, mo) = at(markM)
                var (sl, so) = at(markM - 50); var (el, eo) = at(markM + 50)
                if (System.getenv("PROBE_FAR") != null) {
                    // Sale del tramo de antes: el punto medio entre el cruce de origen y un vecino suyo.
                    var hh = g.firstHalf(from); var nb = -1
                    while (hh < g.firstHalf(from + 1)) { if (g.halfEdge(hh) != e) { nb = g.halfTarget(hh); break }; hh++ }
                    if (nb < 0) return@marks
                    sl = (g.latE6(from) + g.latE6(nb)) / 2e6; so = (g.lonE6(from) + g.lonE6(nb)) / 2e6
                    val far = at((markM + 120).coerceAtMost(total - 5)); el = far.first; eo = far.second
                }
                val kind = RoadAlert.kindOf(type)!!
                fun check(r: Route, aLa: Double, aLo: Double): Double? {
                    if (r.alerts.none { it.kind == kind }) return null
                    var best = 1e9
                    for (al in r.alerts.filter { it.kind == kind }) {
                        var j = 1; while (j < r.pointCount - 1 && r.atM[j] < al.atM) j++
                        val f = ((al.atM - r.atM[j-1]) / (r.atM[j]-r.atM[j-1]).coerceAtLeast(1e-9)).coerceIn(0.0, 1.0)
                        val la = (r.points[2*j-2] + (r.points[2*j]-r.points[2*j-2])*f)
                        val lo = (r.points[2*j-1] + (r.points[2*j+1]-r.points[2*j-1])*f)
                        val d = flatMeters(intArrayOf(la.toInt(), lo.toInt(), (aLa*1e6).toInt(), (aLo*1e6).toInt()), 0, 1)
                        if (d < best) best = d
                    }
                    return best
                }
                if (sense != 2) {
                    tried++
                    val r = router.route(sl, so, el, eo).getOrNull()
                    val d = r?.let { check(it, ml, mo) }
                    if (d != null && d < 15) ok++
                    println("e=$e tipo=$type sentido=$sense ida: ruta=${r?.distanceM?.toInt()} m distancia al aviso=${d?.toInt()} alertas=${r?.alerts?.map { it.kind.name + "@" + it.atM.toInt() }}")
                }
                if (sense == 1) {
                    val r = router.route(el, eo, sl, so).getOrNull()
                    if (r != null) { wrongWay++; val d = check(r, ml, mo); if (d != null && d < 15) wrongWayHit++
                        println("   vuelta: ruta=${r.distanceM.toInt()} alertas=${r.alerts.map { it.kind.name + "@" + it.atM.toInt() }}") }
                }
            }
        }
        println("RESUMEN probados=$tried bien=$ok contrasentido=$wrongWay avisados_mal=$wrongWayHit")
    }
}
