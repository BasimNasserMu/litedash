package com.irvingguerra.litedash

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.irvingguerra.litedash.core.ui.Button
import com.irvingguerra.litedash.core.ui.Label
import com.irvingguerra.litedash.core.ui.LocalColors
import com.irvingguerra.litedash.core.ui.Typography
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Prueba de desarrollo (solo lectura, sin traducir): escucha el bus CAN por el conector OBD para encontrar los
 * mensajes del control crucero. Cada sesión va a un archivo en la carpeta de la app (se baja por ADB:
 * /sdcard/Android/data/<paquete>/files/can-listen-*.txt), con el tiempo en ms y las marcas del usuario
 * ("MARK SET") justo después de mover la palanca.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CanListenCard(d: Dependencies) {
    val c = LocalColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session = remember { CanSession() }
    var listening by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Idle") }
    var lines by remember { mutableIntStateOf(0) }
    // Salir de la pantalla corta la escucha (el adaptador vuelve a los medidores).
    DisposableEffect(Unit) { onDispose { session.stop = true } }

    /** Abre el archivo de la sesión y corre [run] (escuchar o escanear); al final dice dónde quedó. */
    fun begin(label: String, run: suspend () -> Boolean) {
        if (listening) return
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        val file = File(dir, "can-listen-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".txt")
        session.open(file)
        session.stop = false
        listening = true
        lines = 0
        status = "Running: $label…"
        session.write("# $label  ${Date()}")
        scope.launch {
            val ok = run()
            session.close()
            listening = false
            status = if (ok) "Saved ${file.name} ($lines lines)" else "No adapter connected"
        }
    }

    val onLine: (String) -> Unit = { line -> session.write(line); lines++ }
    fun start(label: String, filter: Triple<String, String, String>?, maxMs: Long) =
        begin(label) { d.obd.listenCan(filter, maxMs, { session.stop }, onLine) }

    /** El filtro que dejé por ADB en can-filter.txt (la carpeta de la app): un patrón de ATCRA, p. ej. "4E0" o "4EX". */
    fun custom(): Triple<String, String, String>? {
        val dir = context.getExternalFilesDir(null) ?: return null
        val pattern = File(dir, "can-filter.txt").takeIf { it.isFile }?.readText()?.trim()?.uppercase() ?: return null
        return pattern.takeIf { it.matches(Regex("[0-9A-FX]{3}")) }?.let { Triple(it, it.replace('X', '0'), "7FF") }
    }

    /**
     * Prueba del motor: pide sus bloques de Toyota con el crucero (OBDb Corolla: 7E0 21D3 = velocidad fijada y
     * encendido, 2125 = freno que cancela, 2121 = velocidad del crucero hasta 2018; 7E2 = computadora híbrida, si hay)
     * y anota cada respuesta solo cuando cambia. Diez minutos o hasta "Stop".
     */
    fun pollCruise() = begin("engine cruise poll") {
        val last = HashMap<String, String>()
        var hybrid = 0 // < 0: ya contestó; 2 rondas sin contestar = no hay computadora híbrida
        val end = SystemClock.elapsedRealtime() + 600_000
        var rounds = 0
        while (!session.stop && SystemClock.elapsedRealtime() < end) {
            val asks = mutableListOf(Triple("7E0", "7E8", listOf("21D3", "2125", "2121")))
            if (hybrid in 0..1) asks += Triple("7E2", "7EA", listOf("21D3", "2121"))
            for ((h, r, reqs) in asks) {
                val replies = d.obd.askModule(h, r, reqs) ?: return@begin false
                if (h == "7E2") hybrid = if (replies.any { "61" in it }) -1 else hybrid + 1
                reqs.zip(replies).forEach { (q, a) ->
                    val key = "$h $q"
                    if (last[key] != a) { last[key] = a; onLine("$key = $a") }
                }
            }
            if (++rounds % 50 == 0) onLine("# ronda $rounds")
            delay(100)
        }
        true
    }

    /** Qué bloques "21xx" contesta el motor (7E0) y la híbrida (7E2): uno por renglón, con su respuesta cruda. */
    fun scanBlocks() = begin("engine blocks scan") {
        for ((h, r) in listOf("7E0" to "7E8", "7E2" to "7EA")) {
            for (chunk in (1..0xFF).chunked(16)) {
                if (session.stop) return@begin true
                val reqs = chunk.map { "21%02X".format(it) }
                val replies = d.obd.askModule(h, r, reqs, 800) ?: return@begin false
                reqs.zip(replies).forEach { (q, a) -> if ("61" in a) onLine("$h $q = $a") }
                // Sin la híbrida: las primeras 16 no contestan nada → no se sigue con ella.
                if (h == "7E2" && chunk.first() == 1 && replies.none { "61" in it || "7F" in it }) { onLine("# 7E2: no contesta"); break }
            }
        }
        onLine("# fin")
        true
    }

    /**
     * Llantas: qué dice la computadora de la presión (750, direccionamiento extendido 2A, como la receta de Toyota).
     * OBDb: 21 30 presiones y 21 16 temperaturas por lugar; 22 1005 / 22 1004 lo mismo por sensor; 22 2021 el lugar
     * de cada sensor (si la computadora lo averigua sola). Tres rondas, separadas 5 s, para ver qué se mueve.
     */
    fun tpmsPositions() = begin("tpms positions") {
        val setup = listOf("ATSH750", "ATCRA758", "ATCEA2A", "ATTA2A", "ATFCSH750", "ATFCSD2A300000", "ATFCSM1")
        val reqs = listOf("2130", "2116", "221005", "221004", "222021")
        repeat(3) { round ->
            if (session.stop) return@begin true
            val replies = d.obd.askModule("750", "758", reqs, setup = setup) ?: return@begin false
            reqs.zip(replies).forEach { (q, a) -> onLine("750 $q = $a") }
            if (round < 2) delay(5_000)
        }
        onLine("# fin")
        true
    }

    /**
     * ¿Por qué calla el motor? Pregunta lo mismo a todos (7DF, lo que siempre pasa la compuerta) y directo al motor
     * (7E0): RPM estándar, el VIN al estilo nuevo (UDS 22 F190) y los bloques del crucero (21 21, 21 D3, 21 25).
     * Tres rondas.
     */
    fun addressTest() = begin("engine address test") {
        val all = listOf("ATSH7DF", "ATCRA", "ATFCSM0")
        repeat(3) { round ->
            if (session.stop) return@begin true
            val a = d.obd.askModule("7DF", "", listOf("010C", "2121", "21D3", "2125"), setup = all) ?: return@begin false
            listOf("010C", "2121", "21D3", "2125").zip(a).forEach { (q, r) -> onLine("7DF $q = $r") }
            val b = d.obd.askModule("7E0", "7E8", listOf("010C", "22F190", "0902")) ?: return@begin false
            listOf("010C", "22F190", "0902").zip(b).forEach { (q, r) -> onLine("7E0 $q = $r") }
            if (round < 2) delay(2_000)
        }
        onLine("# fin")
        true
    }

    SettingsCard(
        "CAN listen test (developer)",
        "Read-only: records what the car sends on the OBD port. Right after you press a cruise button, tap the same one here.",
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Button("Everything (10 s)", { start("all", null, 10_000) }, enabled = !listening)
            Button("Cruise IDs 1D0–1DF (5 min)", { start("1D0-1DF", Triple("1DX", "1D0", "7F0"), 300_000) }, enabled = !listening)
            // Si el rango aún llena el búfer: uno solo (Toyota: 1D2 crucero activo, 1D3 interruptor y velocidad fijada).
            Button("Only 1D2 (5 min)", { start("1D2", Triple("1D2", "1D2", "7FF"), 300_000) }, enabled = !listening)
            Button("Only 1D3 (5 min)", { start("1D3", Triple("1D3", "1D3", "7FF"), 300_000) }, enabled = !listening)
            Button("Scan all IDs (~2 min)", { begin("scan") { d.obd.scanCanIds(700, { session.stop }, { lines = it }) { session.write(it) } } }, enabled = !listening)
            Button("Custom (can-filter.txt, 5 min)", {
                val f = custom()
                if (f == null) status = "No valid can-filter.txt" else start("custom ${f.first}", f, 300_000)
            }, enabled = !listening)
            Button("Engine cruise poll (10 min)", { pollCruise() }, enabled = !listening)
            Button("Scan engine blocks (~1 min)", { scanBlocks() }, enabled = !listening)
            Button("Tyre positions (15 s)", { tpmsPositions() }, enabled = !listening)
            Button("Engine address test (10 s)", { addressTest() }, primary = true, enabled = !listening)
            Button("Stop", { session.stop = true }, enabled = listening)
        }
        Label("$status  ·  $lines lines", Typography.body, if (listening) c.accent else c.textMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (m in listOf("ON", "SET", "+", "−", "CANCEL", "BRAKE", "RES", "OFF")) {
                Button(m, { session.write("MARK $m") }, enabled = listening)
            }
        }
        session.last()?.let { Label(it, Typography.small, c.textMuted, maxLines = 1) }
    }
}

/** El archivo de una escucha: renglones con el tiempo desde que empezó (ms); de varios hilos a la vez. */
private class CanSession {
    @Volatile var stop = false
    private var out: java.io.Writer? = null
    private var start = 0L
    @Volatile private var lastLine: String? = null

    @Synchronized fun open(file: File) {
        out?.close()
        out = file.bufferedWriter()
        start = SystemClock.elapsedRealtime()
    }

    @Synchronized fun write(line: String) {
        val t = SystemClock.elapsedRealtime() - start
        out?.apply { write("$t\t$line\n") }
        lastLine = line
    }

    @Synchronized fun close() {
        out?.close()
        out = null
    }

    fun last() = lastLine
}
