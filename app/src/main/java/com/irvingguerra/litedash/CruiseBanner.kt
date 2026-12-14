package com.irvingguerra.litedash

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.irvingguerra.litedash.core.ui.Icon
import com.irvingguerra.litedash.core.ui.Icons
import com.irvingguerra.litedash.core.ui.Label
import com.irvingguerra.litedash.core.ui.LiteDashTheme
import com.irvingguerra.litedash.core.ui.LocalColors
import com.irvingguerra.litedash.core.ui.Typography
import com.irvingguerra.litedash.core.vehicle.Source
import com.irvingguerra.litedash.feature.can.CanSignal
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * El aviso del crucero sobre cualquier app (diseño del 8 dic): arriba al centro, vidrio oscuro. Cada cambio (listo,
 * fijado, +/-, retomado, cancelado, apagado) se ve unos segundos; mientras sostiene la velocidad queda una pastilla
 * chica con la velocidad fijada. Sale solo del CAN; sin el permiso de mostrarse sobre otras apps no hace nada.
 * No recibe toques: la app de abajo se sigue usando.
 */
internal class CruiseBanner(private val context: Context, private val d: Dependencies) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private val scope = MainScope()
    private var view: ComposeView? = null
    private var removeJob: Job? = null

    private var event by mutableStateOf<CruiseEvent?>(null)
    private var shownAt = 0L
    private var engagedAt by mutableStateOf<Int?>(null)

    fun start() {
        val events = CruiseEvents()
        scope.launch {
            snapshotFlow { Triple(on(CanSignal.CRUISE_MAIN), on(CanSignal.CRUISE_ENGAGED), v(CanSignal.CRUISE_SET)?.toInt()) }
                .distinctUntilChanged()
                .collectLatest { (main, engaged, set) ->
                    engagedAt = set?.takeIf { main == true && engaged == true }
                    val now = System.currentTimeMillis()
                    val e = events.update(main, engaged, set, now)
                    if (e != null) {
                        event = e
                        shownAt = now
                    }
                    // collectLatest: un cambio nuevo cancela esta espera; aquí se retoma lo que le quedaba al aviso.
                    if (event != null) {
                        delay((EVENT_MS - (System.currentTimeMillis() - shownAt)).coerceAtLeast(0L))
                        event = null
                    }
                }
        }
        scope.launch {
            snapshotFlow { (event != null || engagedAt != null) && d.prefs.cruiseBanner && !hiddenByCarView }
                .distinctUntilChanged()
                .collectLatest { show -> if (show) attach() else detachSoon() }
        }
    }

    private fun v(signal: String): Float? = d.bus.value(signal)?.takeIf { d.bus.source(signal) == Source.CAN }
    private fun on(signal: String): Boolean? = v(signal)?.let { it >= 1f }

    private fun attach() {
        removeJob?.cancel()
        if (view != null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) return
        val owner = OverlayOwner()
        val v = ComposeView(context).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                LiteDashTheme(dark = true, scale = d.prefs.scale, accent = d.prefs.accentColor) {
                    BannerContent(event, engagedAt, d.prefs.units.miles)
                }
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (TOP_DP * context.resources.displayMetrics.density).toInt()
            title = "LiteDash cruise"
        }
        runCatching { wm.addView(v, params) }.onSuccess { view = v }
    }

    /** Deja terminar el desvanecido antes de quitar la ventana. */
    private fun detachSoon() {
        removeJob?.cancel()
        removeJob = scope.launch {
            delay(FADE_MS + 100L)
            view?.let { runCatching { wm.removeView(it) } }
            view = null
        }
    }

    companion object {
        /** La vista del auto ya tiene su tarjeta de crucero: mientras está abierta el aviso no se pone encima. */
        var hiddenByCarView by mutableStateOf(false)

        private const val EVENT_MS = 4_000L
        private const val FADE_MS = 250L
        private const val TOP_DP = 12
    }
}

/** Lo que Compose pide para vivir en una ventana que no es de una actividad. */
private class OverlayOwner : SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry get() = saved.savedStateRegistry

    init {
        saved.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }
}

/** null = nada (la ventana se está quitando). */
private sealed interface BannerShow {
    data class Event(val e: CruiseEvent) : BannerShow
    data class Pill(val speed: Int) : BannerShow
}

@Composable
private fun BannerContent(event: CruiseEvent?, engagedAt: Int?, miles: Boolean) {
    val show: BannerShow? = event?.let { BannerShow.Event(it) } ?: engagedAt?.let { BannerShow.Pill(it) }
    AnimatedContent(show, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "cruise") { s ->
        when (s) {
            is BannerShow.Event -> EventCard(s.e, miles)
            is BannerShow.Pill -> SetPill(s.speed, miles)
            null -> Box(Modifier.size(1.dp))
        }
    }
}

private fun speedText(kmh: Int?, miles: Boolean): String? =
    kmh?.takeIf { it > 0 }?.let { "%.0f %s".format(it.toFloat().toMiles(miles), if (miles) "mph" else "km/h") }

/** El vidrio del diseño: oscuro, casi opaco (sobre otra app no hay desenfoque detrás), borde claro fino. */
private fun Modifier.glass(shape: RoundedCornerShape) =
    clip(shape).background(Color(0xE61A1D22)).border(1.dp, Color.White.copy(alpha = 0.14f), shape)

@Composable
private fun EventCard(e: CruiseEvent, miles: Boolean) {
    val c = LocalColors.current
    val speed = speedText(e.speed, miles)
    val delta = e.delta.toFloat().toMiles(miles).let { "%.0f".format(it) }
    data class Look(val title: String, val big: String, val tag: String, val color: Color)
    val look = when (e.kind) {
        CruiseKind.READY -> Look("Cruise ready", "Press SET", "READY", c.textMuted)
        CruiseKind.SET -> Look("Cruise set", speed ?: "—", "ON", c.good)
        CruiseKind.UP -> Look("Speed up", speed ?: "—", "+$delta", c.good)
        CruiseKind.DOWN -> Look("Slowed down", speed ?: "—", "−$delta", c.good)
        CruiseKind.RESUMED -> Look("Resumed", speed ?: "—", "ON", c.good)
        CruiseKind.CANCELLED -> Look("Cancelled", speed?.let { "was $it" } ?: "Paused", "PAUSED", c.warning)
        CruiseKind.OFF -> Look("Cruise", "Off", "OFF", c.textMuted)
    }
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.width(380.dp).glass(shape).padding(start = 12.dp, end = 18.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(look.color.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(Icons.speed, look.color, 28.dp)
        }
        Column(Modifier.weight(1f)) {
            Label(look.title, Typography.small, c.textMuted, 1)
            Label(look.big, TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold), maxLines = 1)
        }
        Box(Modifier.clip(RoundedCornerShape(10.dp)).background(look.color.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 6.dp)) {
            Label(look.tag, Typography.small.copy(fontWeight = FontWeight.SemiBold), look.color, 1)
        }
    }
}

/** Sosteniendo la velocidad: solo la pastilla con lo fijado. */
@Composable
private fun SetPill(kmh: Int, miles: Boolean) {
    val c = LocalColors.current
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.glass(shape).padding(start = 8.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(30.dp).clip(CircleShape).background(c.good.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(Icons.speed, c.good, 18.dp)
        }
        Label(speedText(kmh, miles) ?: "—", Typography.subtitle.copy(fontWeight = FontWeight.Bold), maxLines = 1)
    }
}
