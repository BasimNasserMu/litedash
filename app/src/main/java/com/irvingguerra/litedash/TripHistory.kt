// El historial de viajes: cada viaje terminado (cuándo, cuánto y cuánto tiempo en movimiento; nunca por dónde), para
// verlo en LiteDash Connect. Chico y con tope; se puede apagar (Ajustes → Celular).
package com.irvingguerra.litedash

import android.content.Context
import android.util.Log
import java.io.File
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** ¿Se guardan los viajes? Con «Guardar mis viajes» prendido y un celular vinculado (sin celular no hay dónde verlos). */
internal fun keepsTripHistory(switchOn: Boolean, phonePaired: Boolean): Boolean = switchOn && phonePaired

/** Un viaje que ya terminó: horas de pared de su primer y último punto en movimiento, metros y tiempo en movimiento. */
internal data class PastTrip(val start: Long, val end: Long, val meters: Int, val movingMs: Long)

/**
 * [leg] como viaje terminado, con las horas de pared que le tocan ([nowElapsed] y [nowWall] = los dos relojes de este
 * momento); null si aún no es un viaje (ni [MIN_TRIP_METERS] ni [MIN_TRIP_MOVING_MS]: mover el auto en la cochera no cuenta).
 */
internal fun TripLeg.finished(nowElapsed: Long, nowWall: Long): PastTrip? {
    if (startedAt == 0L || meters < MIN_TRIP_METERS || movingMs < MIN_TRIP_MOVING_MS) return null
    val boot = nowWall - nowElapsed
    return PastTrip(boot + startedAt, boot + lastAt, meters.toInt(), movingMs)
}

private const val MIN_TRIP_METERS = 300.0
private const val MIN_TRIP_MOVING_MS = 60_000L

/** Los viajes como texto: uno por renglón, `inicio,fin,metros,ms en movimiento`. Lo que no se entienda se salta. */
internal object TripLog {
    /** Los más recientes que se guardan (un año de dos viajes diarios; ~25 KB). */
    const val KEEP = 720

    fun encode(trips: List<PastTrip>): String = trips.takeLast(KEEP).joinToString("\n") { "${it.start},${it.end},${it.meters},${it.movingMs}" }

    fun decode(text: String): List<PastTrip> = text.lineSequence().mapNotNull { line ->
        // Un campo que no es número salta el renglón entero (si solo se quitara, las columnas se correrían).
        val parts = line.trim().split(',').map { it.toLongOrNull() ?: return@mapNotNull null }
        if (parts.size != 4 || parts[1] < parts[0] || parts[2] < 0 || parts[3] < 0) null
        else PastTrip(parts[0], parts[1], parts[2].coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), parts[3])
    }.toList()
}

/**
 * Los viajes guardados (`files/trips.log`) y el que va en curso (`trips.open`: si la pantalla se apaga a medio viaje,
 * al volver a abrir ese ya es un viaje terminado). Todo el disco va en un solo hilo propio, nunca en el principal.
 */
internal class TripHistory(context: Context, private val io: ExecutorService = Executors.newSingleThreadExecutor()) {
    private val log = File(context.filesDir, "trips.log")
    private val open = File(context.filesDir, "trips.open")

    /** Agrega [trip] al final (y suelta los más viejos que [TripLog.KEEP]). */
    fun add(trip: PastTrip) = io.execute {
        write(log) { TripLog.encode(read(log) + trip) }
        open.delete()
    }

    /** El viaje en curso tal como va (por si la pantalla se apaga antes de que termine). */
    fun keepOpen(trip: PastTrip) = io.execute { write(open) { TripLog.encode(listOf(trip)) } }

    /** Al abrir LiteDash: lo que quedó en curso la vez pasada ya terminó, pasa al historial. */
    fun closeLeftOpen() = io.execute {
        val left = read(open).firstOrNull() ?: return@execute
        write(log) { TripLog.encode(read(log) + left) }
        open.delete()
    }

    /**
     * Los viajes que empezaron después de [since] (hora de pared), del más viejo al más nuevo. Espera su turno en el
     * mismo hilo que escribe (así ve lo que se estuviera guardando, como el viaje que quedó en curso). Bloquea: no en el
     * hilo principal.
     */
    fun since(since: Long): List<PastTrip> = io.submit(Callable { read(log).filter { it.start > since } }).get()

    private fun read(file: File): List<PastTrip> = try {
        if (file.exists()) TripLog.decode(file.readText()) else emptyList()
    } catch (e: IOException) {
        Log.w(LOG_TAG, "No se pudo leer $file", e)
        emptyList()
    }

    private fun write(file: File, text: () -> String) = try {
        replaceFile(file) { it.writeText(text()) }
    } catch (e: IOException) {
        Log.w(LOG_TAG, "No se pudo guardar $file", e)
    }
}
