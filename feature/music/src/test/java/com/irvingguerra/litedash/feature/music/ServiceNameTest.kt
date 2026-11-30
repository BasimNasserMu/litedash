package com.irvingguerra.litedash.feature.music

import com.irvingguerra.litedash.feature.musica.ServicioMusica
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * El permiso de «acceso a notificaciones» que ya dio cada usuario está guardado en Android con el nombre completo del
 * servicio. Si la clase cambia de nombre o de paquete, todos lo pierden y la música deja de verse hasta que lo den otra vez.
 */
class ServiceNameTest {
    private val name = "com.irvingguerra.litedash.feature.musica.ServicioMusica"

    @Test
    fun theClassKeepsItsName() = assertEquals(name, ServicioMusica::class.java.name)

    @Test
    fun theManifestDeclaresThatSameName() {
        val manifest = listOf("src/main/AndroidManifest.xml", "feature/music/src/main/AndroidManifest.xml").map(::File).first { it.isFile }
        assertTrue(manifest.readText().contains("android:name=\"$name\""))
    }
}
