package com.irvingguerra.litedash.feature.music

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.Shader
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.irvingguerra.litedash.core.ui.Label
import com.irvingguerra.litedash.core.ui.LocalColors
import com.irvingguerra.litedash.core.ui.LocalTextShadow
import com.irvingguerra.litedash.core.ui.TilePadding
import com.irvingguerra.litedash.core.ui.Typography
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/** De qué lado va el texto sobre la carátula: abajo (widget alto) o a la izquierda (ancho). */
internal enum class BleedSide { BOTTOM, LEFT }

/** ¿Cabe la carátula a sangre en un widget de [width] × [height]? En los chicos se queda la carátula en su cuadro. */
internal fun bleedFits(width: Dp, height: Dp): Boolean = height >= BLEED_MIN_HEIGHT && width >= BLEED_MIN_WIDTH

/**
 * La tarjeta de música con piel de vidrio: la carátula llena toda la tarjeta y, del lado del texto, la misma carátula
 * desenfocada se funde con ella y lleva un velo oscuro para leer (idea del reproductor de StradaOS «Mirage», programada
 * aquí). La imagen se arma una vez por canción y tamaño, fuera del hilo principal; nada por cuadro. El texto va en
 * blanco con sombra (sobre una foto se lee en los dos temas).
 */
@Composable
internal fun CoverBleed(
    song: Song,
    label: String?,
    skip: Boolean,
    text: @Composable (tall: Boolean) -> Unit,
    controls: @Composable (Modifier, compact: Boolean) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val side = if (maxWidth < maxHeight * 1.5f) BleedSide.BOTTOM else BleedSide.LEFT
        val density = LocalDensity.current
        val w = with(density) { maxWidth.toPx() }.roundToInt()
        val h = with(density) { maxHeight.toPx() }.roundToInt()
        val image = rememberCoverBleed(song, side, w, h)
        image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        val c = LocalColors.current
        val onImage = remember(c) { c.copy(text = Color.White, textMuted = Color.White.copy(alpha = MUTED_ALPHA)) }
        val shadow = remember(density) { with(density) { Shadow(Color.Black.copy(alpha = SHADOW_ALPHA), Offset(0f, 1.dp.toPx()), 4.dp.toPx()) } }
        val tall = maxHeight > 150.dp
        val roomy = maxHeight >= LABEL_ROOM
        val column = maxWidth * TEXT_SHARE
        CompositionLocalProvider(LocalColors provides onImage, LocalTextShadow provides shadow) {
            val title: @Composable () -> Unit = {
                if (label != null && roomy) Label(label.uppercase(), Typography.label, onImage.textMuted, 1, Modifier.padding(bottom = 2.dp))
                text(tall)
            }
            when (side) {
                BleedSide.BOTTOM -> Column(Modifier.fillMaxSize().padding(TilePadding), verticalArrangement = Arrangement.Bottom) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) { title() }
                    controls(Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp), !skip)
                }
                BleedSide.LEFT -> Box(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxHeight().fillMaxWidth(TEXT_SHARE).padding(TilePadding).padding(start = 6.dp), verticalArrangement = Arrangement.Center) {
                        title()
                        if (tall) controls(Modifier.padding(top = 12.dp), !skip || column < COMPACT_BELOW)
                    }
                    if (!tall) controls(Modifier.align(Alignment.CenterEnd).padding(end = 12.dp), !skip || column < COMPACT_BELOW)
                }
            }
        }
    }
}

/** La carátula armada para [song] a [w] × [h]; mientras se arma la nueva, se queda la de la canción anterior. */
@Composable
private fun rememberCoverBleed(song: Song, side: BleedSide, w: Int, h: Int): ImageBitmap? {
    var shown by remember { mutableStateOf<ImageBitmap?>(null) }
    val art = song.artwork
    // La llave es la canción, no el Bitmap: cada play o pausa trae otra instancia de la misma carátula.
    LaunchedEffect(song.pkg, song.title, song.artist, art == null, side, w, h) {
        if (art == null || w <= 0 || h <= 0) return@LaunchedEffect
        shown = withContext(Dispatchers.Default) { runCatching { coverBleed(art, side, w, h).asImageBitmap() }.getOrNull() } ?: shown
    }
    return shown
}

/**
 * La imagen de la tarjeta: la carátula recortada al centro a lo más [BLEED_MAX] px; encima, la misma muy desenfocada
 * (reducida y vuelta a crecer con filtro) que aparece hacia el lado del texto, y un velo oscuro de ese lado.
 */
internal fun coverBleed(src: Bitmap, side: BleedSide, width: Int, height: Int): Bitmap {
    val scale = minOf(1f, BLEED_MAX.toFloat() / max(width, height))
    val w = max(1, (width * scale).roundToInt())
    val h = max(1, (height * scale).roundToInt())
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val filter = Paint(Paint.FILTER_BITMAP_FLAG)
    // Recortada al centro, sin deformar.
    val aspect = w.toFloat() / h
    val crop = if (src.width.toFloat() / src.height > aspect) {
        val cw = (src.height * aspect).roundToInt()
        Rect((src.width - cw) / 2, 0, (src.width + cw) / 2, src.height)
    } else {
        val ch = (src.width / aspect).roundToInt()
        Rect(0, (src.height - ch) / 2, src.width, (src.height + ch) / 2)
    }
    canvas.drawBitmap(src, crop, Rect(0, 0, w, h), filter)
    // Desenfocada: en dos saltos (a 1/24 y a 1/6) para que no se vean escalones.
    val tiny = Bitmap.createScaledBitmap(out, max(1, w / 24), max(1, h / 24), true)
    val mid = Bitmap.createScaledBitmap(tiny, max(1, w / 6), max(1, h / 6), true)
    val blurred = Bitmap.createScaledBitmap(mid, w, h, true).copy(Bitmap.Config.ARGB_8888, true)
    tiny.recycle()
    mid.recycle()
    // Solo del lado del texto: la máscara deja la desenfocada ahí y la quita hacia la parte nítida.
    val mask = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        shader = when (side) {
            BleedSide.BOTTOM -> LinearGradient(0f, h * 0.30f, 0f, h * 0.64f, 0x00000000, 0xFF000000.toInt(), Shader.TileMode.CLAMP)
            BleedSide.LEFT -> LinearGradient(w * 0.48f, 0f, w * 0.84f, 0f, 0xFF000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
        }
    }
    Canvas(blurred).drawRect(0f, 0f, w.toFloat(), h.toFloat(), mask)
    canvas.drawBitmap(blurred, 0f, 0f, null)
    blurred.recycle()
    // El velo para leer el texto blanco.
    val veil = Paint().apply {
        shader = when (side) {
            BleedSide.BOTTOM -> LinearGradient(0f, h * 0.34f, 0f, h.toFloat(), 0x00000000, VEIL, Shader.TileMode.CLAMP)
            BleedSide.LEFT -> LinearGradient(0f, 0f, w * 0.72f, 0f, VEIL, 0x00000000, Shader.TileMode.CLAMP)
        }
    }
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), veil)
    return out
}

/** El lado más largo de la imagen armada (más no se nota en la tarjeta y gasta memoria). */
private const val BLEED_MAX = 640

/** El velo del lado del texto: negro al 58 %. */
private const val VEIL = 0x94000000.toInt()
private const val MUTED_ALPHA = 0.74f
private const val SHADOW_ALPHA = 0.5f

/** Lo que ocupa la columna del texto en un widget ancho. */
private const val TEXT_SHARE = 0.6f
private val COMPACT_BELOW = 300.dp
private val LABEL_ROOM = 120.dp
private val BLEED_MIN_HEIGHT = 140.dp
private val BLEED_MIN_WIDTH = 240.dp
