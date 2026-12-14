package com.irvingguerra.litedash

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.irvingguerra.litedash.core.ui.Button
import com.irvingguerra.litedash.core.ui.Card
import com.irvingguerra.litedash.core.ui.Icon
import com.irvingguerra.litedash.core.ui.IconButton
import com.irvingguerra.litedash.core.ui.Icons
import com.irvingguerra.litedash.core.ui.Label
import com.irvingguerra.litedash.core.ui.LocalCardLook
import com.irvingguerra.litedash.core.ui.LocalColors
import com.irvingguerra.litedash.core.ui.Radius
import com.irvingguerra.litedash.core.ui.Typography
import com.irvingguerra.litedash.core.ui.blockTouches
import com.irvingguerra.litedash.core.ui.floatingGlass
import com.irvingguerra.litedash.core.vehicle.Signal
import com.irvingguerra.litedash.core.vehicle.Source
import com.irvingguerra.litedash.feature.can.CanSignal
import com.irvingguerra.litedash.feature.can.CanState

/**
 * El auto visto por el bus CAN (desarrollo, sin traducir todavía), a pantalla completa con dos pestañas:
 * - Manejo: velocidad, marcha y crucero del lado del conductor (a la izquierda) y el mapa en el resto; los avisos
 *   (puerta abierta, cinturón, freno de mano andando) caen sobre el mapa solo cuando pasan.
 * - Carrocería: puertas, luces, limpiaparabrisas, seguros, cinturones y freno de mano con los testigos de siempre
 *   del tablero (prendidos en su color, apagados en gris, rojo lo que pide atención).
 * Todo sale de [Dependencies.bus], solo lo que publica el CAN.
 */
@Composable
internal fun CarViewPanel(d: Dependencies, close: () -> Unit) {
    var body by rememberSaveable { mutableStateOf(false) }
    // Aquí ya está la tarjeta del crucero: el aviso sobre otras apps no se pone encima.
    DisposableEffect(Unit) {
        CruiseBanner.hiddenByCarView = true
        onDispose { CruiseBanner.hiddenByCarView = false }
    }
    Box(
        Modifier
            .fillMaxSize()
            .canvas()
            // Atrapa los toques para que no lleguen al inicio de abajo.
            .blockTouches()
            .safeDrawingPadding()
            .padding(16.dp),
    ) {
        val car = remember(d) { CarRead(d) }
        if (body) BodyTab(d, car, back = { body = false }, close = close)
        else DriveTab(d, car, close = close, openBody = { body = true })
    }
}

/** Lo que el CAN dejó en el bus (null = no llega o no se sabe). Se lee al dibujar: el bus es estado de Compose. */
private class CarRead(private val d: Dependencies) {
    fun v(signal: String): Float? = d.bus.value(signal)?.takeIf { d.bus.source(signal) == Source.CAN }
    fun on(signal: String): Boolean? = v(signal)?.let { it >= 1f }
    val moving: Boolean get() = (v(Signal.SPEED) ?: 0f) > MOVING_KMH
    val openDoors: List<String>
        get() = listOfNotNull(
            "Driver door".takeIf { on(CanSignal.DOOR_FL) == true },
            "Passenger door".takeIf { on(CanSignal.DOOR_FR) == true },
            "Rear left door".takeIf { on(CanSignal.DOOR_RL) == true },
            "Rear right door".takeIf { on(CanSignal.DOOR_RR) == true },
            "Trunk".takeIf { on(CanSignal.TRUNK) == true },
        )
}

/** Desde aquí cuenta como andando (los avisos de cinturón y puertas). */
private const val MOVING_KMH = 8f

// ---------------------------------------------------------------- Manejo

@Composable
private fun DriveTab(d: Dependencies, car: CarRead, close: () -> Unit, openBody: () -> Unit) {
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        // Del lado del conductor (volante a la izquierda): lo que se mira manejando.
        Card(Modifier.width(440.dp).fillMaxHeight()) {
            Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(Icons.close, close, size = 48.dp, background = LocalColors.current.surfaceHigh, label = "Close")
                    Spacer(Modifier.weight(1f))
                    CanPill(d)
                }
                if (d.can.state == CanState.ON) DriveReadout(d, car, openBody) else ConnectionState(d, Modifier.weight(1f))
            }
        }
        // El mapa de LiteDash en el resto, con los avisos encima.
        Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(Radius.card))) {
            MapTile(d, CAR_VIEW_MAP, app = null, editing = false, onPlace = {}, onTap = {}, onSearch = {}, onGuide = {})
            Column(Modifier.padding(16.dp).widthIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (a in alerts(car)) AlertCard(a)
            }
        }
    }
}

/** La pieza de mapa propia de esta vista (su cámara no se mezcla con la de un widget Mapa del inicio). */
private const val CAR_VIEW_MAP = "can-car-view"

@Composable
private fun ColumnScope.DriveReadout(d: Dependencies, car: CarRead, openBody: () -> Unit) {
    val c = LocalColors.current
    val miles = d.prefs.units.miles
    val speed = car.v(Signal.SPEED)
    Row(Modifier.padding(top = 20.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        Label(speed?.toMiles(miles)?.let { "%.0f".format(it) } ?: "—", SPEED_STYLE, maxLines = 1)
        Column(Modifier.padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Label(if (miles) "mph" else "km/h", Typography.subtitle, c.textMuted)
            GearChip(CanSignal.Gear.label(car.v(CanSignal.GEAR), car.v(CanSignal.GEAR_STEP)))
        }
    }
    val rpm = car.v(Signal.RPM)
    Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(Radius.small)).background(c.surfaceHigh)) {
            Box(Modifier.fillMaxWidth(((rpm ?: 0f) / RPM_FULL).coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(Radius.small)).background(c.textMuted))
        }
        Label(rpm?.let { "%,.0f rpm".format(it) } ?: "— rpm", Typography.small, c.textMuted)
    }
    CruiseCard(car, miles, Modifier.padding(top = 18.dp))
    Spacer(Modifier.weight(1f))
    StatusTiles(car, openBody)
}

/** Lo lleno de la barra de rpm (el corte del motor 2ZR anda por 6,600). */
private const val RPM_FULL = 7000f

private val SPEED_STYLE = TextStyle(fontSize = 150.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-6).sp, lineHeight = 140.sp)

@Composable
private fun GearChip(gear: String) {
    val c = LocalColors.current
    val ink = if (c.accent.luminance() > 0.35f) Color(0xFF0E1013) else Color.White
    Box(
        Modifier.size(width = if (gear.length > 2) 84.dp else 64.dp, height = 64.dp).clip(RoundedCornerShape(18.dp)).background(c.accent)
            .semantics { contentDescription = "Gear $gear" },
        contentAlignment = Alignment.Center,
    ) { Label(gear, TextStyle(fontSize = 36.sp, fontWeight = FontWeight.ExtraBold), ink, 1) }
}

/**
 * El crucero como en el aviso que se acordó (8 dic): ícono en su cuadro de color, qué pasa, la velocidad y una
 * etiqueta. Verde sosteniendo, ámbar en pausa (con lo que retomaría), gris listo; apagado no se ve.
 */
@Composable
private fun CruiseCard(car: CarRead, miles: Boolean, modifier: Modifier = Modifier) {
    val c = LocalColors.current
    if (car.on(CanSignal.CRUISE_MAIN) != true) return
    val set = car.v(CanSignal.CRUISE_SET)?.takeIf { it > 0f }?.toMiles(miles)?.let { "%.0f".format(it) }
    val unit = if (miles) "mph" else "km/h"
    val (title, big, tag, color) = when {
        car.on(CanSignal.CRUISE_ENGAGED) == true -> Quad("Cruise set", "${set ?: "—"} $unit", "ON", c.good)
        set != null -> Quad("Cruise paused", "was $set $unit", "PAUSED", c.warning)
        else -> Quad("Cruise ready", "Press SET", "READY", c.textMuted)
    }
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(c.surfaceHigh).padding(start = 12.dp, end = 18.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(color.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(Icons.speed, color, 28.dp)
        }
        Column(Modifier.weight(1f)) {
            Label(title, Typography.small, c.textMuted, 1)
            Label(big, TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold), maxLines = 1)
        }
        Tag(tag, color)
    }
}

private data class Quad(val a: String, val b: String, val c: String, val color: Color)

@Composable
private fun Tag(text: String, color: Color) {
    Box(Modifier.clip(RoundedCornerShape(10.dp)).background(color.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 6.dp)) {
        Label(text, Typography.small.copy(fontWeight = FontWeight.SemiBold), color, 1)
    }
}

/** Puertas, cinturones y luces de un vistazo, en una sola fila (con el crucero a la vista no cabe más); un toque abre Carrocería. */
@Composable
private fun StatusTiles(car: CarRead, openBody: () -> Unit) {
    val c = LocalColors.current
    val doors = car.openDoors
    val driverOff = car.on(CanSignal.BELT_DRIVER) == false
    val passengerOff = car.on(CanSignal.BELT_PASSENGER) == false
    val lights = when {
        car.on(CanSignal.HIGH_BEAM) == true -> "High"
        car.on(CanSignal.LOW_BEAM) == true -> "On"
        car.on(CanSignal.PARKING_LAMPS) == true -> "Parking"
        car.v(CanSignal.LOW_BEAM) != null -> "Off"
        else -> "—"
    }
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = openBody), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatusTile(
            Telltales.door, "Doors",
            when { car.v(CanSignal.DOOR_FL) == null -> "—"; doors.isEmpty() -> "Closed"; else -> "${doors.size} open" },
            if (doors.isEmpty()) c.good else c.danger, alert = doors.isNotEmpty(),
        )
        StatusTile(
            Telltales.belt, "Seatbelt",
            when { car.v(CanSignal.BELT_DRIVER) == null -> "—"; driverOff && passengerOff -> "Both off"; driverOff -> "Driver off"; passengerOff -> "Pass. off"; else -> "On" },
            if (driverOff || passengerOff) c.warning else c.good, alert = driverOff || passengerOff,
        )
        StatusTile(
            if (lights == "High") Telltales.highBeam else Telltales.lowBeam, "Lights", lights,
            when (lights) { "High" -> HIGH_BEAM_BLUE; "On", "Parking" -> c.good; else -> c.textMuted },
            alert = false,
        )
    }
}

/** Un cuadro de estado: ícono arriba, qué es y cómo está. */
@Composable
private fun RowScope.StatusTile(icon: ImageVector, title: String, value: String, color: Color, alert: Boolean) {
    val c = LocalColors.current
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(if (alert) color.copy(alpha = 0.16f) else c.surfaceHigh).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, color, 28.dp)
        Label(title, Typography.small, if (alert) color else c.textMuted, 1)
        Label(value, Typography.body.copy(fontWeight = FontWeight.Bold), if (alert) color else c.text, 1)
    }
}

/** Un aviso sobre el mapa: lo que pide atención ahora, nada más. */
private class CarAlert(val icon: ImageVector, val title: String, val text: String, val danger: Boolean)

@Composable
private fun alerts(car: CarRead): List<CarAlert> = buildList {
    val moving = car.moving
    val doors = car.openDoors
    if (moving && doors.isNotEmpty()) add(CarAlert(Telltales.door, doors.joinToString(", "), "Open while moving", danger = true))
    if (moving && car.on(CanSignal.HANDBRAKE) == true) add(CarAlert(Telltales.handbrake, "Handbrake", "Applied while moving", danger = true))
    if (moving && car.on(CanSignal.BELT_DRIVER) == false) add(CarAlert(Telltales.belt, "Driver seatbelt", "Unbuckled", danger = false))
    if (moving && car.on(CanSignal.BELT_PASSENGER) == false) add(CarAlert(Telltales.belt, "Passenger seatbelt", "Unbuckled", danger = false))
    if (car.on(CanSignal.TRAC_OFF) == true || car.on(CanSignal.VSC_OFF) == true) {
        add(CarAlert(Icons.warning, if (car.on(CanSignal.VSC_OFF) == true) "TRAC and VSC off" else "TRAC off", "Traction control is switched off", danger = false))
    }
}

@Composable
private fun AlertCard(a: CarAlert) {
    val c = LocalColors.current
    val look = LocalCardLook.current
    val color = if (a.danger) c.danger else c.warning
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.fillMaxWidth().floatingGlass(look, c.dark, shape, c.surface.copy(alpha = 0.82f)).padding(start = 12.dp, end = 18.dp, top = 12.dp, bottom = 12.dp)
            .semantics { contentDescription = "${a.title}: ${a.text}" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(color.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(a.icon, color, 28.dp)
        }
        Column {
            Label(a.title, Typography.subtitle.copy(fontWeight = FontWeight.Bold), maxLines = 1)
            Label(a.text, Typography.small, c.textMuted, 1)
        }
    }
}

/** El estado del adaptador en una pastilla: verde escuchando, ámbar esperando, rojo con error. */
@Composable
private fun CanPill(d: Dependencies) {
    val c = LocalColors.current
    val (text, color) = when (d.can.state) {
        CanState.ON -> "CAN live" to c.good
        CanState.CONNECTING -> "Connecting…" to c.warning
        CanState.NO_PERMISSION -> "Needs permission" to c.warning
        CanState.ERROR -> "No data" to c.danger
        CanState.NO_ADAPTER, CanState.IDLE -> "No adapter" to c.textMuted
    }
    Row(
        Modifier.clip(CircleShape).background(c.surfaceHigh).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Label(text, Typography.small.copy(fontWeight = FontWeight.SemiBold), c.textMuted, 1)
    }
}

/** Sin datos del CAN: qué pasa y qué hacer, en vez de números viejos. */
@Composable
private fun ConnectionState(d: Dependencies, modifier: Modifier) {
    val c = LocalColors.current
    val (title, text) = when (d.can.state) {
        CanState.NO_PERMISSION -> "Allow LiteDash to use the adapter" to "Tick “Always open LiteDash” on Android's prompt so it isn't asked again after every reconnect."
        CanState.CONNECTING -> "Connecting to the adapter" to "Back in a second. If this keeps happening, the USB port may not give the adapter enough power: try a powered hub."
        CanState.ERROR -> "Connected, but the car is silent" to "The ignition may be off, or the adapter isn't on the gateway wires (CAN H/L, 500 kbit/s). ${d.can.detail ?: ""}".trim()
        else -> "Plug the CAN adapter into a USB port" to "LiteDash connects by itself as soon as it's plugged in."
    }
    Column(modifier.fillMaxWidth().padding(top = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Label(title, Typography.title)
        Label(text, Typography.body, c.textMuted)
        if (d.can.state == CanState.ERROR || d.can.state == CanState.NO_PERMISSION) Button("Try again", { d.can.retry() }, primary = true)
    }
}

// ---------------------------------------------------------------- Carrocería

@Composable
private fun BodyTab(d: Dependencies, car: CarRead, back: () -> Unit, close: () -> Unit) {
    val c = LocalColors.current
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconButton(Icons.back, back, size = 48.dp, background = c.surfaceHigh, label = "Back to Drive")
            Label("Body", Typography.title, modifier = Modifier.weight(1f))
            CanPill(d)
            IconButton(Icons.close, close, size = 48.dp, background = c.surfaceHigh, label = "Close")
        }
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            DoorsCard(car, Modifier.width(360.dp).fillMaxHeight())
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                LightsCard(car)
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    WipersCard(car, Modifier.weight(0.8f).fillMaxHeight())
                    LocksCard(car, Modifier.weight(1.2f).fillMaxHeight())
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String, end: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Label(text.uppercase(), Typography.label, LocalColors.current.textMuted, 1, Modifier.weight(1f))
        end?.invoke()
    }
}

@Composable
private fun DoorsCard(car: CarRead, modifier: Modifier) {
    val c = LocalColors.current
    val doors = car.openDoors
    Card(modifier) {
        Column(Modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionTitle("Doors") {
                when {
                    car.v(CanSignal.DOOR_FL) == null -> {}
                    doors.isEmpty() -> Tag("All closed", c.good)
                    else -> Tag(if (doors.size == 1) "${doors[0]} open" else "${doors.size} open", c.danger)
                }
            }
            CarTopView(car, Modifier.weight(1f).fillMaxWidth())
            Label("Front of the car at the top · open doors in red", Typography.small, c.textMuted, 1, Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

/**
 * El auto visto desde arriba (frente arriba): puertas abiertas giradas hacia afuera y en rojo, y los asientos del
 * frente según el cinturón (verde abrochado, rojo sin abrochar; el del copiloto en gris si no se sabe o va vacío).
 */
@Composable
private fun CarTopView(car: CarRead, modifier: Modifier) {
    val c = LocalColors.current
    val shell = c.surfaceHigh
    val glass = lerp(c.surfaceHigh, c.text, 0.12f)
    val seat = lerp(c.surfaceHigh, c.text, 0.2f)
    val closed = c.textMuted
    val open = c.danger
    fun beltColor(signal: String, knownOn: Color) = when (car.on(signal)) { true -> knownOn; false -> c.danger; null -> seat }
    val driverSeat = beltColor(CanSignal.BELT_DRIVER, c.good)
    // Copiloto "abrochado" también es asiento vacío: no se pinta verde.
    val passengerSeat = beltColor(CanSignal.BELT_PASSENGER, seat)
    val fl = car.on(CanSignal.DOOR_FL) == true
    val fr = car.on(CanSignal.DOOR_FR) == true
    val rl = car.on(CanSignal.DOOR_RL) == true
    val rr = car.on(CanSignal.DOOR_RR) == true
    val trunk = car.on(CanSignal.TRUNK) == true
    Canvas(modifier.semantics { contentDescription = "Car from above. " + (car.openDoors.joinToString(", ").ifEmpty { "All doors closed" }) }) {
        // Dibujado en una caja de 220 × 400 y escalado al centro.
        val k = minOf(size.width / 220f, size.height / 400f)
        val ox = (size.width - 220f * k) / 2f
        val oy = (size.height - 400f * k) / 2f
        fun p(x: Float, y: Float) = Offset(ox + x * k, oy + y * k)
        fun rect(x: Float, y: Float, w: Float, h: Float, r: Float, color: Color) =
            drawRoundRect(color, p(x, y), Size(w * k, h * k), CornerRadius(r * k))
        fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Color, w: Float) =
            drawLine(color, p(x1, y1), p(x2, y2), w * k, StrokeCap.Round)
        rect(40f, 20f, 140f, 360f, 56f, shell)
        rect(56f, 92f, 108f, 64f, 16f, glass)
        rect(56f, 270f, 108f, 48f, 14f, glass)
        rect(64f, 176f, 36f, 40f, 8f, driverSeat)
        rect(120f, 176f, 36f, 40f, 8f, passengerSeat)
        rect(64f, 226f, 36f, 34f, 8f, seat)
        rect(120f, 226f, 36f, 34f, 8f, seat)
        if (fl) line(40f, 168f, 6f, 150f, open, 8f) else line(40f, 168f, 40f, 222f, closed, 5f)
        if (fr) line(180f, 168f, 214f, 150f, open, 8f) else line(180f, 168f, 180f, 222f, closed, 5f)
        if (rl) line(40f, 230f, 6f, 212f, open, 8f) else line(40f, 230f, 40f, 280f, closed, 5f)
        if (rr) line(180f, 230f, 214f, 212f, open, 8f) else line(180f, 230f, 180f, 280f, closed, 5f)
        if (trunk) line(64f, 394f, 156f, 394f, open, 8f) else line(76f, 378f, 144f, 378f, closed, 5f)
    }
}

/** Una fila de testigos: cuartos, bajas, altas, nieblas, direccionales e intermitentes. */
@Composable
private fun LightsCard(car: CarRead) {
    val c = LocalColors.current
    val switch = when (car.v(CanSignal.LIGHT_SWITCH)) {
        CanSignal.LightSwitch.OFF -> "Off"
        CanSignal.LightSwitch.PARKING -> "Parking"
        CanSignal.LightSwitch.HEADLIGHTS -> "Headlights"
        else -> null
    }
    val hazard = car.on(CanSignal.HAZARD) == true
    val turn = car.v(CanSignal.TURN)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SectionTitle("Lights") { if (switch != null) Label("Switch: $switch", Typography.small, c.textMuted, 1) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TelltaleTile(Telltales.parking, "Parking", car.on(CanSignal.PARKING_LAMPS), c.good)
                TelltaleTile(Telltales.lowBeam, "Low", car.on(CanSignal.LOW_BEAM), c.good)
                TelltaleTile(Telltales.highBeam, "High", car.on(CanSignal.HIGH_BEAM), HIGH_BEAM_BLUE)
                TelltaleTile(Telltales.fogFront, "Fog", car.on(CanSignal.FOG_FRONT), c.good)
                TelltaleTile(Telltales.fogRear, "Rear fog", car.on(CanSignal.FOG_REAR), c.warning)
                TelltaleTile(Telltales.left, "Left", turn?.let { hazard || it == 1f }, c.good)
                TelltaleTile(Telltales.hazard, "Hazard", car.on(CanSignal.HAZARD), c.danger)
                TelltaleTile(Telltales.right, "Right", turn?.let { hazard || it == 2f }, c.good)
            }
        }
    }
}

/** El azul de las altas, el mismo de todos los tableros. */
private val HIGH_BEAM_BLUE = Color(0xFF4C8DFF)

/** Un testigo en su cuadro: prendido en su [color] ([on]), apagado en gris, null = no se sabe. */
@Composable
private fun RowScope.TelltaleTile(icon: ImageVector, label: String, on: Boolean?, color: Color) {
    val c = LocalColors.current
    val lit = on == true
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(c.surfaceHigh).padding(vertical = 14.dp, horizontal = 2.dp)
            .semantics { contentDescription = "$label " + when (on) { true -> "on"; false -> "off"; null -> "unknown" } },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, if (lit) color else c.textMuted.copy(alpha = OFF_ALPHA), 40.dp)
        Label(label, Typography.label.copy(fontWeight = FontWeight.SemiBold), if (lit) c.text else c.textMuted, 1)
    }
}

/** Qué tanto se ve un testigo apagado. */
private const val OFF_ALPHA = 0.55f

@Composable
private fun WipersCard(car: CarRead, modifier: Modifier) {
    val c = LocalColors.current
    val wiper = car.v(CanSignal.WIPER)
    val washer = car.on(CanSignal.WASHER) == true
    Card(modifier) {
        Column(Modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SectionTitle("Wipers")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Telltales.wiper, if (wiper != null && wiper != CanSignal.Wiper.OFF) c.good else c.textMuted.copy(alpha = OFF_ALPHA), 40.dp)
                Row(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(c.surfaceHigh).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for ((code, name) in listOf(CanSignal.Wiper.OFF to "Off", CanSignal.Wiper.LOW to "Low", CanSignal.Wiper.MED to "Med", CanSignal.Wiper.HIGH to "High")) {
                        val chosen = wiper == code || (code == CanSignal.Wiper.LOW && wiper == CanSignal.Wiper.SINGLE)
                        Box(
                            Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (chosen) c.primary else Color.Transparent).padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) { Label(name, Typography.small.copy(fontWeight = FontWeight.SemiBold), if (chosen) c.onPrimary else c.textMuted, 1) }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceHigh).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Telltales.washer, if (washer) c.good else c.textMuted.copy(alpha = OFF_ALPHA), 32.dp)
                Label(if (wiper == CanSignal.Wiper.SINGLE) "Washer · single wipe" else "Washer", Typography.body.copy(fontWeight = FontWeight.SemiBold), if (washer) c.text else c.textMuted, 1, Modifier.weight(1f))
                Label(if (washer) "on" else "off", Typography.body, c.textMuted, 1)
            }
        }
    }
}

@Composable
private fun LocksCard(car: CarRead, modifier: Modifier) {
    val c = LocalColors.current
    val locked = car.on(CanSignal.LOCKED)
    val driver = car.on(CanSignal.BELT_DRIVER)
    val passenger = car.on(CanSignal.BELT_PASSENGER)
    val hand = car.on(CanSignal.HANDBRAKE)
    fun belt(on: Boolean?) = when (on) { true -> "On"; false -> "Off"; null -> "—" }
    Card(modifier) {
        Column(Modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionTitle("Locks, belts & handbrake")
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // El seguro es el último aviso visto: el auto no lo repite.
                StateTile(
                    if (locked == false) Telltales.unlock else Telltales.lock, "Doors",
                    when (locked) { true -> "Locked"; false -> "Unlocked"; null -> "Not seen yet" },
                    if (locked == true) c.good else c.textMuted, attention = false,
                )
                StateTile(Telltales.handbrake, "Handbrake", when (hand) { true -> "On"; false -> "Off"; null -> "—" }, if (hand == true) c.danger else c.textMuted, attention = hand == true)
            }
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StateTile(Telltales.belt, "Driver belt", belt(driver), if (driver == false) c.danger else if (driver == true) c.good else c.textMuted, attention = driver == false)
                StateTile(Telltales.belt, "Passenger belt", belt(passenger), if (passenger == false) c.danger else c.textMuted, attention = passenger == false)
            }
        }
    }
}

/** Un testigo con su nombre y estado; [attention] = pide atención (fondo rojizo). */
@Composable
private fun RowScope.StateTile(icon: ImageVector, label: String, value: String, color: Color, attention: Boolean) {
    val c = LocalColors.current
    Row(
        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(16.dp)).background(if (attention) c.danger.copy(alpha = 0.16f) else c.surfaceHigh)
            .padding(horizontal = 12.dp).semantics { contentDescription = "$label: $value" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, if (color == c.textMuted) c.textMuted.copy(alpha = OFF_ALPHA) else color, 32.dp)
        Column {
            Label(label, Typography.label, if (attention) color else c.textMuted, 1)
            Label(value, Typography.body.copy(fontWeight = FontWeight.Bold), if (attention) color else c.text, 1)
        }
    }
}

/**
 * Los testigos del tablero (los símbolos ISO de siempre) en la cuadrícula de 24 de [Icons], con trazo un poco más fino
 * para que se lean como los del cuadro de instrumentos.
 */
private object Telltales {
    val parking = tell("M10.5 8C7.5 8 7.5 16 10.5 16Z M13.5 8C16.5 8 16.5 16 13.5 16Z M6 9L3 7.5 M6 12H2.5 M6 15L3 16.5 M18 9L21 7.5 M18 12H21.5 M18 15L21 16.5")
    val lowBeam = tell("M13 5C21 5 21 19 13 19Z M10 7L3 9.5 M10 11L3 13.5 M10 15L3 17.5")
    val highBeam = tell("M13 5C21 5 21 19 13 19Z M10 6.5H3 M10 10H3 M10 13.5H3 M10 17H3")
    val fogFront = tell("M14 5C21 5 21 19 14 19Z M11 7L3 9.5 M11 11L3 13.5 M11 15L3 17.5 M7.5 4Q5.5 8 7.5 12Q9.5 16 7.5 20")
    val fogRear = tell("M10 5C3 5 3 19 10 19Z M13 8H21 M13 12H21 M13 16H21 M16.5 4Q14.5 8 16.5 12Q18.5 16 16.5 20")
    val left = tell(fills = listOf("M10 4L2 12L10 20V15H21V9H10Z"))
    val right = tell(fills = listOf("M14 4L22 12L14 20V15H3V9H14Z"))
    val hazard = tell("M12 2.5L22 20H2Z M12 8.5L17 17.5H7Z")
    val wiper = tell("M3 18Q12 5 21 18Z M12 18L7.5 9.5")
    val washer = tell("M3 20Q12 9 21 20Z M12 4V7 M8 5L9.5 7.5 M16 5L14.5 7.5")
    val lock = tell("M6 11H18A1 1 0 0 1 19 12V20A1 1 0 0 1 18 21H6A1 1 0 0 1 5 20V12A1 1 0 0 1 6 11Z M8 11V7.5A4 4 0 0 1 16 7.5V11")
    val unlock = tell("M6 11H18A1 1 0 0 1 19 12V20A1 1 0 0 1 18 21H6A1 1 0 0 1 5 20V12A1 1 0 0 1 6 11Z M8 11V7.5A4 4 0 0 1 15.6 5.8")
    val belt = tell("M13.2 4A2.2 2.2 0 1 0 8.8 4A2.2 2.2 0 1 0 13.2 4Z M7 21V13A4 4 0 0 1 15 13V21 M8 10L16 19 M15 18H19V21H15Z")
    val handbrake = tell("M18.5 12A6.5 6.5 0 1 0 5.5 12A6.5 6.5 0 1 0 18.5 12Z M4.5 6.5A9 9 0 0 0 4.5 17.5 M19.5 6.5A9 9 0 0 1 19.5 17.5 M10.5 15.5V8.5H13A2 2 0 0 1 13 12.5H10.5")
    val door = tell("M8 3H17A1 1 0 0 1 18 4V20A1 1 0 0 1 17 21H7A1 1 0 0 1 6 20V9Z M6 11H18 M14 14H16")

    private fun tell(vararg strokes: String, fills: List<String> = emptyList()): ImageVector {
        val b = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        for (t in strokes) b.addPath(addPathNodes(t), stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        for (f in fills) b.addPath(addPathNodes(f), fill = SolidColor(Color.Black))
        return b.build()
    }
}
