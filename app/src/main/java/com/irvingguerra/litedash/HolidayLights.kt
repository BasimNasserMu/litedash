package com.irvingguerra.litedash

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.irvingguerra.litedash.feature.dashboard.Grid
import com.irvingguerra.litedash.feature.dashboard.Tile
import com.irvingguerra.litedash.feature.dashboard.cardless
import kotlin.math.ceil
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Cada cuánto cambian de turno los focos (ms). Por pasos, no por cuadro: entre un paso y otro no se dibuja nada. */
private const val TWINKLE_MS = 900L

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

/** Cuánto más cuelga cada foco de su cable (dp), en ciclo: la mayoría al ras y una que otra más abajo. */
private val EXTRA_HANG = floatArrayOf(0f, 0f, 13f, 0f, 6f, 0f, 0f, 20f, 0f, 0f, 9f)

/** Las series de la barra y de los widgets van más chicas que la de arriba. */
private const val SMALL = 0.72f

/** Un widget más angosto que esto no lleva serie (no cabe ni una colgadura). */
private val WIDGET_MIN = 96.dp

/** Lo que la serie de un widget se mete de sus orillas (el aire entre tarjetas y sus esquinas redondas). */
private val WIDGET_INSET = 16.dp
private val WIDGET_TOP = 5.dp

/**
 * El turno de las luces navideñas: sube cada [TWINKLE_MS] solo con LiteDash a la vista y [active] (alguna serie se está
 * dibujando). Uno para todas las series, así parpadean a la vez y hay una sola cuenta corriendo.
 */
@Composable
internal fun rememberTwinkle(active: Boolean): State<Int> {
    val turn = remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(active) {
        val job = if (!active) null else scope.launch {
            while (true) {
                delay(TWINKLE_MS)
                turn.intValue++
            }
        }
        onPauseOrDispose { job?.cancel(CancellationException()) }
    }
    return turn
}

/**
 * Las luces navideñas del inicio: la serie colgada a lo ancho arriba de todo ([top]) y una sobre la orilla de arriba de
 * cada widget con tarjeta ([tiles] en el tablero [board], en pixeles de esta misma capa; null = sin ellas). Las de los
 * widgets se corren [shift] px con el tablero al deslizar de página. Los focos se turnan (unos prendidos, otros a media
 * luz) con [turn]. No recibe toques.
 */
@Composable
internal fun HolidayLights(
    turn: State<Int>, top: Boolean, board: Rect?, grid: Grid?, tiles: List<Tile>, shift: () -> Float, modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val now = turn.value
        if (top) lightString(now, 0f, 0f, size.width)
        if (board == null || grid == null) return@Canvas
        val cw = board.width / grid.columns
        val ch = board.height / grid.rows
        val inset = WIDGET_INSET.toPx()
        val min = WIDGET_MIN.toPx()
        translate(left = shift()) {
            for ((i, tile) in tiles.withIndex()) {
                val width = tile.width * cw - inset * 2f
                if (!hasLightString(tile, width, min)) continue
                lightString(now + i, board.left + tile.col * cw + inset, board.top + tile.row * ch + WIDGET_TOP.toPx(), width, SMALL)
            }
        }
    }
}

/**
 * ¿Lleva serie este widget, con [width] px de orilla libre? Solo los que tienen tarjeta (el auto, la carretera, la imagen
 * y los «sin fondo» no tienen orilla de dónde colgarla) y donde cabe al menos [minWidth] px.
 */
internal fun hasLightString(tile: Tile, width: Float, minWidth: Float) = !tile.plain && !tile.cardless && width >= minWidth

/**
 * Las luces navideñas de la barra, con [turn]. Abajo: a lo largo de su orilla de arriba, con los focos colgando sobre
 * ella. De lado ([vertical]): la misma serie girada, con el cable pegado a la orilla de la pantalla y los focos hacia
 * adentro; a la izquierda gira −90° desde la esquina de abajo y a la derecha ([right]) +90° desde la de arriba.
 */
@Composable
internal fun BarLights(turn: State<Int>, vertical: Boolean, right: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val now = turn.value
        when {
            !vertical -> lightString(now, 0f, 0f, size.width, SMALL)
            right -> translate(left = size.width) { rotate(90f, Offset.Zero) { lightString(now, 0f, 0f, size.height, SMALL) } }
            else -> translate(top = size.height) { rotate(-90f, Offset.Zero) { lightString(now, 0f, 0f, size.height, SMALL) } }
        }
    }
}

/** Una serie de [width] de ancho colgada desde ([left], [top]): su cable en colgaduras y sus focos, a [scale]. */
private fun DrawScope.lightString(turn: Int, left: Float, top: Float, width: Float, scale: Float = 1f) {
    val swags = ceil(width / (SWAG_WIDTH.toPx() * scale)).toInt().coerceAtLeast(1)
    val span = width / swags
    val drop = SWAG_DROP.toPx() * scale
    val wire = Path()
    wire.moveTo(left, top)
    // Cada colgadura es una curva con el control a 2 × la caída: su punto más bajo queda justo a [drop].
    repeat(swags) { wire.quadraticTo(left + span * (it + 0.5f), top + drop * 2f, left + span * (it + 1), top) }
    drawPath(wire, WIRE, style = Stroke(1.5.dp.toPx() * scale))
    val bulb = Size(BULB_WIDTH.toPx() * scale, BULB_HEIGHT.toPx() * scale)
    val socket = SOCKET.toPx() * scale
    val glow = GLOW.toPx() * scale
    var index = 0
    repeat(swags) { swag ->
        for (spot in BULB_SPOTS) {
            val x = left + span * (swag + spot)
            val hang = top + drop * 4f * spot * (1f - spot)
            // Una que otra cuelga más, de su propio cablecito (siempre las mismas: no brincan al parpadear).
            val extra = EXTRA_HANG[index % EXTRA_HANG.size].dp.toPx() * scale
            if (extra > 0f) drawLine(WIRE, Offset(x, hang), Offset(x, hang + extra), 1.5.dp.toPx() * scale)
            val y = hang + extra
            val color = BULB_COLORS[index % BULB_COLORS.size]
            val lit = (index + turn) % 2 == 0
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
