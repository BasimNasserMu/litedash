package com.irvingguerra.litedash

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.irvingguerra.litedash.core.ui.Button
import com.irvingguerra.litedash.core.ui.Label
import com.irvingguerra.litedash.core.ui.LocalColors
import com.irvingguerra.litedash.core.ui.SwitchRow
import com.irvingguerra.litedash.core.ui.Typography
import com.irvingguerra.litedash.core.vehicle.Signal
import com.irvingguerra.litedash.core.vehicle.Source
import com.irvingguerra.litedash.feature.can.CanSignal
import com.irvingguerra.litedash.feature.can.CanState

/**
 * Taller → Adaptador (desarrollo, sin traducir): el adaptador CAN USB y lo que lee del auto. Solo escucha; lo que
 * publica gana sobre el OBD en todos los medidores.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CanAdapterCard(d: Dependencies, onCarView: () -> Unit = {}) {
    val c = LocalColors.current
    val can = d.can
    // Solo lo que viene del CAN (la velocidad puede venir también del GPS o del OBD).
    fun v(signal: String): Float? = d.bus.value(signal)?.takeIf { d.bus.source(signal) == Source.CAN }
    fun onOff(signal: String, on: String, off: String) = v(signal)?.let { if (it >= 1f) on else off } ?: "—"

    val status = when (can.state) {
        CanState.IDLE -> "Off"
        CanState.NO_ADAPTER -> "No adapter (plug in the Waveshare USB-CAN-FD-B)"
        CanState.NO_PERMISSION -> "Waiting for USB permission"
        CanState.CONNECTING -> "Connecting…"
        CanState.ON -> "Listening (listen-only)  ·  %.0f frames/s  ·  %d IDs".format(can.framesPerSecond, can.idsSeen)
        CanState.ERROR -> "Error: ${can.detail ?: "?"}"
    }
    SettingsCard(
        "Car CAN bus (developer)",
        "Read-only: the adapter is set to listen-only and LiteDash has no way to send frames. Values from here win over the OBD scanner.",
    ) {
        Label(status, Typography.body, if (can.state == CanState.ON) c.accent else c.textMuted)
        can.adapterInfo?.let { Label(it, Typography.small, c.textMuted, maxLines = 1) }
        if (can.state == CanState.ON) {
            val cruise = when {
                v(CanSignal.CRUISE_MAIN) == null -> "—"
                v(CanSignal.CRUISE_MAIN)!! < 1f -> "off"
                v(CanSignal.CRUISE_ENGAGED) == 1f -> "SET ${v(CanSignal.CRUISE_SET)?.toInt()} km/h"
                else -> "standby" + (v(CanSignal.CRUISE_SET)?.takeIf { it > 0 }?.let { " (resume ${it.toInt()})" } ?: "")
            }
            val rows = listOf(
                "Speed" to (v(Signal.SPEED)?.let { "%.1f km/h".format(it) } ?: "—"),
                "RPM" to (v(Signal.RPM)?.let { "%.0f".format(it) } ?: "—"),
                "Gear" to CanSignal.Gear.label(v(CanSignal.GEAR), v(CanSignal.GEAR_STEP)),
                "Cruise" to cruise,
                "Gas pedal" to (v(CanSignal.ACCELERATOR)?.let { "%.0f %%".format(it) } ?: "—"),
                "Brake" to onOff(CanSignal.BRAKE, "pressed", "off"),
                "Steering" to (v(CanSignal.STEERING)?.let { "%+.1f°".format(it) } ?: "—"),
                "Handbrake" to onOff(CanSignal.HANDBRAKE, "applied", "released"),
                "TRAC" to onOff(CanSignal.TRAC_OFF, "OFF", "on"),
                "VSC" to onOff(CanSignal.VSC_OFF, "OFF", "on"),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((name, value) in rows) {
                    Row {
                        Label(name, Typography.body, c.textMuted, modifier = Modifier.width(110.dp))
                        Label(value, Typography.body, modifier = Modifier.width(150.dp))
                    }
                }
            }
        }
        // El aviso del crucero sobre otras apps: necesita "Mostrar sobre otras apps".
        val context = LocalContext.current
        SwitchRow(
            "Cruise banner over other apps", d.prefs.cruiseBanner, { d.prefs.cruiseBanner = it },
            "Shows each cruise change at the top for a few seconds, then a small set-speed pill while cruise holds speed.",
        )
        if (d.prefs.cruiseBanner && !BootLaunch.allowed(context)) {
            Button("Allow display over other apps", { runCatching { context.startActivity(BootLaunch.permissionIntent(context)) } })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // La vista del auto (manejo y carrocería) a pantalla completa.
            Button("Open car view", onCarView, primary = can.state == CanState.ON)
            if (can.state == CanState.ERROR || can.state == CanState.NO_PERMISSION) Button("Try again", { can.retry() })
        }
    }
}
