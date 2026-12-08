package com.irvingguerra.litedash.feature.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Lo que la pantalla espera del celular (§5f y §5k). Auditoría 1.10.2 (bloques 06-A2 y 13-A6): al conectar con un auto y
 * una foto de fondo pendientes, la espera de uno borraba la del otro y la foto se perdía con `wall ok:false`.
 */
class PackageExpectationsTest {
    @Test
    fun theCarAndTheWallpaperAreAwaitedApart() {
        val e = PackageExpectations()
        e.expect("w1", PhoneLink.KIND_WALL, 300)
        e.expect("toyota/corolla", "car", 2_000)
        assertEquals(300L, e.of("w1", PhoneLink.KIND_WALL)?.bytes)
        assertEquals(2_000L, e.of("toyota/corolla", "car")?.bytes)
        // Dejar de esperar el auto no toca la foto, y al revés.
        e.forget("car")
        assertNull(e.of("toyota/corolla", "car"))
        assertEquals(300L, e.of("w1", PhoneLink.KIND_WALL)?.bytes)
    }

    @Test
    fun onlyTheIdAndKindThatWereAskedFor() {
        val e = PackageExpectations()
        e.expect("w1", PhoneLink.KIND_WALL, 300)
        assertNull(e.of("w2", PhoneLink.KIND_WALL))
        assertNull(e.of("w1", "car"))
        // Otra foto del mismo tipo reemplaza a la anterior.
        e.expect("w2", PhoneLink.KIND_WALL, 10)
        assertNull(e.of("w1", PhoneLink.KIND_WALL))
        assertEquals(10L, e.of("w2", PhoneLink.KIND_WALL)?.bytes)
    }

    @Test
    fun clearForgetsEverything() {
        val e = PackageExpectations()
        e.expect("w1", PhoneLink.KIND_WALL, 300)
        e.expect("a", "finish", 5)
        e.clear()
        assertNull(e.of("w1", PhoneLink.KIND_WALL))
        assertNull(e.of("a", "finish"))
    }

    // Connect manda la foto y el paquete del auto por hilos distintos: sus partes se pueden mezclar. Cada uno lleva su
    // propio orden ([PackageParts] por tipo, como hace PhoneLink), así que ninguno echa a perder al otro.
    @Test
    fun interleavedCarAndWallpaperPartsBothArrive() {
        val car = PackageParts()
        val wall = PackageParts()
        assertEquals(PackageParts.Step.FIRST, car.take("toyota/corolla", "car", 0, 3, 10))
        assertEquals(PackageParts.Step.FIRST, wall.take("w1", PhoneLink.KIND_WALL, 0, 2, 10))
        assertEquals(PackageParts.Step.MORE, car.take("toyota/corolla", "car", 1, 3, 10))
        assertEquals(PackageParts.Step.LAST, wall.take("w1", PhoneLink.KIND_WALL, 1, 2, 10))
        assertEquals(PackageParts.Step.LAST, car.take("toyota/corolla", "car", 2, 3, 10))
    }
}
