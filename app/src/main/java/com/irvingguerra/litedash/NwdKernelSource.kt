package com.irvingguerra.litedash

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.irvingguerra.litedash.core.vehicle.Signal
import com.irvingguerra.litedash.core.vehicle.Source
import com.irvingguerra.litedash.core.vehicle.VehicleBus

enum class NwdState { IDLE, UNAVAILABLE, ON }

/**
 * El servicio del sistema de las pantallas NWD (`com.nwd.kernel`), por push: se registra un callback
 * (`IKernelCallback`) y el chip de a bordo (MCU) avisa lo suyo. Hoy se aprovecha para el VOLTAJE de la
 * batería (`onIntParamsCallback`, id 7, en centivoltios), que se publica en el [VehicleBus] como
 * [Source.NWD] —la fuente más débil: si hay OBD o CAN, ganan ellos—. También se recuerda la fuente de
 * audio del equipo (radio/AUX/BT/vídeo) por si alguna pieza la quiere.
 *
 * Lo demás que da el MCU ya llega por caminos más simples y no se duplica aquí: el encendido (ACC) y la
 * iluminación por avisos ([BootLaunch], [CarLights]), la marcha atrás por aviso
 * (`ACTION_BACKCAR_STATE_CHANGE`, en [ScreenOffActivity]) y las teclas del volante como teclas de Android
 * ([WheelKeys]).
 *
 * El contrato (códigos de transacción y orden del paquete) es el del propio equipo, sacado de su launcher
 * (IKernelFeature/IKernelCallback). Enlaza como una app normal: ni permiso ni raíz (su servicio está
 * exportado y sin permiso). En el emulador hace falta el `<queries>` de `com.nwd.kernel` del manifiesto.
 */
class NwdKernelSource(context: Context, private val bus: VehicleBus) {
    var state by mutableStateOf(NwdState.IDLE)
        private set
    var voltage by mutableStateOf<Float?>(null)
        private set
    /** La fuente de audio del equipo (SourceConstant: 4 radio, 7 AUX, -127 vídeo, -128 música…). */
    var audioSource by mutableStateOf<Int?>(null)
        private set

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var feature: IBinder? = null
    private var bound = false
    private var started = false

    // El callback que el MCU llama. Mismo descriptor que el equipo: responde a sus preguntas
    // (el nombre del paquete y el filtro, que aquí es null = todo) y recibe sus avisos.
    private val callback = object : Binder() {
        init { attachInterface(null, CALLBACK_DESC) }

        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code in 1..0x00FFFFFF) data.enforceInterface(CALLBACK_DESC)
            return when (code) {
                CB_getCanResponseType -> { reply?.writeNoException(); reply?.writeByteArray(null); true }
                CB_getClientPackageName -> { reply?.writeNoException(); reply?.writeString(app.packageName); true }
                CB_onIntParamsCallback -> { onInt(data.readInt(), data.readInt()); true }
                CB_onSourceChange -> { val s = data.readByte().toInt(); main.post { audioSource = s }; true }
                // Se reciben pero hoy no se usan (llegan por otros caminos); se consumen para no romper el paquete.
                CB_onDeviceStateChange -> { data.readInt(); data.readInt(); true }
                CB_onKeyPressChange -> { data.readByte(); data.readByte(); true }
                else -> super.onTransact(code, data, reply, flags)
            }
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            feature = service
            register()
        }

        // Android lo vuelve a conectar solo (BIND_AUTO_CREATE); al reconectar se registra de nuevo.
        override fun onServiceDisconnected(name: ComponentName?) { feature = null }

        override fun onNullBinding(name: ComponentName?) = stopInternal(NwdState.UNAVAILABLE)

        override fun onBindingDied(name: ComponentName?) { feature = null }
    }

    /** Enlaza el servicio si lo hay (idempotente). No bloquea: el registro va al conectar. */
    fun start() {
        if (started) return
        started = true
        val intent = Intent(ACTION).setPackage(PACKAGE)
        if (runCatching { app.packageManager.resolveService(intent, 0) }.getOrNull() == null) {
            state = NwdState.UNAVAILABLE
            started = false
            return
        }
        bound = runCatching { app.bindService(intent, connection, Context.BIND_AUTO_CREATE) }
            .onFailure { Log.w(TAG, "no se pudo enlazar", it) }
            .getOrDefault(false)
        if (!bound) { state = NwdState.UNAVAILABLE; started = false }
    }

    /** Suelta el servicio (al salir de la app). */
    fun stop() = stopInternal(NwdState.IDLE)

    private fun stopInternal(next: NwdState) {
        if (bound) {
            runCatching { unregister() }
            runCatching { app.unbindService(connection) }
        }
        bound = false
        started = false
        feature = null
        main.post {
            bus.publish(Signal.VOLTAGE, null, Source.NWD)
            voltage = null
            audioSource = null
            state = next
        }
    }

    private fun register() {
        val b = feature ?: return
        // Fuera del hilo principal: la transacción es de ida y vuelta (y el MCU pregunta de vuelta en el stub).
        Thread({
            call(b, TX_registCallback) { it.writeStrongBinder(callback) }
            main.post { state = NwdState.ON }
            Log.i(TAG, "registrado en com.nwd.kernel")
        }, "nwd-register").apply { isDaemon = true }.start()
    }

    private fun unregister() {
        val b = feature ?: return
        call(b, TX_unRegistCallback) { it.writeStrongBinder(callback) }
    }

    @Volatile private var loggedVoltage = false

    private fun onInt(id: Int, value: Int) {
        if (id != PARAM_VOLTAGE) return
        val volts = value / 100f // centivoltios → V
        if (!loggedVoltage) { loggedVoltage = true; Log.i(TAG, "voltaje de la batería: $volts V") }
        main.post {
            voltage = volts
            bus.publish(Signal.VOLTAGE, volts, Source.NWD)
        }
    }

    /** writeInterfaceToken(descriptor) + args + transact + readException (como su Proxy). */
    private fun call(b: IBinder, code: Int, write: (Parcel) -> Unit) {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(FEATURE_DESC)
            write(data)
            b.transact(code, data, reply, 0)
            reply.readException()
        } catch (e: Exception) {
            Log.w(TAG, "transacción $code falló", e)
            feature = null
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private companion object {
        const val PACKAGE = "com.nwd.kernel"
        const val ACTION = "com.nwd.kernel.service.KernelService"
        const val FEATURE_DESC = "com.nwd.kernel.aidl.IKernelFeature"
        const val CALLBACK_DESC = "com.nwd.kernel.aidl.IKernelCallback"
        const val TAG = "NwdKernelSource"
        // IKernelFeature (lo que llamamos en el servicio)
        const val TX_registCallback = 11
        const val TX_unRegistCallback = 12
        // IKernelCallback (lo que el MCU llama en nuestro stub)
        const val CB_getCanResponseType = 3
        const val CB_getClientPackageName = 4
        const val CB_onKeyPressChange = 5
        const val CB_onDeviceStateChange = 7
        const val CB_onSourceChange = 9
        const val CB_onIntParamsCallback = 13
        // onIntParamsCallback: id 7 = voltaje de la batería (centivoltios)
        const val PARAM_VOLTAGE = 7
    }
}
