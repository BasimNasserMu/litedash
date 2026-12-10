package com.irvingguerra.litedash.feature.music

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Auditoría 1.10.2, 08-A1: tras un cambio de sesiones se reparte la lista completa ([withExtras] vía `sessions()`), no
 * la cruda de Android, así no se pierden el AVRCP, las de los avisos ni la propia.
 */
class SessionExtrasTest {
    /** Una sesión de prueba: su app y su token. */
    private data class S(val pkg: String, val token: String = pkg)

    private fun extras(active: List<S>, notes: Map<String, () -> S?> = emptyMap(), own: S? = null, avrcp: S? = null) =
        withExtras(active, notes, own?.let { o -> o.token to { o } }, avrcp, { it.pkg }, { it.token })

    @Test
    fun afterASessionChangeAvrcpNotesAndOwnAreKept() {
        val maps = S("com.google.android.apps.maps")
        val fm = S("com.nwd.radio")
        val own = S("com.irvingguerra.litedash", "propia")
        val avrcp = S("com.android.bluetooth")
        val list = extras(listOf(maps), mapOf(fm.pkg to { fm }), own, avrcp)
        assertEquals(listOf(maps, fm, own, avrcp), list)
    }

    @Test
    fun withoutExtrasItIsTheActiveListAsIs() {
        val active = listOf(S("a"), S("b"))
        assertEquals(active, extras(active))
    }

    @Test
    fun nothingIsRepeatedAndUnneededSessionsAreNotBuilt() {
        val fm = S("com.nwd.radio")
        val own = S("com.irvingguerra.litedash", "propia")
        val avrcp = S("com.android.bluetooth", "otra")
        var built = 0
        val active = listOf(fm, own, S("com.android.bluetooth"))
        val list = withExtras(active, mapOf(fm.pkg to { built++; fm }), own.token to { built++; own }, avrcp, { it.pkg }, { it.token })
        assertEquals(active, list)
        assertEquals(0, built)
    }
}
