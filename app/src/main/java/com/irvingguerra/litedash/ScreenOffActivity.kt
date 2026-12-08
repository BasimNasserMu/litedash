package com.irvingguerra.litedash

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.core.content.ContextCompat

/**
 * «Apagar pantalla» (botón de la barra), para manejar de noche sin la luz de la pantalla. La música y la radio siguen
 * sonando. Es la misma función en todas las pantallas; cada una la apaga lo mejor que puede:
 * - **Todas:** negro y el brillo de esta ventana al mínimo.
 * - **NWD y otras con la adición de Allwinner** (`android.os.Hardware.setLcdBacklightEnable`): apaga la luz del LCD de
 *   verdad, un nivel más abajo que el apagado de fábrica, así el kernel cree que sigue prendida y deja pasar las teclas
 *   del volante (siguiente, volumen). Dato de CleanLauncher.
 *
 * Un viaje contando o una ruta guiándose siguen con la pantalla apagada (el GPS no se suelta); si nada lo usaba, no se
 * prende.
 *
 * Se prende al tocar, con Atrás (lo de siempre de Android), en cuanto otra cosa la tapa (cámara de reversa, llamada, otra app: [onPause]) y con
 * las señales que conocemos de cada marca ([WAKE]). Al cerrarse esta actividad, [onDestroy] la prende (si el proceso muere de golpe, no alcanza a correr).
 */
class ScreenOffActivity : Activity() {
    private val wake = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = finish()
    }

    /** El GPS que esta pantalla sostiene (null = no había nada usándolo: no se prende). */
    private var heldTrip: TripRepository? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // El inicio queda tapado y suelta el GPS: si algo lo usaba (un viaje contando, una ruta guiándose), se sostiene
        // aquí para que siga sin dibujar; al despertar, el inicio lo vuelve a pedir antes de que esta se destruya.
        val app = application as LiteDashApp
        if (app.dependenciesReady) app.dependencies.trip.takeIf { it.inUse }?.let {
            it.acquire()
            heldTrip = it
        }
        @Suppress("DEPRECATION") // la forma que sirve desde Android 6
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        window.attributes = window.attributes.apply { screenBrightness = DARKEST }
        val black = View(this).apply { setBackgroundColor(Color.BLACK) }
        setContentView(black)
        // Los botones de la barra de Android, atenuados. Ocultarla del todo no: la primera vez Android pone encima
        // un aviso blanco de «pantalla completa».
        @Suppress("DEPRECATION")
        black.systemUiVisibility = View.SYSTEM_UI_FLAG_LOW_PROFILE
        val filter = IntentFilter().apply { WAKE.forEach(::addAction) }
        ContextCompat.registerReceiver(this, wake, filter, ContextCompat.RECEIVER_EXPORTED)
    }

    override fun onResume() {
        super.onResume()
        backlight(false)
    }

    override fun onPause() {
        super.onPause()
        // Lo que se ponga encima (la cámara de reversa, una llamada, otra app) tiene que verse.
        backlight(true)
        if (!isFinishing) finish()
    }

    override fun onDestroy() {
        // Se cierre como se cierre (toque, Atrás, onPause, avisos), aquí se suelta: si otra app quedó encima, el GPS se apaga.
        heldTrip?.release()
        heldTrip = null
        runCatching { unregisterReceiver(wake) }
        backlight(true)
        super.onDestroy()
    }

    @SuppressLint("ClickableViewAccessibility") // tocar en cualquier lado solo la prende
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) finish()
        return true
    }

    companion object {
        /** El brillo más bajo que acepta una ventana sin apagar del todo (0 lo toman algunas como «de fábrica»). */
        private const val DARKEST = 0.01f

        /**
         * Lo que la prende sola. Reversa y llamadas de las NWD (CleanLauncher); el apagado de Android (quitar la llave):
         * así al volver a dar contacto se ve el inicio.
         */
        internal val WAKE = listOf(
            "com.android.action.ACTION_BACKCAR_STATE_CHANGE",
            "com.bt.ACTION_BT_INCOMING_CALL",
            "com.bt.ACTION_BT_OUTGOING_CALL",
            Intent.ACTION_SCREEN_OFF,
        )

        /** La luz del LCD por la adición de Allwinner/NWD (no existe en otras pantallas: no hace nada). */
        private fun backlight(on: Boolean) {
            runCatching {
                Class.forName("android.os.Hardware").getMethod("setLcdBacklightEnable", Int::class.javaPrimitiveType).invoke(null, if (on) 1 else 0)
            }
        }
    }
}
