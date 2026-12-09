package com.irvingguerra.litedash

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeVerdictTest {
    private val own = "com.irvingguerra.litedash"

    /** Reporte 442E84 (Spreadtrum uis8581a): el rol dice que sí y el botón de Inicio abre `com.android.launcher`. */
    @Test
    fun report442E84_roleHeldButAnotherLauncherOpensIsNotHome() {
        assertFalse(homeVerdict(roleHeld = true, resolved = "com.android.launcher", own = own))
    }

    @Test
    fun roleHeldAndHomeOpensLiteDashIsHome() {
        assertTrue(homeVerdict(roleHeld = true, resolved = own, own = own))
    }

    /** Sin saber qué abre, o si Android pregunta, el rol basta (como antes). */
    @Test
    fun roleHeldWithUnknownOrAskingHomeIsHome() {
        assertTrue(homeVerdict(roleHeld = true, resolved = null, own = own))
        assertTrue(homeVerdict(roleHeld = true, resolved = "android", own = own))
    }

    @Test
    fun roleNotHeldIsNeverHome() {
        assertFalse(homeVerdict(roleHeld = false, resolved = own, own = own))
    }

    /** Sin rol (Android 9 o menos, capas recortadas): lo que abre el botón de Inicio. */
    @Test
    fun withoutRoleTheResolvedHomeDecides() {
        assertTrue(homeVerdict(roleHeld = null, resolved = own, own = own))
        assertFalse(homeVerdict(roleHeld = null, resolved = "android", own = own))
        assertFalse(homeVerdict(roleHeld = null, resolved = "com.android.launcher3", own = own))
    }
}
