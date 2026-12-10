package com.irvingguerra.litedash.core.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.core.content.ContextCompat
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Proporción (ancho / alto) de lo que se ve de [MorseMark]: 184 unidades de ancho por
 * las 36 de alto de la raya y los puntos. Para darle a su caja la medida justa.
 */
const val MORSE_ASPECT = 184f / 36f

/**
 * La marca suelta —·· (brand/logo/litedash-marca-*.svg), dibujada sin imágenes (en Navidad lleva el gorro, que sí es una).
 * Mismas proporciones que el SVG: lienzo de 184 × 48 unidades.
 */
@Composable
fun MorseMark(modifier: Modifier = Modifier, color: Color = LocalColors.current.text, light: Color = Brand.Amber) {
    val hat = rememberHolidayHat()
    Canvas(modifier) {
        val u = size.width / 184f
        val height = 36f * u
        val y = (size.height - height) / 2f
        drawRoundRect(color, Offset(6f * u, y), Size(76f * u, height), CornerRadius(height / 2f))
        drawCircle(color, 17f * u, Offset(113f * u, size.height / 2f))
        // Con gorro, el último punto es su borla.
        if (hat == null) drawCircle(light, 17f * u, Offset(161f * u, size.height / 2f)) else holidayHat(hat, u, size.height / 2f)
    }
}

/**
 * Temporada navideña (el gorro de la marca, las luces y el Diseño Navidad): del 1 de diciembre al 6 de enero (Día de Reyes). Con el reloj sin poner
 * no hay temporada: las pantallas sin pila arrancan en un 1 de enero viejo (1970, 2015…) y verían el gorro todo el año.
 */
fun holidaySeason(now: Calendar = Calendar.getInstance()): Boolean {
    if (Https.clockLooksWrong(now.timeInMillis)) return false
    val day = now.get(Calendar.DAY_OF_MONTH)
    return when (now.get(Calendar.MONTH)) {
        Calendar.DECEMBER -> true
        Calendar.JANUARY -> day <= 6
        else -> false
    }
}

/**
 * [holidaySeason] para la UI (gorro, luces, Diseño Navidad): se vuelve a revisar cuando el sistema cambia la hora,
 * la fecha o la zona. Las pantallas sin pila arrancan en 1970 y la red pone la hora real un minuto después: sin esto,
 * la Navidad no se veía hasta reabrir. Escucha solo mientras está en composición; sin sondeos ni temporizadores.
 */
@Composable
fun rememberHolidaySeason(): Boolean {
    val context = LocalContext.current.applicationContext
    var season by remember { mutableStateOf(holidaySeason()) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                season = holidaySeason()
            }
        }
        val filter = IntentFilter(Intent.ACTION_TIME_CHANGED).apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        // Avisos del sistema: no hace falta exportarlo (Android 14+ exige decirlo).
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        // Por si la hora cambió entre la composición y el registro.
        season = holidaySeason()
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    return season
}

/** El gorro navideño de la marca, solo en su temporada ([rememberHolidaySeason]); fuera de ella no se lee la imagen. */
@Composable
fun rememberHolidayHat(): ImageBitmap? {
    if (!rememberHolidaySeason()) return null
    return ImageBitmap.imageResource(R.drawable.holiday_hat)
}

// Dónde va el gorro sobre la marca, en sus unidades (y desde el centro); de marca/navidad/construir.py.
private const val HAT_X = 4.64f
private const val HAT_Y = -102.94f
private const val HAT_WIDTH = 188.91f
private const val HAT_HEIGHT = 163.21f
// Punto sobre el que se mece al asentarse: el centro de su borde esponjoso.
private const val HAT_PIVOT_X = 86f
private const val HAT_PIVOT_Y = -21f

/** El gorro en su lugar: cubre medio guion y el primer punto, y su borla ámbar cae donde va el último punto. */
private fun DrawScope.holidayHat(hat: ImageBitmap, u: Float, mid: Float, lift: Float = 0f, tilt: Float = 0f, alpha: Float = 1f) {
    withTransform({
        translate(0f, -lift * u)
        rotate(tilt, Offset(HAT_PIVOT_X * u, mid + HAT_PIVOT_Y * u))
    }) {
        drawImage(
            hat,
            dstOffset = IntOffset((HAT_X * u).roundToInt(), (mid + HAT_Y * u).roundToInt()),
            dstSize = IntSize((HAT_WIDTH * u).roundToInt(), (HAT_HEIGHT * u).roundToInt()),
            alpha = alpha,
        )
    }
}

/** Lo que tarda [MorseMarkIntro] en armarse (ms). */
const val MORSE_INTRO_MS = 1400

/**
 * La marca —·· armándose (animación de entrada): el guion entra desde la izquierda y los
 * dos puntos caen saltando, uno tras otro, hasta su lugar (en navidad, en vez del último punto
 * cae el gorro con su borla). [timeMs] (0..[MORSE_INTRO_MS])
 * se lee al dibujar, así cada cuadro no recompone. Maqueta: marca/animacion/splash.html.
 */
@Composable
fun MorseMarkIntro(timeMs: () -> Float, modifier: Modifier = Modifier, color: Color = LocalColors.current.text, light: Color = Brand.Amber) {
    val hat = rememberHolidayHat()
    Canvas(modifier) {
        val t = timeMs()
        val u = size.width / 184f
        val height = 36f * u
        val mid = size.height / 2f
        val slide = outBack(phase(t, 0f, 600f))
        val x = mix(6f * u - size.width * 1.1f, 6f * u, slide)
        drawRoundRect(color, Offset(x, mid - height / 2f), Size(76f * u, height), CornerRadius(height / 2f), alpha = phase(t, 0f, 160f))
        hoppingDot(color, 113f * u, mid, u, phase(t, 480f, 1180f))
        // En navidad el último punto no cae: lo trae el gorro, que es su borla.
        if (hat == null) {
            hoppingDot(light, 161f * u, mid, u, phase(t, 700f, 1400f))
        } else if (t > HAT_FALLS) {
            val fall = phase(t, HAT_FALLS, HAT_LANDS)
            val settle = phase(t, HAT_LANDS, MORSE_INTRO_MS.toFloat())
            // Cae cada vez más rápido, ladeado; al tocar se mece una vez hasta quedar en su inclinación.
            val tilt = HAT_TILT * (1f - settle) * cos(settle * 1.5f * PI.toFloat())
            holidayHat(hat, u, mid, lift = HAT_DROP * (1f - fall * fall), tilt = tilt, alpha = phase(t, HAT_FALLS, HAT_FALLS + 90f))
        }
    }
}

// La caída del gorro: cuándo empieza y cuándo toca (ms), desde qué altura (unidades de la marca) y cuánto viene ladeado (grados).
private const val HAT_FALLS = 760f
private const val HAT_LANDS = 1160f
private const val HAT_DROP = 150f
private const val HAT_TILT = 13f

/** Un punto que cae y rebota dos veces, apenas aplastado al tocar el piso ([t] de 0 a 1). */
private fun DrawScope.hoppingDot(color: Color, cx: Float, cy: Float, u: Float, t: Float) {
    if (t <= 0f) return
    var y = 0f
    var squash = 0f
    for (i in BOUNCES.indices step 3) {
        val start = BOUNCES[i]
        val end = BOUNCES[i + 1]
        if (t >= end) continue
        val p = (t - start) / (end - start)
        val first = i == 0
        val high = BOUNCES[i + 2]
        y = if (first) -high * (1f - p * p) else -high * 4f * p * (1f - p)
        val landing = max(0f, 1f - abs(p - if (first) 1f else 0f) * 6f)
        squash = (if (first) 0.16f else 0.07f) * landing
        break
    }
    val radius = 17f * u
    val w = 2f * radius * (1f + squash)
    val h = 2f * radius * (1f - squash)
    val floor = cy + radius + y * u
    drawOval(color, Offset(cx - w / 2f, floor - h), Size(w, h), alpha = phase(t, 0f, 0.12f))
}

// Rebotes del punto, de tres en tres: inicio, fin y altura (en unidades del logo).
private val BOUNCES = floatArrayOf(0f, 0.46f, 95f, 0.46f, 0.74f, 22f, 0.74f, 0.92f, 6f)

private fun phase(t: Float, start: Float, end: Float) = ((t - start) / (end - start)).coerceIn(0f, 1f)
private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
private fun outBack(t: Float): Float {
    val c = 1.25f
    return 1f + (c + 1f) * (t - 1f).pow(3) + c * (t - 1f).pow(2)
}
