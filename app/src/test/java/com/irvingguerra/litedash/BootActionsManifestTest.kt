package com.irvingguerra.litedash

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [BootLaunch.ACTIONS] (el receptor registrado en vivo) y el `<intent-filter>` de `.BootReceiver` en el manifiesto deben
 * llevar las mismas acciones: si una marca se agrega en un solo lado, su aviso se pierde sin que nada truene.
 */
class BootActionsManifestTest {
    @Test
    fun theManifestAndBootLaunchListTheSameActions() {
        val manifest = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map(::File).first { it.isFile }
        val receiver = Regex("""<receiver\s+android:name="\.BootReceiver".*?</receiver>""", RegexOption.DOT_MATCHES_ALL)
            .find(manifest.readText())!!.value
        val actions = Regex("""<action\s+android:name="([^"]+)"""").findAll(receiver).map { it.groupValues[1] }.toSet()
        assertEquals(BootLaunch.ACTIONS, actions)
    }
}
