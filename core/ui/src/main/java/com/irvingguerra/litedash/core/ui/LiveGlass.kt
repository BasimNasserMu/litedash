package com.irvingguerra.litedash.core.ui

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toIntSize

/**
 * Lo que hay detrás de un cristal que flota sobre el inicio (la barra): tu fondo y el tablero, cada uno grabado en su
 * capa al dibujarse ([glassSource]). El cristal ([liveBackdrop]) vuelve a dibujar esas capas en su lugar y las dobla:
 * un widget que se desliza por debajo de la barra se ve a través de ella (antes la barra pintaba su propia copia del
 * fondo encima y el widget desaparecía detrás).
 */
class GlassBackdrop {
    internal class Source(val layer: GraphicsLayer, val order: Int) {
        var at by mutableStateOf(Offset.Zero)
    }

    internal val sources = mutableStateListOf<Source>()

    internal fun add(s: Source) {
        val i = sources.indexOfFirst { it.order > s.order }
        if (i < 0) sources.add(s) else sources.add(i, s)
    }

    internal fun remove(s: Source) {
        sources.remove(s)
    }
}

/** El fondo del cristal que flota ahí; null = no hay (va como siempre, con la copia de tu fondo). */
val LocalGlassBackdrop = staticCompositionLocalOf<GlassBackdrop?> { null }

/**
 * Graba lo que se dibuja aquí (y debajo) para el cristal de [backdrop], en el lugar [order] (menor = más atrás). Se
 * dibuja igual que siempre: la capa grabada es la misma que se ve. No poner en algo que contenga al cristal mismo.
 */
fun Modifier.glassSource(backdrop: GlassBackdrop, order: Int): Modifier = composed {
    val layer = rememberGraphicsLayer()
    val source = remember(layer, order) { GlassBackdrop.Source(layer, order) }
    DisposableEffect(backdrop, source) {
        backdrop.add(source)
        onDispose { backdrop.remove(source) }
    }
    onGloballyPositioned { source.at = it.positionInRoot() }.drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
    }
}

/**
 * Lo que hay detrás ([backdrop]) dentro de este cristal, en su lugar: con [lens] (la forma del cristal) doblado en el
 * canto como [GlassLens]; sin ella (esmerilado), desenfocado. Encima, [veil] (lo que oscurece tu fondo en el inicio).
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun Modifier.liveBackdrop(backdrop: GlassBackdrop, lens: Shape?, dark: Boolean, thickness: GlassDepth, veil: (() -> Color)?): Modifier = composed {
    var at by remember { mutableStateOf(Offset.Zero) }
    val layer = rememberGraphicsLayer()
    val glass = remember { LiveLens() }
    onGloballyPositioned { at = it.positionInRoot() }.drawBehind {
        val px = size.toIntSize()
        if (px.width <= 0 || px.height <= 0) return@drawBehind
        layer.record(px) {
            for (s in backdrop.sources) translate(s.at.x - at.x, s.at.y - at.y) { drawLayer(s.layer) }
        }
        layer.renderEffect = if (lens == null) {
            val blur = FROST_BLUR.toPx()
            BlurEffect(blur, blur, TileMode.Clamp)
        } else {
            val radius = when (val o = lens.createOutline(size, layoutDirection, this)) {
                is Outline.Rounded -> o.roundRect.topLeftCornerRadius.x
                else -> 0f
            }
            val k = thickness.scale
            glass.effect(
                size, radius, (LENS_DEPTH * k).toPx(), (LENS_PUSH * k).toPx(), (INNER_SHADOW * k).toPx(),
                if (dark) INNER_SHADOW_ALPHA else INNER_SHADOW_LIGHT,
            )
        }
        drawLayer(layer)
        veil?.let { drawRect(it()) }
    }
}

/** El esmerilado sobre lo que hay detrás: lo bastante para que un widget solo se adivine. */
private val FROST_BLUR = 18.dp
