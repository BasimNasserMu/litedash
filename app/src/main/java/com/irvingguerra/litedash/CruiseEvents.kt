package com.irvingguerra.litedash

/** Qué le pasó al crucero (lo que dice el aviso). */
internal enum class CruiseKind { READY, SET, UP, DOWN, RESUMED, CANCELLED, OFF }

/** Un aviso: qué pasó, a qué velocidad (km/h) y cuánto cambió con +/- (km/h, siempre positivo). */
internal data class CruiseEvent(val kind: CruiseKind, val speed: Int?, val delta: Int = 0)

/**
 * Del estado del crucero que llega del CAN (prendido, sosteniendo, velocidad fijada) a avisos: solo los cambios, nunca
 * al llegar los primeros datos ni con datos faltantes (null = el CAN no dice nada: se calla).
 *
 * El auto manda la velocidad fijada también en pausa (la que retomaría con RES): así se distingue Retomar de Fijar.
 * Justo al fijar, la velocidad puede llegar una trama después: un cambio en [SETTLE_MS] corrige el mismo aviso en vez
 * de contarse como +/-. Varios toques seguidos de +/- (dentro de [SERIES_MS]) suman en un solo aviso.
 */
internal class CruiseEvents {
    private var main: Boolean? = null
    private var engaged: Boolean? = null
    private var set: Int? = null
    /** La velocidad que tenía al pausarse (para reconocer Retomar). */
    private var pausedAt: Int? = null
    /** El último aviso y cuándo, para corregirlo o sumarle toques. */
    private var last: CruiseEvent? = null
    private var lastAt = 0L
    private var seriesFrom: Int? = null

    fun update(main: Boolean?, engaged: Boolean?, set: Int?, now: Long): CruiseEvent? {
        val pm = this.main
        val pe = this.engaged
        val ps = this.set
        this.main = main
        this.engaged = engaged
        this.set = set
        // Sin datos o recién llegados: no hay "antes" con qué comparar.
        if (main == null || pm == null) return null
        val event = when {
            pm && !main -> CruiseEvent(CruiseKind.OFF, null).also { pausedAt = null }
            !pm && main -> CruiseEvent(CruiseKind.READY, null)
            !main || engaged == null || pe == null -> null
            !pe && engaged -> {
                val kind = if (pausedAt != null && pausedAt == set) CruiseKind.RESUMED else CruiseKind.SET
                pausedAt = null
                CruiseEvent(kind, set)
            }
            pe && !engaged -> {
                pausedAt = set ?: ps
                CruiseEvent(CruiseKind.CANCELLED, ps ?: set)
            }
            engaged && set != null && ps != null && set != ps -> changed(ps, set, now)
            else -> null
        } ?: return null
        last = event
        lastAt = now
        return event
    }

    /** La velocidad fijada cambió sosteniendo: corrige el aviso de recién fijado o cuenta un +/-. */
    private fun changed(from: Int, to: Int, now: Long): CruiseEvent {
        val prev = last
        if (prev != null && now - lastAt < SETTLE_MS && (prev.kind == CruiseKind.SET || prev.kind == CruiseKind.RESUMED)) {
            return prev.copy(speed = to)
        }
        val inSeries = prev != null && now - lastAt < SERIES_MS && (prev.kind == CruiseKind.UP || prev.kind == CruiseKind.DOWN)
        val start = if (inSeries) seriesFrom ?: from else from
        seriesFrom = start
        if (to == start) return CruiseEvent(CruiseKind.SET, to)
        return CruiseEvent(if (to > start) CruiseKind.UP else CruiseKind.DOWN, to, kotlin.math.abs(to - start))
    }

    private companion object {
        const val SETTLE_MS = 1_500L
        const val SERIES_MS = 4_000L
    }
}
