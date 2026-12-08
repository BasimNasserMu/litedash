package com.irvingguerra.litedash.feature.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lo que espera la conexión de un servicio NWD ([NwdBinder]). Auditoría 1.10.2, 09-A1. */
class PendingCallsTest {
    @Test
    fun threeCommandsWithoutAnswerLeaveOnlyTheLast() {
        val pending = PendingCalls<String>()
        pending.add("play", key = 23)
        pending.add("pausa", key = 23)
        pending.add("siguiente", key = 23)
        assertEquals(listOf("siguiente"), pending.drain())
    }

    @Test
    fun readsAreKeptAndOtherKeysToo() {
        val pending = PendingCalls<String>()
        pending.add("leer graves")
        pending.add("play", key = 23)
        pending.add("leer agudos")
        pending.add("pedir canción", key = 60)
        pending.add("pausa", key = 23)
        assertEquals(listOf("leer graves", "leer agudos", "pedir canción", "pausa"), pending.drain())
    }

    @Test
    fun drainEmptiesIt() {
        val pending = PendingCalls<String>()
        pending.add("leer graves")
        pending.drain()
        assertTrue(pending.drain().isEmpty())
    }
}
