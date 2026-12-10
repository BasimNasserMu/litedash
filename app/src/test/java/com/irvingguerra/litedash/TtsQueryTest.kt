package com.irvingguerra.litedash

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Issue #88: sin la consulta de `TTS_SERVICE` en `<queries>`, Android 11+ esconde los motores de texto a voz y la guía
 * se queda muda (y el aviso de «sin motor» sale aunque haya uno). Parece solo para el aviso: que nadie la quite.
 */
class TtsQueryTest {
    @Test
    fun issue88_manifestQueriesDeclareTtsService() {
        val manifest = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map(::File).first { it.isFile }
        val queries = manifest.readText().substringAfter("<queries>").substringBefore("</queries>")
        assertTrue(queries.contains("android:name=\"android.intent.action.TTS_SERVICE\""))
    }
}
