package com.irvingguerra.litedash

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.irvingguerra.litedash.feature.map.AlertKind
import com.irvingguerra.litedash.feature.map.GuidanceState
import com.irvingguerra.litedash.feature.map.RoadAlert
import com.irvingguerra.litedash.feature.map.Route
import java.util.Locale
import kotlin.math.roundToInt

/** Lo que toca decir: una vuelta ([distanceM] = «en tantos metros»; null = ya, «gira…»), la llegada o un aviso. */
internal sealed interface VoiceCue {
    data class Turn(val maneuver: Int, val distanceM: Double?) : VoiceCue
    data object Arrive : VoiceCue
    data class Alert(val alert: RoadAlert) : VoiceCue
}

/**
 * Cuándo hablar, con cada lectura del GPS: cada vuelta dos veces (de lejos con la distancia, ~[FAR_S] s antes, y ya
 * encima, ~[NEAR_S] s antes), la llegada una vez y cada aviso del camino una vez. Fuera de la ruta, nada. Sin Android:
 * se prueba en la JVM.
 */
internal class VoiceCues {
    private var route: Route? = null
    private var maneuver = -1
    private var farSaid = false
    private var nearSaid = false
    private var arrivedSaid = false
    private var alertSaid: RoadAlert? = null

    fun next(route: Route, s: GuidanceState, speedMps: Float?, alert: RoadAlert?): VoiceCue? {
        if (route !== this.route) {
            this.route = route
            maneuver = -1
            alertSaid = null
        }
        if (s.offRoute) return null
        if (s.arrived) {
            if (arrivedSaid) return null
            arrivedSaid = true
            return VoiceCue.Arrive
        }
        arrivedSaid = false
        if (s.next != maneuver) {
            maneuver = s.next
            farSaid = false
            nearSaid = false
        }
        val v = maxOf(speedMps ?: 0f, MIN_SPEED_MPS).toDouble()
        val near = maxOf(NEAR_MIN_M, v * NEAR_S)
        val far = (v * FAR_S).coerceIn(FAR_MIN_M, FAR_MAX_M)
        if (!nearSaid && s.toNextM <= near) {
            nearSaid = true
            farSaid = true
            return VoiceCue.Turn(maneuver, null)
        }
        // De lejos solo si falta bastante para el «ya» (si no, se encimarían).
        if (!farSaid && s.toNextM <= far) {
            farSaid = true
            if (s.toNextM > near + FAR_GAP_M) return VoiceCue.Turn(maneuver, s.toNextM)
        }
        if (alert != null && alert != alertSaid) {
            alertSaid = alert
            return VoiceCue.Alert(alert)
        }
        return null
    }

    private companion object {
        /** Más lento que esto (o sin velocidad) se cuenta como 30 km/h: parado igual hay que avisar a tiempo. */
        const val MIN_SPEED_MPS = 8.33f
        const val NEAR_S = 7.0
        const val NEAR_MIN_M = 60.0
        const val FAR_S = 25.0
        const val FAR_MIN_M = 250.0
        const val FAR_MAX_M = 1500.0
        const val FAR_GAP_M = 80.0
    }
}

private const val KM_FROM_M = 1250.0

/** La distancia como se dice: en metros de 50 en 50 (de 10 en 10 cerca), en km con medio; en pies de 100 en 100, millas con décima. */
internal fun spokenDistance(context: Context, meters: Double, miles: Boolean, locale: Locale): String = if (miles) {
    val ft = meters * 3.28084
    if (ft < 1000) context.getString(R.string.voice_in_ft, (ft / 100).roundToInt().coerceAtLeast(1) * 100)
    else context.getString(R.string.voice_in_mi, decimal(meters / 1609.344, 10, locale))
} else {
    // Hasta 1250 m en metros: los km salen siempre con decimal («1.5»), sin «1 kilómetros» y con la forma de plural que
    // va con un decimal en todos los idiomas (la voz avisa a lo más 1.5 km antes).
    if (meters < KM_FROM_M) context.getString(R.string.voice_in_m, roundMeters(meters))
    else context.getString(R.string.voice_in_km, decimal(meters / 1000, 2, locale))
}

internal fun roundMeters(m: Double): Int = if (m < 100) ((m / 10).roundToInt() * 10).coerceAtLeast(10) else (m / 50).roundToInt() * 50

/** [value] redondeado a 1/[steps] y sin «.0»: «2», «1.5» (con la coma o el punto de [locale]). */
internal fun decimal(value: Double, steps: Int, locale: Locale): String {
    val r = (value * steps).roundToInt() / steps.toDouble()
    return if (r == r.toLong().toDouble()) r.toLong().toString() else String.format(locale, "%.1f", r)
}

/**
 * La guía por voz: habla con la voz de la pantalla (Texto a voz de Android) lo que dice [VoiceCues], bajando la música
 * mientras habla. Vive mientras hay guía y «Guía por voz» está prendida; sin voz instalada, calla.
 */
@Composable
internal fun VoiceGuide(d: Dependencies, session: DriveSession) {
    if (!d.prefs.voiceGuide) return
    val context = LocalContext.current
    val locale = currentLocale()
    val voice = remember(context, locale) { Voice(context.applicationContext, locale) }
    DisposableEffect(voice) { onDispose { voice.close() } }
    val cues = remember(session) { VoiceCues() }
    val s = session.state
    val route = session.route
    // Los textos, como los de la pantalla (mismo idioma, mismas palabras).
    val turnText = s?.takeIf { !it.arrived && !it.offRoute && it.next in route.maneuvers.indices }?.let { maneuverText(route.maneuvers[it.next], session) }
    val arriveText = arrivedText(session)
    val alertTexts = AlertKind.entries.associateWith { stringResource(voiceAlertText(it)) }
    val texts by rememberUpdatedState(Triple(turnText, arriveText, alertTexts))
    val miles = d.prefs.units.miles
    val speed = d.trip.position?.takeIf { it.hasSpeed() }?.speed
    LaunchedEffect(s) {
        s ?: return@LaunchedEffect
        val alert = nextRoadAlert(route.alerts, s.doneM) { d.prefs.alertOn(it) }?.first
        val (turn, arrive, alerts) = texts
        val line = when (val cue = cues.next(route, s, speed, alert) ?: return@LaunchedEffect) {
            is VoiceCue.Turn -> turn?.let { t -> cue.distanceM?.let { "${spokenDistance(context, it, miles, locale)}, $t" } ?: t }
            VoiceCue.Arrive -> arrive
            is VoiceCue.Alert -> alerts[cue.alert.kind]
        } ?: return@LaunchedEffect
        voice.say(line)
    }
}

private fun voiceAlertText(kind: AlertKind) = when (kind) {
    AlertKind.STOP -> R.string.voice_alert_stop
    AlertKind.BUMP -> R.string.voice_alert_bump
    AlertKind.CAMERA -> R.string.voice_alert_camera
    AlertKind.TOLL -> R.string.voice_alert_toll
}

/**
 * Los motores de texto a voz que trae la pantalla (sus paquetes). Vacío = la guía no puede hablar (#88: muchas pantallas
 * de auto vienen sin ninguno) y Ajustes lo dice.
 */
internal fun voiceEngines(context: Context): List<String> = runCatching {
    context.packageManager.queryIntentServices(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0).map { it.serviceInfo.packageName }
}.getOrDefault(emptyList())

/** Para el reporte técnico: si la guía por voz está prendida y con qué motores cuenta. */
internal fun voiceInfo(context: Context, on: Boolean): String =
    "Voz: guía=${if (on) "sí" else "no"}, motores=${voiceEngines(context).ifEmpty { listOf("ninguno") }.joinToString()}"

/** Los ajustes de texto a voz de Android (la acción no está en el SDK, pero es la misma desde Android 4). */
internal const val VOICE_SETTINGS = "com.android.settings.TTS_SETTINGS"

/**
 * La voz: Texto a voz de Android en [locale], con el audio de «indicaciones de navegación» y pidiendo que la música baje
 * (no que se pause) mientras habla. Se prende al crearse; lo que se pide antes de estar lista se dice al estarlo (solo lo
 * último).
 */
private class Voice(context: Context, private val locale: Locale) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focusListener = AudioManager.OnAudioFocusChangeListener { }
    private val focus: AudioFocusRequest? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes).setOnAudioFocusChangeListener(focusListener).build()
    } else null

    private val main = Handler(Looper.getMainLooper())
    private val giveBack = Runnable { release() }

    @Volatile private var ready = false
    @Volatile private var pending: String? = null
    private var closed = false
    private val tts: TextToSpeech = TextToSpeech(context) { status ->
        if (status != TextToSpeech.SUCCESS || closed) return@TextToSpeech
        setUp()
    }

    private fun setUp() {
        val ok = tts.setLanguage(locale)
        // Sin la voz de ese idioma, la del idioma sin región (es-MX → es); si tampoco hay, la de fábrica del motor.
        if (ok == TextToSpeech.LANG_MISSING_DATA || ok == TextToSpeech.LANG_NOT_SUPPORTED) tts.setLanguage(Locale(locale.language))
        tts.setAudioAttributes(attributes)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) = release()
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = release()
        })
        ready = true
        pending?.let { pending = null; say(it) }
    }

    fun say(text: String) {
        if (closed) return
        if (!ready) {
            pending = text
            return
        }
        grab()
        // Si la voz se cae a media frase no avisa que terminó: la música regresa sola de todos modos.
        main.removeCallbacks(giveBack)
        main.postDelayed(giveBack, (GIVE_BACK_MIN_MS + text.length * GIVE_BACK_PER_CHAR_MS).coerceAtMost(GIVE_BACK_MAX_MS))
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE) != TextToSpeech.SUCCESS) release()
    }

    @Suppress("DEPRECATION")
    private fun grab() {
        if (focus != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) audio.requestAudioFocus(focus)
        else audio.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
    }

    @Suppress("DEPRECATION")
    private fun release() {
        main.removeCallbacks(giveBack)
        if (focus != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) audio.abandonAudioFocusRequest(focus)
        else audio.abandonAudioFocus(focusListener)
    }

    fun close() {
        closed = true
        ready = false
        tts.stop()
        tts.shutdown()
        release()
    }

    private companion object {
        const val UTTERANCE = "guide"

        /** Lo más que se espera a que la voz diga que terminó: 2 s más ~150 ms por letra, a lo más 12 s. */
        const val GIVE_BACK_MIN_MS = 2_000L
        const val GIVE_BACK_PER_CHAR_MS = 150L
        const val GIVE_BACK_MAX_MS = 12_000L
    }
}
