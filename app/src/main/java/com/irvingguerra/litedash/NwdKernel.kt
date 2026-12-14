package com.irvingguerra.litedash

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Parcel
import android.util.Log
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * El servicio del sistema de las pantallas NWD (`com.nwd.kernel`) por el que su propio panel de volumen cambia el
 * volumen que se oye: el chip de sonido (MCU) no escucha las teclas de volumen de Android. Su botón + llama a
 * `IKernelFeature.setAudioParam(14, nivel)` (14 = volumen del sistema, 0 a `mcu_max_volume`); aquí, la misma llamada
 * y ninguna otra. El servicio arma el paquete para el chip, como con su panel. Sin el servicio (otra pantalla) o si
 * la llamada falla, devuelve false y el volumen va como antes (por tecla).
 */
internal object NwdKernel {
    private const val PACKAGE = "com.nwd.kernel"
    private const val ACTION = "com.nwd.kernel.service.KernelService"
    private const val DESCRIPTOR = "com.nwd.kernel.aidl.IKernelFeature"
    /** `setAudioParam(int, int)` en su AIDL (FIRST_CALL_TRANSACTION + 21), visto en su Proxy. */
    private const val TRANSACTION_SET_AUDIO_PARAM = IBinder.FIRST_CALL_TRANSACTION + 21
    /** El volumen del sistema, el que mueve su panel. */
    private const val AUDIO_SYSTEM_VOLUME = 14
    private const val CONNECT_MS = 1_500L
    private const val TAG = "NwdKernel"

    @Volatile private var binder: IBinder? = null
    @Volatile private var waiting: CountDownLatch? = null
    private var bound = false
    private val lock = Any()
    @Volatile private var available: Boolean? = null

    private fun intent() = Intent(ACTION).setPackage(PACKAGE)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            binder = service
            waiting?.countDown()
        }

        // Android lo vuelve a conectar solo.
        override fun onServiceDisconnected(name: ComponentName?) {
            binder = null
        }

        override fun onBindingDied(name: ComponentName?) = drop(name)

        override fun onNullBinding(name: ComponentName?) = drop(name)
    }

    private lateinit var app: Context

    private fun drop(name: ComponentName?) {
        Log.w(TAG, "sin conexión con $name")
        binder = null
        synchronized(lock) {
            if (bound) runCatching { app.unbindService(connection) }
            bound = false
        }
        waiting?.countDown()
    }

    /** ¿Está el servicio en esta pantalla? (Se busca una vez.) */
    fun available(context: Context): Boolean = available
        ?: (runCatching { context.packageManager.resolveService(intent(), 0) != null }.getOrDefault(false)).also { available = it }

    /** El volumen que se oye a [level] (0 a `mcu_max_volume`). Bloquea hasta conectar: no en el hilo principal. */
    fun setVolume(context: Context, level: Int): Boolean {
        val b = connect(context.applicationContext) ?: return false
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESCRIPTOR)
            data.writeInt(AUDIO_SYSTEM_VOLUME)
            data.writeInt(level)
            b.transact(TRANSACTION_SET_AUDIO_PARAM, data, reply, 0)
            reply.readException()
            true
        } catch (e: Exception) {
            Log.w(TAG, "setAudioParam falló", e)
            binder = null
            false
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private fun connect(context: Context): IBinder? {
        binder?.takeIf { it.isBinderAlive }?.let { return it }
        if (!available(context)) return null
        val latch = CountDownLatch(1)
        synchronized(lock) {
            app = context
            waiting = latch
            if (!bound) {
                bound = runCatching { context.bindService(intent(), connection, Context.BIND_AUTO_CREATE) }
                    .onFailure { Log.w(TAG, "no se pudo conectar", it) }
                    .getOrDefault(false)
                if (!bound) return null
            }
        }
        binder?.takeIf { it.isBinderAlive }?.let { return it }
        latch.await(CONNECT_MS, TimeUnit.MILLISECONDS)
        return binder?.takeIf { it.isBinderAlive }
    }
}
