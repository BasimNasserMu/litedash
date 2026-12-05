package com.irvingguerra.litedash.feature.link

import com.irvingguerra.litedash.feature.link.MirrorPace.Step
import org.junit.Assert.assertEquals
import org.junit.Test

class MirrorPaceTest {
    /** Muestras cada 250 ms de [from] a [to] con lo mismo; regresa los pasos que no fueron NONE. */
    private fun MirrorPace.run(from: Long, to: Long, queue: Int, latency: Float): List<Step> =
        (from..to step 250).map { sample(it, queue, latency) }.filter { it != Step.NONE }

    @Test
    fun lateForTwoSecondsDropsFramesFirstThenSize() {
        val pace = MirrorPace(1280)
        assertEquals(listOf(Step.CHANGED), pace.run(0, 2_000, 7, 100f))
        assertEquals(24, pace.fps)
        // Un cambio cada 4 s a lo más.
        assertEquals(emptyList<Step>(), pace.run(2_250, 5_000, 7, 100f))
        pace.run(5_250, 30_000, 7, 300f)
        assertEquals(15, pace.fps)
        assertEquals(true, pace.max < 1280)
    }

    @Test
    fun shortHiccupsChangeNothing() {
        val pace = MirrorPace(1024)
        for (t in 0L..20_000L step 250) pace.sample(t, if (t % 1_500 < 1_000) 8 else 1, 50f)
        assertEquals(30, pace.fps)
        assertEquals(1024, pace.max)
    }

    @Test
    fun healthyForTwentySecondsStepsBackUp() {
        val pace = MirrorPace(1280)
        pace.run(0, 2_000, 7, 100f)
        assertEquals(24, pace.fps)
        assertEquals(emptyList<Step>(), pace.run(2_250, 21_000, 1, 50f))
        assertEquals(listOf(Step.CHANGED), pace.run(21_250, 23_000, 1, 50f))
        assertEquals(30, pace.fps)
    }

    @Test
    fun relapsingSoonAfterRisingLocksTheStep() {
        val pace = MirrorPace(1280)
        pace.run(0, 2_000, 7, 100f) // 24
        pace.run(2_250, 23_000, 1, 50f) // sube a 30 cerca de los 22 s
        pace.run(23_250, 30_000, 7, 100f) // se atrasa antes de 15 s: baja y se queda
        assertEquals(24, pace.fps)
        assertEquals(emptyList<Step>(), pace.run(30_250, 120_000, 1, 50f))
        assertEquals(24, pace.fps)
    }

    @Test
    fun emergencyIsReportedRightAway() {
        val pace = MirrorPace(720)
        assertEquals(Step.EMERGENCY, pace.sample(0, 25, 50f))
        assertEquals(Step.EMERGENCY, pace.sample(1, 0, 700f))
        assertEquals(30, pace.fps)
    }

    @Test
    fun theWidgetSizeIsTheTopStep() {
        val pace = MirrorPace(800)
        pace.run(0, 60_000, 7, 300f)
        assertEquals(15, pace.fps)
        assertEquals(480, pace.max)
        val sizes = mutableListOf(pace.max)
        assertEquals(true, sizes.all { it <= 800 })
    }
}
