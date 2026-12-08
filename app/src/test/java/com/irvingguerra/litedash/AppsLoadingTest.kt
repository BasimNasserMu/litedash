package com.irvingguerra.litedash

import com.irvingguerra.litedash.feature.apps.App
import com.irvingguerra.litedash.feature.apps.appOfKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** #84: mientras carga la lista de apps, la barra y el widget App conservan la app guardada por su clave. */
class AppsLoadingTest {
    @Test
    fun issue84_savedKeyKeepsItsApp() {
        val waze = App("Waze", "com.waze", "com.waze.FreeMapAppActivity")
        val saved = appOfKey(waze.key)
        assertEquals(waze.key, saved?.key)
        // Sin nombre: no se le pregunta nada a Android hasta que llega la lista.
        assertEquals("", saved?.name)
    }

    @Test
    fun issue84_brokenKeysAreSkipped() {
        assertNull(appOfKey(""))
        assertNull(appOfKey("com.waze"))
        assertNull(appOfKey("com.waze/"))
        assertNull(appOfKey("/com.waze.Main"))
    }
}
