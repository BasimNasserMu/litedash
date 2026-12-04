package com.irvingguerra.litedash.feature.music

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import java.util.concurrent.Executors

/**
 * Un servicio de las pantallas NWD por Binder (sin su AIDL: códigos documentados por CleanLauncher, @jhontandazo008).
 * No se conecta hasta la primera llamada; si el servicio dice ser otra interfaz ([descriptor]) o no contesta, ya no se
 * le manda nada (un código de otro firmware podría hacer otra cosa). Las llamadas van en su propio hilo, en orden; lo
 * que contestan regresa al hilo principal. Se crea y se usa desde el hilo principal.
 */
internal class NwdBinder(
    context: Context,
    private val action: String,
    private val pkg: String,
    private val descriptor: String,
    private val tag: String,
    private val trace: (String) -> Unit,
) {
    private val context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, tag.replace(' ', '-')) }
    @Volatile private var service: IBinder? = null
    /** Llamadas que esperan la conexión. */
    private val waiting = ArrayList<(IBinder) -> Unit>()
    private var bound = false
    /** El servicio no es el que se espera o no se deja conectar: ya no se intenta. */
    var refused = false
        private set
    val connected: Boolean get() = service != null

    /** Manda [code] con lo que escribe [write]; [read] lee la respuesta y [done] la recibe (null = falló). */
    fun <T> call(code: Int, label: String, write: (Parcel) -> Unit, read: (Parcel) -> T, done: ((T?) -> Unit)? = null) {
        val job = { b: IBinder ->
            val result = transact(b, code, label, write, read)
            if (done != null) main.post { done(result) }
        }
        if (refused) {
            done?.invoke(null)
            return
        }
        val b = service
        if (b != null) {
            worker.execute { job(b) }
            return
        }
        waiting += { binder: IBinder -> worker.execute { job(binder) } }
        // Si no conecta, quien espera respuesta la recibe como fallida.
        if (done != null) pendingFailures += { done(null) }
        if (bound) return
        bound = runCatching { context.bindService(Intent(action).setPackage(pkg), connection, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
        if (!bound) return refuse("no se pudo conectar")
        main.postDelayed(connectTimeout, CONNECT_TIMEOUT_MS)
    }

    /** Solo manda (sin respuesta que leer). */
    fun send(code: Int, label: String, write: (Parcel) -> Unit) = call(code, label, write, read = {})

    private val pendingFailures = ArrayList<() -> Unit>()

    private val connectTimeout = Runnable { if (service == null) refuse("no contestó en $CONNECT_TIMEOUT_MS ms") }

    private fun refuse(why: String) {
        trace("$tag: $why")
        refused = true
        waiting.clear()
        val failures = pendingFailures.toList()
        pendingFailures.clear()
        failures.forEach { it() }
        if (bound) runCatching { context.unbindService(connection) }
        bound = false
        service = null
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            main.removeCallbacks(connectTimeout)
            if (binder == null) return refuse("conectó sin servicio")
            worker.execute {
                val said = runCatching { binder.interfaceDescriptor }.getOrNull()
                main.post {
                    if (refused) return@post
                    if (said != descriptor) return@post refuse("su interfaz es $said")
                    service = binder
                    pendingFailures.clear()
                    val jobs = waiting.toList()
                    waiting.clear()
                    jobs.forEach { it(binder) }
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            // Android lo vuelve a conectar solo si regresa.
            service = null
        }
    }

    private fun <T> transact(binder: IBinder, code: Int, label: String, write: (Parcel) -> Unit, read: (Parcel) -> T): T? {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(descriptor)
            write(data)
            check(binder.transact(code, data, reply, 0)) { "rechazó $code" }
            reply.readException()
            read(reply).also { trace("$tag: $label") }
        } catch (e: Exception) {
            trace("$tag: $label falló (${e.javaClass.simpleName})")
            null
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 3_000L
    }
}
