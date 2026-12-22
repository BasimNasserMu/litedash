package com.irvingguerra.litedash.feature.can

import com.irvingguerra.litedash.core.vehicle.Signal

/**
 * Señales que solo da el bus CAN (las de siempre, como velocidad y RPM, usan [Signal]). Van al VehicleBus como
 * números: encendido = 1, apagado = 0. Nombres fijos en inglés, como los de [Signal].
 */
object CanSignal {
    const val ACCELERATOR = "accelerator"           // % del pedal
    const val BRAKE = "brake"                       // 1 = pisado
    const val BRAKE_PRESSURE = "brake_pressure"     // bar en el circuito de freno (sensor del cilindro maestro)
    const val STEERING = "steering_angle"           // ° (positivo = izquierda)
    const val CRUISE_MAIN = "cruise_main"           // 1 = crucero prendido (esperando o activo)
    const val CRUISE_ENGAGED = "cruise_engaged"     // 1 = sosteniendo la velocidad
    const val CRUISE_SET = "cruise_set_speed"       // km/h fijados (o los que retomaría con RES)
    const val CRUISE_BUTTONS = "cruise_buttons"     // bits: 1 = +RES, 2 = -SET, 4 = CANCEL
    const val TRAC_OFF = "trac_off"                 // 1 = control de tracción apagado
    const val VSC_OFF = "vsc_off"                   // 1 = control de estabilidad apagado
    const val GEAR = "gear"                         // [Gear]
    const val GEAR_STEP = "gear_step"               // 1-10 en modo manual (M), 0 si no
    const val HANDBRAKE = "handbrake"               // 1 = puesto
    const val ODOMETER = "odometer"                 // km totales del auto (del tablero)

    // Carrocería (mensajes lentos, ~1 Hz).
    const val DOOR_FL = "door_fl"                   // 1 = abierta (delantera izquierda, la del conductor)
    const val DOOR_FR = "door_fr"
    const val DOOR_RL = "door_rl"
    const val DOOR_RR = "door_rr"
    const val TRUNK = "trunk"                       // 1 = cajuela abierta
    const val BELT_DRIVER = "belt_driver"           // 1 = abrochado
    const val BELT_PASSENGER = "belt_passenger"     // 1 = abrochado o asiento vacío (el auto no los distingue aquí)
    const val LIGHT_SWITCH = "light_switch"         // [LightSwitch]
    const val PARKING_LAMPS = "parking_lamps"       // 1 = prendidas (las cuartos)
    const val LOW_BEAM = "low_beam"
    const val HIGH_BEAM = "high_beam"
    const val FOG_FRONT = "fog_front"
    const val FOG_REAR = "fog_rear"
    const val TURN = "turn"                         // palanca: 0 nada, 1 izquierda, 2 derecha (no el parpadeo)
    const val HAZARD = "hazard"                     // 1 = intermitentes
    const val WIPER = "wiper"                       // [Wiper]
    const val WASHER = "washer"                     // 1 = lanzando agua
    /**
     * 1 = cerrado, 0 = abierto. El auto no dice el estado: solo avisa cada vez que se pone o se quita el seguro, así
     * que esto es el último aviso visto (se queda aunque pase mucho tiempo).
     */
    const val LOCKED = "locked"

    object LightSwitch {
        const val OFF = 0f
        const val PARKING = 1f
        const val HEADLIGHTS = 2f
    }

    object Wiper {
        const val OFF = 0f
        const val LOW = 1f
        const val MED = 2f
        const val HIGH = 3f
        const val SINGLE = 4f
    }

    /** La palanca como número en el bus (null en el bus = no se sabe). */
    object Gear {
        const val P = 0f
        const val R = 1f
        const val N = 2f
        const val D = 3f
        const val M = 4f

        fun label(code: Float?, step: Float?): String = when (code) {
            P -> "P"
            R -> "R"
            N -> "N"
            D -> "D"
            M -> if (step != null && step > 0) "M${step.toInt()}" else "M"
            else -> "—"
        }
    }
}

/**
 * Corolla 2021 (TSS2, sin radar, CVT con M1-M10), bus del tren motriz detrás de la compuerta. Lo confirmado con
 * capturas en CorollaCAN (tools/car_live.py y el DBC de opendbc más el overlay propio). Sin Android: se prueba
 * en la JVM con tramas grabadas.
 */
object CorollaDecoder {
    /** Una lectura con cuánto dura sin repetirse antes de darla por perdida. */
    class Value(val signal: String, val value: Float, val staleMs: Long)

    /**
     * Lo que este auto da por el CAN (lo que publica el lector en el bus): con el adaptador escuchando, los widgets
     * que muestran uno de estos no necesitan el OBD.
     */
    val PROVIDED: Set<String> = setOf(
        Signal.SPEED, Signal.RPM, Signal.THROTTLE, Signal.COOLANT, Signal.FUEL, Signal.AMBIENT,
        CanSignal.ACCELERATOR, CanSignal.BRAKE, CanSignal.BRAKE_PRESSURE, CanSignal.STEERING,
        CanSignal.CRUISE_MAIN, CanSignal.CRUISE_ENGAGED, CanSignal.CRUISE_SET, CanSignal.CRUISE_BUTTONS,
        CanSignal.TRAC_OFF, CanSignal.VSC_OFF, CanSignal.GEAR, CanSignal.GEAR_STEP, CanSignal.HANDBRAKE,
        CanSignal.ODOMETER,
        CanSignal.DOOR_FL, CanSignal.DOOR_FR, CanSignal.DOOR_RL, CanSignal.DOOR_RR, CanSignal.TRUNK,
        CanSignal.BELT_DRIVER, CanSignal.BELT_PASSENGER, CanSignal.LIGHT_SWITCH, CanSignal.PARKING_LAMPS,
        CanSignal.LOW_BEAM, CanSignal.HIGH_BEAM, CanSignal.FOG_FRONT, CanSignal.FOG_REAR, CanSignal.TURN,
        CanSignal.HAZARD, CanSignal.WIPER, CanSignal.WASHER, CanSignal.LOCKED,
    )

    /** Los mensajes que sabe leer: el lector puede ignorar los demás sin decodificarlos. */
    val IDS = setOf(
        0x0B4, 0x1C4, 0x2C1, 0x226, 0x025, 0x361, 0x3B7, 0x1D0, 0x3BC, 0x620, 0x610, 0x2D8, 0x622, 0x614, 0x2F3, 0x621,
        0x3BB, 0x3B0, 0x611, 0x612,
    )

    fun decode(id: Int, d: ByteArray): List<Value> = when (id) {
        // SPEED: bytes 5-6, 0.01 km/h.
        0x0B4 -> if (d.size >= 7) listOf(Value(Signal.SPEED, u16(d, 5) * 0.01f, FAST)) else emptyList()
        // ENGINE_RPM: bytes 0-1 con signo, 0.78125 rpm.
        0x1C4 -> if (d.size >= 2) listOf(Value(Signal.RPM, s16(d, 0) * 0.78125f, FAST)) else emptyList()
        // Pedal del acelerador: byte 6, 0.5 %. También como "Acelerador" (el medidor de LiteDash, rotulado PEDAL).
        0x2C1 -> if (d.size >= 7) (u8(d[6]) * 0.5f).let { listOf(Value(CanSignal.ACCELERATOR, it, FAST), Value(Signal.THROTTLE, it, FAST)) } else emptyList()
        // Freno: byte 4 bit 5 pisado; presión 12 bits (byte 0 bits 0-3 + byte 1), ~0.2 bar/bit (sensor 0-20 MPa del
        // cilindro maestro; un alto en seco ronda 500 cuentas ≈ 100 bar).
        0x226 -> if (d.size >= 5) listOf(
            Value(CanSignal.BRAKE, bit(d, 4, 5), FAST),
            Value(CanSignal.BRAKE_PRESSURE, (((u8(d[0]) and 0x0F) shl 8) or u8(d[1])) * 0.2f, FAST),
        ) else emptyList()
        // Volante: 12 bits con signo (byte 0 bits 3-0 y byte 1), 1.5 °.
        0x025 -> if (d.size >= 2) {
            val raw = ((u8(d[0]) and 0x0F) shl 8) or u8(d[1])
            val signed = if (raw and 0x800 != 0) raw - 0x1000 else raw
            listOf(Value(CanSignal.STEERING, signed * 1.5f, FAST))
        } else emptyList()
        // Crucero: byte 0 bit 2 prendido, bit 1 activo, bits 5/4/3 botones (+RES, -SET, CANCEL); byte 5 velocidad.
        0x361 -> if (d.size >= 6) listOf(
            Value(CanSignal.CRUISE_MAIN, bit(d, 0, 2), CRUISE),
            Value(CanSignal.CRUISE_ENGAGED, bit(d, 0, 1), CRUISE),
            Value(CanSignal.CRUISE_SET, u8(d[5]).toFloat(), CRUISE),
            Value(CanSignal.CRUISE_BUTTONS, ((u8(d[0]) shr 5 and 1) or (u8(d[0]) shr 3 and 2) or (u8(d[0]) shr 1 and 4)).toFloat(), CRUISE),
        ) else emptyList()
        // TRAC / VSC apagados: byte 1 bits 5 y 4.
        0x3B7 -> if (d.size >= 2) listOf(Value(CanSignal.TRAC_OFF, bit(d, 1, 5), SLOW), Value(CanSignal.VSC_OFF, bit(d, 1, 4), SLOW)) else emptyList()
        // Palanca P/R/N/D: byte 2. En M manda 0x3BC (abajo).
        0x1D0 -> if (d.size >= 3) {
            when (u8(d[2])) {
                0x09 -> CanSignal.Gear.P
                0x02 -> CanSignal.Gear.R
                0x0C -> CanSignal.Gear.N
                0x10 -> CanSignal.Gear.D
                else -> null
            }?.let { listOf(Value(GEAR_1D0, it, FAST)) } ?: emptyList()
        } else emptyList()
        // Modo manual: byte 1 bits 5-0 = 2 en M; byte 4 bits 7-4 = la marcha M1-M10.
        0x3BC -> if (d.size >= 5) {
            val manual = u8(d[1]) and 0x3F == 2
            listOf(Value(MANUAL_3BC, if (manual) 1f else 0f, SLOW), Value(CanSignal.GEAR_STEP, if (manual) (u8(d[4]) shr 4).toFloat() else 0f, SLOW))
        } else emptyList()
        // Carrocería: freno de mano byte 7 bit 4; cinturón del conductor byte 7 bit 6 (1 = SIN abrochar); puertas
        // byte 5: bit 5 delantera izq., 4 delantera der., 2 trasera izq., 3 trasera der., 0 cajuela.
        0x620 -> if (d.size >= 8) listOf(
            Value(CanSignal.HANDBRAKE, bit(d, 7, 4), SLOW),
            Value(CanSignal.BELT_DRIVER, 1f - bit(d, 7, 6), SLOW),
            Value(CanSignal.DOOR_FL, bit(d, 5, 5), SLOW),
            Value(CanSignal.DOOR_FR, bit(d, 5, 4), SLOW),
            Value(CanSignal.DOOR_RL, bit(d, 5, 2), SLOW),
            Value(CanSignal.DOOR_RR, bit(d, 5, 3), SLOW),
            Value(CanSignal.TRUNK, bit(d, 5, 0), SLOW),
        ) else emptyList()
        // Cinturón del copiloto: byte 4 bit 3 (1 = sin abrochar con alguien sentado).
        0x610 -> if (d.size >= 5) listOf(Value(CanSignal.BELT_PASSENGER, 1f - bit(d, 4, 3), SLOW)) else emptyList()
        // Perilla de luces: byte 1 (01 apagadas, 08 cuartos, 10 faros).
        0x2D8 -> if (d.size >= 2) {
            when (u8(d[1])) {
                0x01 -> CanSignal.LightSwitch.OFF
                0x08 -> CanSignal.LightSwitch.PARKING
                0x10 -> CanSignal.LightSwitch.HEADLIGHTS
                else -> null
            }?.let { listOf(Value(CanSignal.LIGHT_SWITCH, it, SLOW)) } ?: emptyList()
        } else emptyList()
        // Luces prendidas de verdad: byte 3 bit 4 cuartos, 5 bajas, 6 altas, 3 niebla delantera, 2 niebla trasera.
        0x622 -> if (d.size >= 4) listOf(
            Value(CanSignal.PARKING_LAMPS, bit(d, 3, 4), SLOW),
            Value(CanSignal.LOW_BEAM, bit(d, 3, 5), SLOW),
            Value(CanSignal.HIGH_BEAM, bit(d, 3, 6), SLOW),
            Value(CanSignal.FOG_FRONT, bit(d, 3, 3), SLOW),
            Value(CanSignal.FOG_REAR, bit(d, 3, 2), SLOW),
        ) else emptyList()
        // Direccionales: byte 3 bits 5-4 (palanca: 1 izquierda, 2 derecha) y bit 3 intermitentes.
        0x614 -> if (d.size >= 4) {
            val turn = (u8(d[3]) shr 4) and 3
            listOf(Value(CanSignal.TURN, if (turn in 1..2) turn.toFloat() else 0f, SLOW), Value(CanSignal.HAZARD, bit(d, 3, 3), SLOW))
        } else emptyList()
        // Limpiaparabrisas: byte 2 la palanca (01 apagado, 20 lento, 02 medio, 04 rápido, 10 una pasada); byte 1 bit 3 agua.
        0x2F3 -> if (d.size >= 3) {
            val wiper = when (u8(d[2])) {
                0x01 -> CanSignal.Wiper.OFF
                0x20 -> CanSignal.Wiper.LOW
                0x02 -> CanSignal.Wiper.MED
                0x04 -> CanSignal.Wiper.HIGH
                0x10 -> CanSignal.Wiper.SINGLE
                else -> null
            }
            listOfNotNull(wiper?.let { Value(CanSignal.WIPER, it, SLOW) }, Value(CanSignal.WASHER, bit(d, 1, 3), SLOW))
        } else emptyList()
        // Seguros: solo mientras dura el aviso (byte 1 bit 7); byte 2 bit 7 = quitar. Lo último visto se queda.
        0x621 -> if (d.size >= 3 && bit(d, 1, 7) == 1f) listOf(Value(CanSignal.LOCKED, 1f - bit(d, 2, 7), REMEMBER)) else emptyList()
        // Temperatura del motor (refrigerante): byte 2, 0.5 °C/bit con -1 de ajuste. Calibrado contra OBD (PID 05).
        0x3BB -> if (d.size >= 3) listOf(Value(Signal.COOLANT, u8(d[2]) * 0.5f - 1f, SLOW)) else emptyList()
        // Temperatura exterior: byte 3, raw - 48 °C (coincide con la del tablero).
        0x3B0 -> if (d.size >= 4) listOf(Value(Signal.AMBIENT, (u8(d[3]) - 48).toFloat(), SLOW)) else emptyList()
        // Odómetro: bytes 4-7, 1 km/bit (big-endian). Confirmado contra OBD (PID A6).
        0x611 -> if (d.size >= 8) listOf(Value(CanSignal.ODOMETER, u32(d, 4), SLOW)) else emptyList()
        // Nivel de gasolina: byte 5, como % del tanque (0xFF = lleno). ESCALA TENTATIVA: aún por confirmar a 3/4 de
        // tanque si es nivel o autonomía; por ahora raw*100/255.
        0x612 -> if (d.size >= 6) listOf(Value(Signal.FUEL, u8(d[5]) * 100f / 255f, SLOW)) else emptyList()
        else -> emptyList()
    }

    /**
     * La marcha sale de dos mensajes: [GEAR_1D0] (P/R/N/D) y [MANUAL_3BC] (si está en M). Son internos: el
     * repositorio los junta en [CanSignal.GEAR] con esto y no los publica sueltos.
     */
    fun gear(fromLever: Float?, manual: Float?): Float? = if (manual == 1f) CanSignal.Gear.M else fromLever

    const val GEAR_1D0 = "_gear_lever"
    const val MANUAL_3BC = "_gear_manual"

    /** Mensajes de 10-100 Hz: perder un segundo ya es raro. */
    private const val FAST = 1_000L
    private const val CRUISE = 1_500L
    /** Mensajes de estado lentos (~1 Hz). */
    private const val SLOW = 3_000L
    /** Lo que solo llega como aviso (los seguros): vale hasta el siguiente aviso. */
    private const val REMEMBER = 24L * 60 * 60 * 1000

    private fun u8(b: Byte) = b.toInt() and 0xFF
    private fun u16(d: ByteArray, o: Int) = (u8(d[o]) shl 8) or u8(d[o + 1])
    private fun u32(d: ByteArray, o: Int): Float =
        ((u8(d[o]).toLong() shl 24) or (u8(d[o + 1]).toLong() shl 16) or (u8(d[o + 2]).toLong() shl 8) or u8(d[o + 3]).toLong()).toFloat()
    private fun s16(d: ByteArray, o: Int) = ((d[o].toInt() shl 8) or u8(d[o + 1])).toShort().toInt()
    private fun bit(d: ByteArray, byte: Int, b: Int) = ((u8(d[byte]) shr b) and 1).toFloat()
}
