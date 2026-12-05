package com.irvingguerra.litedash.feature.link

/**
 * Cuántos cuadros por segundo y qué tamaño pedirle al celular según qué tan atrasado va el video (PROTOCOLO_LINK §5n,
 * «Demora»). Sin Android: se le pasa la hora y lo medido, y dice si hay que cambiar algo.
 *
 * Atrasado (cola ≥ 6 o > 220 ms) durante 2 s → un escalón abajo: primero cuadros (30 → 24 → 20 → 15), luego tamaño.
 * Sano (cola ≤ 2 y < 120 ms) durante 20 s → un escalón arriba, al revés. Si tras subir se atrasa antes de 15 s, se queda
 * ahí hasta desconectar. Un cambio cada 4 s a lo más. Emergencia (cola ≥ 20 o > 600 ms) se avisa aparte.
 */
internal class MirrorPace(startMax: Int) {
    enum class Step { NONE, CHANGED, EMERGENCY }

    private val sizes = (listOf(startMax) + SIZES.filter { it < startMax }).distinct()
    private var fpsAt = 0
    private var sizeAt = 0

    val fps get() = FPS[fpsAt]
    val max get() = sizes[sizeAt]

    private var lateSince = -1L
    private var healthySince = -1L
    private var lastChange = Long.MIN_VALUE / 2
    private var lastRise = Long.MIN_VALUE / 2
    private var locked = false

    /** Lo medido a la hora [now] (ms): [queue] cuadros dentro del decodificador y [latency] ms de demora promedio. */
    fun sample(now: Long, queue: Int, latency: Float): Step {
        if (queue >= EMERGENCY_QUEUE || latency > EMERGENCY_MS) {
            lateSince = -1
            healthySince = -1
            return Step.EMERGENCY
        }
        val late = queue >= LATE_QUEUE || latency > LATE_MS
        val healthy = queue <= HEALTHY_QUEUE && latency < HEALTHY_MS
        if (late) {
            healthySince = -1
            if (lateSince < 0) lateSince = now
            if (now - lateSince >= LATE_FOR && now - lastChange >= CHANGE_GAP && down()) {
                if (now - lastRise < RELAPSE) locked = true
                lastChange = now
                lateSince = -1
                return Step.CHANGED
            }
        } else {
            lateSince = -1
            if (!healthy) {
                healthySince = -1
            } else {
                if (healthySince < 0) healthySince = now
                if (!locked && now - healthySince >= HEALTHY_FOR && now - lastChange >= CHANGE_GAP && up()) {
                    lastChange = now
                    lastRise = now
                    healthySince = -1
                    return Step.CHANGED
                }
            }
        }
        return Step.NONE
    }

    private fun down(): Boolean = when {
        fpsAt < FPS.lastIndex -> { fpsAt++; true }
        sizeAt < sizes.lastIndex -> { sizeAt++; true }
        else -> false
    }

    private fun up(): Boolean = when {
        sizeAt > 0 -> { sizeAt--; true }
        fpsAt > 0 -> { fpsAt--; true }
        else -> false
    }

    companion object {
        val FPS = listOf(30, 24, 20, 15)
        val SIZES = listOf(1280, 1024, 960, 720, 640, 480)
        private const val LATE_QUEUE = 6
        private const val LATE_MS = 220f
        private const val HEALTHY_QUEUE = 2
        private const val HEALTHY_MS = 120f
        private const val EMERGENCY_QUEUE = 20
        private const val EMERGENCY_MS = 600f
        private const val LATE_FOR = 2_000L
        private const val HEALTHY_FOR = 20_000L
        private const val CHANGE_GAP = 4_000L
        private const val RELAPSE = 15_000L
    }
}
