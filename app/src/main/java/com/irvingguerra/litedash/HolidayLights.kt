package com.irvingguerra.litedash

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlin.math.ceil
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Cada cuánto cambian de turno los focos (ms). Por pasos, no por cuadro: entre un paso y otro no se dibuja nada. */
private const val TWINKLE_MS = 900L

private val LIGHTS_HEIGHT = 34.dp
private val SWAG_WIDTH = 132.dp
private val SWAG_DROP = 13.dp
private val BULB_WIDTH = 7.dp
private val BULB_HEIGHT = 10.dp
private val SOCKET = 3.5.dp
private val GLOW = 15.dp

/** Focos por colgadura y dónde van a lo largo de ella (0 a 1). */
private val BULB_SPOTS = floatArrayOf(0.17f, 0.5f, 0.83f)
private val BULB_COLORS = listOf(Color(0xFFFF453A), Color(0xFFFFB224), Color(0xFF34C759), Color(0xFF4CC9FF))
private val WIRE = Color(0xFF26332B)
private const val DIM = 0.4f

/**
 * Las luces navideñas: una serie colgada a lo ancho, arriba del inicio. Los focos se turnan (unos prendidos, otros a
 * media luz) cada [TWINKLE_MS], y solo con LiteDash a la vista. No recibe toques.
 */
@Composable
internal fun HolidayLights(modifier: Modifier = Modifier) {
    var turn by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(Unit) {
        val job = scope.launch {
            while (true) {
                delay(TWINKLE_MS)
                turn++
            }
        }
        onPauseOrDispose { job.cancel(CancellationException()) }
    }
    Canvas(modifier.fillMaxWidth().height(LIGHTS_HEIGHT)) {
        val now = turn
        val swags = ceil(size.width / SWAG_WIDTH.toPx()).toInt().coerceAtLeast(1)
        val span = size.width / swags
        val drop = SWAG_DROP.toPx()
        val wire = Path()
        wire.moveTo(0f, 0f)
        // Cada colgadura es una curva con el control a 2 × la caída: su punto más bajo queda justo a [drop].
        repeat(swags) { wire.quadraticTo(span * (it + 0.5f), drop * 2f, span * (it + 1), 0f) }
        drawPath(wire, WIRE, style = Stroke(1.5.dp.toPx()))
        val bulb = Size(BULB_WIDTH.toPx(), BULB_HEIGHT.toPx())
        val socket = SOCKET.toPx()
        val glow = GLOW.toPx()
        var index = 0
        repeat(swags) { swag ->
            for (spot in BULB_SPOTS) {
                val x = span * (swag + spot)
                val y = drop * 4f * spot * (1f - spot)
                val color = BULB_COLORS[index % BULB_COLORS.size]
                val lit = (index + now) % 2 == 0
                if (lit) {
                    val center = Offset(x, y + socket + bulb.height / 2f)
                    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.42f), Color.Transparent), center, glow), glow, center)
                }
                drawRect(WIRE, Offset(x - socket / 2f, y - 1f), Size(socket, socket + 1f))
                drawRoundRect(
                    color, Offset(x - bulb.width / 2f, y + socket), bulb, CornerRadius(bulb.width / 2f),
                    alpha = if (lit) 1f else DIM,
                )
                index++
            }
        }
    }
}
