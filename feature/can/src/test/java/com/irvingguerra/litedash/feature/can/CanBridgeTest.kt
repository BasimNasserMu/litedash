package com.irvingguerra.litedash.feature.can

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.Socket

/** El puente por TCP de verdad (loopback), como lo usaría una terminal en la pantalla. */
class CanBridgeTest {
    private val port = 35_901
    private val bridge = CanBridge(port) { "LilyGO T-CAN485 · tcan485-lo 1.1" }

    @After fun stop() = bridge.stop()

    private fun connect(): Socket {
        bridge.start()
        repeat(50) {
            runCatching { return Socket(InetAddress.getLoopbackAddress(), port).apply { soTimeout = 2_000 } }
            Thread.sleep(20)
        }
        error("bridge did not start")
    }

    private fun Socket.ask(cmd: String): String {
        getOutputStream().write((cmd + "\r").toByteArray())
        val bytes = java.io.ByteArrayOutputStream()
        while (true) {
            val b = getInputStream().read()
            if (b == '\r'.code || b == 7) return bytes.toString("UTF-8") + (if (b == 7) "<BELL>" else "")
            bytes.write(b)
        }
    }

    private fun waitClients(n: Int) = repeat(100) { if (bridge.clientCount == n) return else Thread.sleep(10) }

    @Test fun formatIsTheInverseOfParse() {
        for (line in listOf("t1C480ED000000000002A", "T18DAF1103021003", "t0010", "t7FF2DEAD")) {
            val f = SlcanProtocol.parse(line, 0)!!
            assertEquals(line + "\r", String(SlcanProtocol.format(f)))
        }
    }

    @Test fun answersLikeTheBoardAndRefusesTransmit() {
        connect().use { s ->
            assertEquals("vlitedash-bridge LilyGO T-CAN485 · tcan485-lo 1.1", s.ask("v"))
            assertEquals("<BELL>", s.ask("t1230"))
            assertEquals("<BELL>", s.ask("T123456780"))
            assertEquals("<BELL>", s.ask("S4"))
            assertEquals("", s.ask("S6"))
        }
    }

    @Test fun streamsOnlyAfterOpen() {
        connect().use { s ->
            waitClients(1)
            val f = SlcanProtocol.parse("t0B48000000000000011F", 0)!!
            bridge.publish(listOf(f)) // not open yet: nothing
            assertEquals("", s.ask("L"))
            bridge.publish(listOf(f, SlcanProtocol.parse("t1C480ED000000000002A", 0)!!))
            val got = StringBuilder()
            while (got.count { it == '\r' } < 2) got.append(s.getInputStream().read().toChar())
            assertEquals("t0B48000000000000011F\rt1C480ED000000000002A\r", got.toString())
            assertTrue(bridge.drops.get() == 0L)
        }
    }
}
