package com.irvingguerra.litedash.feature.can

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.irvingguerra.litedash.core.vehicle.Source
import com.irvingguerra.litedash.core.vehicle.VehicleBus
import com.irvingguerra.litedash.core.vehicle.requestUsbPermission
import com.irvingguerra.litedash.core.vehicle.watchUsbAttached
import com.irvingguerra.litedash.core.vehicle.watchUsbDetached
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

enum class CanState { IDLE, NO_ADAPTER, NO_PERMISSION, CONNECTING, ON, ERROR }

/**
 * El bus CAN del auto por la LilyGO T-CAN485 enchufada por USB, solo escuchando. Se conecta solo al enchufarlo
 * (o si ya estaba al arrancar), decodifica con [CorollaDecoder] y publica en el [VehicleBus] como [Source.CAN],
 * que gana sobre el OBD: la velocidad y las RPM del CAN reemplazan a las del escáner sin tocar nada más.
 *
 * Hilos: el lector USB decodifica en su hilo y deja lo último en [latest]; aquí, en el hilo principal y 10 veces
 * por segundo, se publica lo que cambió y se borra lo que dejó de llegar (así el bus no se entera de cada trama).
 */
class CanRepository(private val context: Context, private val bus: VehicleBus) {
    private val manager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private val main = Handler(Looper.getMainLooper())

    var state by mutableStateOf(CanState.IDLE)
        private set
    var detail by mutableStateOf<String?>(null)
        private set
    var adapterInfo by mutableStateOf<String?>(null)
        private set
    var framesPerSecond by mutableFloatStateOf(0f)
        private set
    var idsSeen by mutableIntStateOf(0)
        private set

    private class Latest(val value: Float, val at: Long, val staleMs: Long)
    private val latest = ConcurrentHashMap<String, Latest>()
    private val published = HashMap<String, Float>()
    private val ids = ConcurrentHashMap.newKeySet<Int>()
    private val frameCount = AtomicInteger()
    private var rateFrom = 0L

    /** Lo que dijo la placa al abrir, para el puente (se lee desde sus hilos). */
    @Volatile private var bridgeInfo: String? = null
    /** Las mismas tramas en SLCAN en 127.0.0.1:35001, para otras herramientas en la pantalla ([CanBridge]). */
    val bridge = CanBridge { bridgeInfo }

    private var link: CanLink? = null
    private var reader: Thread? = null
    private var cancelPermission: (() -> Unit)? = null
    private var stopWatching: (() -> Unit)? = null
    private var started = false

    /** Empieza a esperar el adaptador. Idempotente. */
    fun start() {
        if (started) return
        started = true
        val attached = watchUsbAttached(context) { if (isAdapter(it)) connect(it) }
        val detached = watchUsbDetached(context) { if (isAdapter(it)) disconnect(CanState.NO_ADAPTER, null) }
        stopWatching = { attached(); detached() }
        bridge.start()
        main.post(tick)
        val present = manager.deviceList.values.firstOrNull(::isAdapter)
        if (present != null) connect(present) else state = CanState.NO_ADAPTER
    }

    /** Suelta el adaptador y deja de escuchar (al salir de la app). */
    fun stop() {
        if (!started) return
        started = false
        stopWatching?.invoke()
        stopWatching = null
        main.removeCallbacks(tick)
        disconnect(CanState.IDLE, null)
        bridge.stop()
    }

    /** Volver a intentar (botón de la pantalla, o tras un error). */
    /** ¿Ese dato sale del CAN ahora? (Escuchando y el auto lo da: [CorollaDecoder.PROVIDED].) Estado de Compose. */
    fun provides(signal: String): Boolean = state == CanState.ON && signal in CorollaDecoder.PROVIDED

    fun retry() {
        disconnect(CanState.NO_ADAPTER, null)
        manager.deviceList.values.firstOrNull(::isAdapter)?.let(::connect)
    }

    private fun isAdapter(d: UsbDevice) = d.vendorId == SlcanProtocol.VENDOR_ID && d.productId == SlcanProtocol.PRODUCT_ID

    private fun connect(device: UsbDevice) {
        if (reader != null || state == CanState.CONNECTING) return
        if (!manager.hasPermission(device)) {
            state = CanState.NO_PERMISSION
            cancelPermission?.invoke()
            cancelPermission = requestUsbPermission(context, manager, device, PERMISSION_ACTION, PERMISSION_REQUEST) { granted ->
                cancelPermission = null
                if (granted) connect(device) else state = CanState.NO_PERMISSION
            }
            return
        }
        state = CanState.CONNECTING
        detail = null
        val l = SlcanUsbLink(manager, device)
        link = l
        reader = Thread({
            try {
                l.open()
                main.post {
                    if (link === l) {
                        adapterInfo = l.info
                        bridgeInfo = l.info
                        state = CanState.ON
                    }
                }
                l.run(::onFrames)
                main.post { if (link === l) disconnect(CanState.NO_ADAPTER, null) }
            } catch (t: Throwable) {
                main.post { if (link === l) disconnect(CanState.ERROR, t.message ?: t.javaClass.simpleName) }
            }
        }, "can-reader").apply { isDaemon = true; start() }
    }

    private fun disconnect(next: CanState, why: String?) {
        cancelPermission?.invoke()
        cancelPermission = null
        val l = link
        link = null
        val r = reader
        reader = null
        if (l != null) Thread({ l.close(); r?.join(1_000) }, "can-close").start()
        latest.clear()
        ids.clear()
        published.clear()
        bus.clear(Source.CAN)
        bridgeInfo = null
        framesPerSecond = 0f
        idsSeen = 0
        state = next
        detail = why
    }

    /** Hilo de lectura: decodifica y guarda lo último de cada señal. */
    private fun onFrames(frames: List<CanFrame>) {
        val now = SystemClock.elapsedRealtime()
        frameCount.addAndGet(frames.size)
        bridge.publish(frames)
        for (f in frames) {
            ids.add(f.id)
            if (f.extended || f.id !in CorollaDecoder.IDS) continue
            for (v in CorollaDecoder.decode(f.id, f.data)) latest[v.signal] = Latest(v.value, now, v.staleMs)
        }
    }

    /** Hilo principal, cada 100 ms: publica lo que cambió y borra lo viejo. */
    private val tick = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            val fresh = HashMap<String, Float>()
            for ((k, v) in latest) if (now - v.at <= v.staleMs) fresh[k] = v.value
            // La marcha se arma de dos mensajes.
            val gear = CorollaDecoder.gear(fresh.remove(CorollaDecoder.GEAR_1D0), fresh.remove(CorollaDecoder.MANUAL_3BC))
            if (gear != null) fresh[CanSignal.GEAR] = gear
            for (gone in published.keys - fresh.keys) bus.publish(gone, null, Source.CAN)
            for ((k, v) in fresh) if (published[k] != v) bus.publish(k, v, Source.CAN)
            published.clear()
            published.putAll(fresh)
            if (now - rateFrom >= 1_000) {
                val n = frameCount.getAndSet(0)
                framesPerSecond = if (rateFrom == 0L) 0f else n * 1000f / (now - rateFrom)
                rateFrom = now
                idsSeen = ids.size
            }
            main.postDelayed(this, TICK_MS)
        }
    }

    /** Lo que se está publicando ahora (para la pantalla del Taller). */
    fun snapshot(): Map<String, Float> = HashMap(published)

    private companion object {
        const val PERMISSION_ACTION = "com.irvingguerra.litedash.CAN_USB_PERMISSION"
        const val PERMISSION_REQUEST = 4_301
        const val TICK_MS = 100L
    }
}
