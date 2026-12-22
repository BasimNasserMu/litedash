package com.irvingguerra.litedash.feature.can

import com.irvingguerra.litedash.core.vehicle.Signal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tramas grabadas del Corolla (CorollaCAN/logs), con lo que mostró el tablero en ese momento. */
class CorollaDecoderTest {
    private fun hex(s: String) = s.split(' ').map { it.toInt(16).toByte() }.toByteArray()
    private fun decode(id: Int, s: String) = CorollaDecoder.decode(id, hex(s)).associate { it.signal to it.value }

    @Test fun cruiseEngagedWithPlusPressed() {
        // +RES apretado, crucero activo a 62 km/h (byte 5), byte 6 = velocidad 60.
        val v = decode(0x361, "26 4d 00 1f 46 3e 3c 84")
        assertEquals(1f, v[CanSignal.CRUISE_MAIN])
        assertEquals(1f, v[CanSignal.CRUISE_ENGAGED])
        assertEquals(62f, v[CanSignal.CRUISE_SET])
        assertEquals(1f, v[CanSignal.CRUISE_BUTTONS])
    }

    @Test fun cruiseButtonsBits() {
        assertEquals(2f, decode(0x361, "14 00 00 00 00 00 00 00")[CanSignal.CRUISE_BUTTONS])   // -SET
        assertEquals(4f, decode(0x361, "0c 00 00 00 00 00 00 00")[CanSignal.CRUISE_BUTTONS])   // CANCEL
        assertEquals(0f, decode(0x361, "00 00 00 00 00 00 00 00")[CanSignal.CRUISE_MAIN])
    }

    @Test fun speedAndRpm() {
        assertEquals(60.0f, decode(0x0B4, "00 00 00 00 00 17 70 00")[Signal.SPEED]!!, 0.001f)
        assertEquals(800f, decode(0x1C4, "04 00 00 00 00 00 00 00")[Signal.RPM]!!, 0.001f)
    }

    @Test fun steeringIsSigned() {
        assertEquals(-1.5f, decode(0x025, "0f ff 00 00 00 00 00 00")[CanSignal.STEERING])
        assertEquals(30f, decode(0x025, "00 14 00 00 00 00 00 00")[CanSignal.STEERING])
    }

    @Test fun gearLeverAndManual() {
        assertEquals(CanSignal.Gear.P, decode(0x1D0, "00 00 09 00 00 00 00 00")[CorollaDecoder.GEAR_1D0])
        assertEquals(CanSignal.Gear.D, decode(0x1D0, "00 00 10 00 00 00 00 00")[CorollaDecoder.GEAR_1D0])
        val m = decode(0x3BC, "00 02 00 00 40 00 00 00")
        assertEquals(1f, m[CorollaDecoder.MANUAL_3BC])
        assertEquals(4f, m[CanSignal.GEAR_STEP])
        assertEquals(CanSignal.Gear.M, CorollaDecoder.gear(CanSignal.Gear.D, 1f))
        assertEquals(CanSignal.Gear.D, CorollaDecoder.gear(CanSignal.Gear.D, 0f))
        assertEquals("M4", CanSignal.Gear.label(CanSignal.Gear.M, 4f))
        assertNull(CorollaDecoder.gear(null, null))
    }

    @Test fun tractionAndHandbrake() {
        val esp = decode(0x3B7, "00 30 00 00 00 00 00 00")
        assertEquals(1f, esp[CanSignal.TRAC_OFF])
        assertEquals(1f, esp[CanSignal.VSC_OFF])
        assertEquals(1f, decode(0x620, "00 00 00 00 00 00 00 10")[CanSignal.HANDBRAKE])
    }

    @Test fun shortFramesDecodeToNothing() {
        assertTrue(CorollaDecoder.decode(0x0B4, hex("00 00")).isEmpty())
        assertTrue(CorollaDecoder.decode(0x123, hex("00")).isEmpty())
    }

    @Test fun gasPedalAlsoFeedsTheThrottleGauge() {
        val v = decode(0x2C1, "00 00 00 00 00 00 50 00")
        assertEquals(40f, v[CanSignal.ACCELERATOR])
        assertEquals(40f, v[Signal.THROTTLE])
    }

    @Test fun brakePressureAndPressed() {
        // 12 bits = byte 0 bits 0-3 + byte 1: 0x01 0xF4 = 500 cuentas ≈ 100 bar; byte 4 bit 5 = pisado.
        val v = decode(0x226, "01 F4 00 00 20 00 00 00")
        assertEquals(100f, v[CanSignal.BRAKE_PRESSURE]!!, 0.5f)
        assertEquals(1f, v[CanSignal.BRAKE])
        // El bit 6 de byte 0 (0x40) no entra en la presión.
        assertEquals(0f, decode(0x226, "40 00 00 00 00 00 00 00")[CanSignal.BRAKE_PRESSURE]!!, 0.01f)
    }

    @Test fun coolantFromCan() {
        // Byte 2 = 0xA8 (168): 168*0.5 - 1 = 83 °C.
        assertEquals(83f, decode(0x3BB, "00 06 A8 00 00 00 00 00")[Signal.COOLANT]!!, 0.01f)
        assertTrue(CorollaDecoder.decode(0x3BB, hex("00 06")).isEmpty())
    }

    @Test fun outsideTemp() {
        // Byte 3 = 0x3E (62): 62 - 48 = 14 °C.
        assertEquals(14f, decode(0x3B0, "00 00 00 3E 00 00 00 00")[Signal.AMBIENT]!!, 0.01f)
    }

    @Test fun odometerKm() {
        // Bytes 4-7 big-endian: 0x0003A89D = 239 773 km.
        assertEquals(239773f, decode(0x611, "00 00 00 00 00 03 A8 9D")[CanSignal.ODOMETER]!!, 0.5f)
        assertTrue(CorollaDecoder.decode(0x611, hex("00 00 00 00")).isEmpty())
    }

    @Test fun fuelLevelFromCan() {
        // Byte 5 como % del tanque: 0xFF = 100 %, 0xB4 (180) ≈ 70.6 %.
        assertEquals(100f, decode(0x612, "00 00 00 00 00 FF 00 00")[Signal.FUEL]!!, 0.5f)
        assertEquals(70.6f, decode(0x612, "00 00 00 00 00 B4 00 00")[Signal.FUEL]!!, 0.2f)
    }

    @Test fun everythingDecodedIsListedAsProvided() {
        val frames = mapOf(
            0x0B4 to "00 00 00 00 00 17 70 00", 0x1C4 to "07 D0 00 00 00 00 00 00", 0x2C1 to "00 00 00 00 00 00 50 00",
            0x226 to "00 00 00 00 20 00 00 00", 0x025 to "00 10 00 00 00 00 00 00", 0x361 to "26 4d 00 1f 46 3e 3c 84",
            0x3B7 to "00 30 00 00 00 00 00 00", 0x620 to "10 00 00 00 B0 60 00 50", 0x610 to "20 00 00 64 D0 FF FD 40",
            0x2D8 to "00 10 20 00 00 00 00 00", 0x622 to "12 00 08 70 00 00 00 00", 0x614 to "29 00 00 38 00 00 AC E6",
            0x2F3 to "00 08 01 00 00 00 00 00", 0x621 to "11 80 03 00 00 00 00 00",
            0x3BB to "00 06 A8 00 00 00 00 00", 0x3B0 to "00 00 00 3E 00 00 00 00",
            0x611 to "00 00 00 00 00 03 A8 9D", 0x612 to "00 00 00 00 00 FF 00 00",
        )
        val internal = setOf(CorollaDecoder.GEAR_1D0, CorollaDecoder.MANUAL_3BC)
        for ((id, data) in frames) for (s in decode(id, data).keys) {
            if (s !in internal) assertTrue("0x%03X da %s sin listarlo".format(id, s), s in CorollaDecoder.PROVIDED)
        }
    }

    @Test fun doorsAndTrunk() {
        // test_doors: cada puerta abierta por turno (byte 5).
        val closed = decode(0x620, "10 00 00 00 B0 40 00 50")
        for (door in listOf(CanSignal.DOOR_FL, CanSignal.DOOR_FR, CanSignal.DOOR_RL, CanSignal.DOOR_RR, CanSignal.TRUNK)) assertEquals(0f, closed[door])
        assertEquals(1f, decode(0x620, "10 00 00 00 B0 60 00 50")[CanSignal.DOOR_FL])
        assertEquals(1f, decode(0x620, "10 00 00 00 B0 50 00 50")[CanSignal.DOOR_FR])
        assertEquals(1f, decode(0x620, "10 00 00 00 B0 44 00 50")[CanSignal.DOOR_RL])
        assertEquals(1f, decode(0x620, "10 00 00 00 B0 48 00 50")[CanSignal.DOOR_RR])
        assertEquals(1f, decode(0x620, "10 00 00 00 B0 41 00 50")[CanSignal.TRUNK])
    }

    @Test fun seatbelts() {
        assertEquals(1f, decode(0x620, "10 00 00 00 B0 40 00 10")[CanSignal.BELT_DRIVER])
        assertEquals(0f, decode(0x620, "10 00 00 00 B0 40 00 50")[CanSignal.BELT_DRIVER])
        assertEquals(1f, decode(0x610, "20 00 00 64 D0 FF FD 40")[CanSignal.BELT_PASSENGER])
        assertEquals(0f, decode(0x610, "20 00 00 64 D8 FF FD 40")[CanSignal.BELT_PASSENGER])
    }

    @Test fun lights() {
        assertEquals(CanSignal.LightSwitch.OFF, decode(0x2D8, "00 01 00 00 00 00 00 00")[CanSignal.LIGHT_SWITCH])
        assertEquals(CanSignal.LightSwitch.PARKING, decode(0x2D8, "00 08 00 00 00 00 00 00")[CanSignal.LIGHT_SWITCH])
        assertEquals(CanSignal.LightSwitch.HEADLIGHTS, decode(0x2D8, "00 10 00 00 00 00 00 00")[CanSignal.LIGHT_SWITCH])
        val parking = decode(0x622, "12 00 08 10 00 00 00 00")
        assertEquals(1f, parking[CanSignal.PARKING_LAMPS]); assertEquals(0f, parking[CanSignal.LOW_BEAM])
        val low = decode(0x622, "12 00 08 30 00 00 00 00")
        assertEquals(1f, low[CanSignal.LOW_BEAM]); assertEquals(0f, low[CanSignal.HIGH_BEAM])
        assertEquals(1f, decode(0x622, "12 00 08 70 00 00 00 00")[CanSignal.HIGH_BEAM])
        val fogs = decode(0x622, "12 00 08 3C 00 00 00 00")
        assertEquals(1f, fogs[CanSignal.FOG_FRONT]); assertEquals(1f, fogs[CanSignal.FOG_REAR])
        assertEquals(0f, decode(0x622, "12 00 08 38 00 00 00 00")[CanSignal.FOG_REAR])
    }

    @Test fun hazardsAndTurn() {
        val off = decode(0x614, "29 00 00 30 00 00 AC E6")
        assertEquals(0f, off[CanSignal.HAZARD]); assertEquals(0f, off[CanSignal.TURN])
        assertEquals(1f, decode(0x614, "29 00 00 38 00 00 AC E6")[CanSignal.HAZARD])
        assertEquals(1f, decode(0x614, "29 00 00 10 00 00 AC E6")[CanSignal.TURN])
        assertEquals(2f, decode(0x614, "29 00 00 20 00 00 AC E6")[CanSignal.TURN])
    }

    @Test fun wipers() {
        assertEquals(CanSignal.Wiper.OFF, decode(0x2F3, "00 00 01 00 00 00 00 00")[CanSignal.WIPER])
        assertEquals(CanSignal.Wiper.LOW, decode(0x2F3, "00 00 20 00 00 00 00 00")[CanSignal.WIPER])
        assertEquals(CanSignal.Wiper.MED, decode(0x2F3, "00 00 02 00 00 00 00 00")[CanSignal.WIPER])
        assertEquals(CanSignal.Wiper.HIGH, decode(0x2F3, "00 00 04 00 00 00 00 00")[CanSignal.WIPER])
        assertEquals(CanSignal.Wiper.SINGLE, decode(0x2F3, "00 00 10 00 00 00 00 00")[CanSignal.WIPER])
        assertEquals(1f, decode(0x2F3, "00 08 01 00 00 00 00 00")[CanSignal.WASHER])
    }

    @Test fun lockEventsOnly() {
        // test_locks: el aviso dura ~1 s (byte 1 bit 7); fuera de él no se dice nada.
        assertEquals(1f, decode(0x621, "11 80 03 00 00 00 00 00")[CanSignal.LOCKED])   // cerrar, botón del conductor
        assertEquals(0f, decode(0x621, "11 80 83 00 00 00 00 00")[CanSignal.LOCKED])   // abrir
        assertEquals(1f, decode(0x621, "11 80 13 00 00 00 00 00")[CanSignal.LOCKED])   // cerrar, botón del copiloto
        assertNull(decode(0x621, "11 00 00 00 00 00 00 00")[CanSignal.LOCKED])
    }
}
