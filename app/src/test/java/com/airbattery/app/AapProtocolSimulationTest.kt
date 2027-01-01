package com.airbattery.app

import com.airbattery.app.bluetooth.BluetoothClassicMonitor
import com.airbattery.app.bluetooth.aap.AapAncMode
import com.airbattery.app.bluetooth.aap.AapConnectionState
import com.airbattery.app.bluetooth.aap.AapDecodedPacket
import com.airbattery.app.bluetooth.aap.AapPacketDecoder
import com.airbattery.app.bluetooth.aap.AapPodPlacement
import com.airbattery.app.bluetooth.aap.AapProtocol
import com.airbattery.app.bluetooth.aap.AapSessionSnapshot
import com.airbattery.app.bluetooth.aap.AapSessionStateReducer
import com.airbattery.app.bluetooth.aap.AapStreamSession
import com.airbattery.app.bluetooth.aap.StrategyFallbackRunner
import com.airbattery.app.bluetooth.aap.withSocketTimeout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class AapProtocolSimulationTest {

    private fun batteryEntry(type: Int, percent: Int, chargingState: Int): ByteArray =
        byteArrayOf(type.toByte(), 0x00, percent.toByte(), chargingState.toByte(), 0x00)

    private fun buildAapMessage(cmd: Int, payload: ByteArray): ByteArray {
        val header = byteArrayOf(
            0x04, 0x00, 0x04, 0x00,
            (cmd and 0xFF).toByte(),
            ((cmd ushr 8) and 0xFF).toByte()
        )
        return header + payload
    }

    @Test
    fun wireEncoders_matchCapodSpecificationExactly() {
        assertEquals(
            "00000400010002000000000000000000",
            AapProtocol.toHex(AapProtocol.encodeHandshake())
        )
        assertEquals(
            "040004000F00FFFFEFFF",
            AapProtocol.toHex(AapProtocol.encodeNotificationEnable1())
        )
        assertEquals(
            "040004000F00FFFFFFFF",
            AapProtocol.toHex(AapProtocol.encodeNotificationEnable2())
        )
        assertEquals(
            "040004004D00D700000000000000",
            AapProtocol.toHex(AapProtocol.encodeInitExt())
        )
        assertEquals(
            "0400040009000D01000000",
            AapProtocol.toHex(AapProtocol.encodeSetAncMode(AapAncMode.OFF))
        )
        assertEquals(
            "0400040009000D02000000",
            AapProtocol.toHex(AapProtocol.encodeSetAncMode(AapAncMode.ANC))
        )
        assertEquals(
            "0400040009000D03000000",
            AapProtocol.toHex(AapProtocol.encodeSetAncMode(AapAncMode.TRANSPARENCY))
        )
    }

    @Test
    fun decodeBatteryInfo_readsExactOnePercentAndIgnoresInvalidValues() {
        val payload = byteArrayOf(0x03) +
            batteryEntry(0x04, 87, 0x02) + // Left 87%, not charging
            batteryEntry(0x02, 92, 0x01) + // Right 92%, charging
            batteryEntry(0x08, 64, 0x05)   // Case 64%, optimized charging

        val decoded = AapPacketDecoder.decode(buildAapMessage(AapProtocol.CMD_BATTERY_INFO, payload))
        assertTrue(decoded is AapDecodedPacket.BatteryInfo)
        val info = decoded as AapDecodedPacket.BatteryInfo

        assertEquals(87, info.left?.levelPercent)
        assertFalse(info.left!!.isCharging)
        assertEquals(92, info.right?.levelPercent)
        assertTrue(info.right!!.isCharging)
        assertEquals(64, info.caseBattery?.levelPercent)
        assertTrue(info.caseBattery!!.isCharging)

        // Fake 0x7F reading after case close and 0xFF disconnected must be ignored
        val stalePayload = byteArrayOf(0x02) +
            batteryEntry(0x08, 0x7F, 0x02) +
            batteryEntry(0x02, 0xFF, 0x04)
        val stale = AapPacketDecoder.decode(
            buildAapMessage(AapProtocol.CMD_BATTERY_INFO, stalePayload)
        ) as AapDecodedPacket.BatteryInfo
        assertNull(stale.caseBattery)
        assertNull(stale.right)
    }

    @Test
    fun reducer_mapsBudRoleAndCachesCaseBatteryOnLidClose() {
        val reducer = AapSessionStateReducer()
        reducer.markConnected("test", nowMs = 1_000L)

        // Initial battery reading with Case = 64%
        val bat1 = buildAapMessage(
            AapProtocol.CMD_BATTERY_INFO,
            byteArrayOf(0x03) +
                batteryEntry(0x04, 73, 0x02) +
                batteryEntry(0x02, 71, 0x02) +
                batteryEntry(0x08, 64, 0x01)
        )
        var snap = reducer.applyRawFrame(bat1, nowMs = 2_000L)
        assertEquals(73, snap.leftBattery?.levelPercent)
        assertEquals(71, snap.rightBattery?.levelPercent)
        assertEquals(64, snap.caseBattery?.levelPercent)
        assertFalse(snap.caseCached)

        // Case closed -> AirPods sends 0x7F for Case -> keep cached 64%
        val bat2 = buildAapMessage(
            AapProtocol.CMD_BATTERY_INFO,
            byteArrayOf(0x03) +
                batteryEntry(0x04, 72, 0x02) +
                batteryEntry(0x02, 70, 0x02) +
                batteryEntry(0x08, 0x7F, 0x02)
        )
        snap = reducer.applyRawFrame(bat2, nowMs = 3_000L)
        assertEquals(72, snap.leftBattery?.levelPercent)
        assertEquals(64, snap.caseBattery?.levelPercent)
        assertTrue(snap.caseCached)

        // Ear detection first (primary=IN_EAR, secondary=NOT_IN_EAR), then bud role switches to RIGHT primary
        snap = reducer.applyRawFrame(
            buildAapMessage(AapProtocol.CMD_EAR_DETECTION, byteArrayOf(0x00, 0x01)),
            nowMs = 4_000L
        )
        assertEquals(AapPodPlacement.IN_EAR, snap.leftPlacement)
        assertEquals(AapPodPlacement.NOT_IN_EAR, snap.rightPlacement)

        snap = reducer.applyRawFrame(
            buildAapMessage(AapProtocol.CMD_BUD_ROLE, byteArrayOf(0x02, 0x00, 0x01, 0x00)),
            nowMs = 5_000L
        )
        assertFalse(snap.primaryPodLeft)
        assertEquals(AapPodPlacement.NOT_IN_EAR, snap.leftPlacement)
        assertEquals(AapPodPlacement.IN_EAR, snap.rightPlacement)
    }

    @Test
    fun endToEndStreamSimulation_handshakeBatteryAncAndDisconnect() {
        val podToAppOut = PipedOutputStream()
        val podToAppIn = PipedInputStream(podToAppOut, 4096)
        val appToPodOut = PipedOutputStream()
        val appToPodIn = PipedInputStream(appToPodOut, 4096)

        val snapshots = CopyOnWriteArrayList<AapSessionSnapshot>()
        val connectedLatch = CountDownLatch(1)
        val batteryLatch = CountDownLatch(1)
        val ancEchoLatch = CountDownLatch(1)
        val doneLatch = CountDownLatch(1)

        val session = AapStreamSession(
            input = podToAppIn,
            output = appToPodOut,
            strategy = "simulated-l2cap",
            onSnapshot = { snap ->
                snapshots.add(snap)
                if (snap.connectionState == AapConnectionState.CONNECTED) {
                    connectedLatch.countDown()
                }
                if (snap.leftBattery?.levelPercent == 87 && snap.rightBattery?.levelPercent == 92) {
                    batteryLatch.countDown()
                }
                if (snap.ancMode == AapAncMode.TRANSPARENCY) {
                    ancEchoLatch.countDown()
                }
                if (snap.connectionState == AapConnectionState.DISCONNECTED && snap.packetsReceived > 0) {
                    doneLatch.countDown()
                }
            }
        )

        val sessionThread = Thread({ session.runLoop() }, "AAP-Sim")
        sessionThread.start()

        assertTrue("Expected CONNECTED state", connectedLatch.await(2, TimeUnit.SECONDS))

        // 1. Read and verify Handshake + Enable1 + Enable2 sent by app
        val handshakeBuf = ByteArray(16)
        readExact(appToPodIn, handshakeBuf)
        assertArrayEquals(AapProtocol.encodeHandshake(), handshakeBuf)

        val enable1Buf = ByteArray(10)
        readExact(appToPodIn, enable1Buf)
        assertArrayEquals(AapProtocol.encodeNotificationEnable1(), enable1Buf)

        val enable2Buf = ByteArray(10)
        readExact(appToPodIn, enable2Buf)
        assertArrayEquals(AapProtocol.encodeNotificationEnable2(), enable2Buf)

        // 2. Simulate AirPods sending ConnectResponse (0x0001) with status = 0
        val connectResp = ByteArray(18)
        connectResp[0] = 0x01
        connectResp[2] = 0x04
        podToAppOut.write(connectResp)
        podToAppOut.flush()

        // Verify app responds with InitExt
        val initExtBuf = ByteArray(14)
        readExact(appToPodIn, initExtBuf)
        assertArrayEquals(AapProtocol.encodeInitExt(), initExtBuf)

        // 3. Simulate AirPods pushing 1% battery packet
        val batteryFrame = buildAapMessage(
            AapProtocol.CMD_BATTERY_INFO,
            byteArrayOf(0x03) +
                batteryEntry(0x04, 87, 0x02) +
                batteryEntry(0x02, 92, 0x02) +
                batteryEntry(0x08, 55, 0x01)
        )
        podToAppOut.write(batteryFrame)
        podToAppOut.flush()
        assertTrue("Expected 1% battery snapshot", batteryLatch.await(2, TimeUnit.SECONDS))

        // 4. App sends ANC command to AirPods
        assertTrue(session.setAncMode(AapAncMode.ANC))
        val ancCmdBuf = ByteArray(11)
        readExact(appToPodIn, ancCmdBuf)
        assertArrayEquals(AapProtocol.encodeSetAncMode(AapAncMode.ANC), ancCmdBuf)

        // 5. AirPods echoes Transparency mode
        val ancEcho = buildAapMessage(
            AapProtocol.CMD_CONTROL,
            byteArrayOf(AapProtocol.CONTROL_LISTEN_MODE.toByte(), AapAncMode.TRANSPARENCY.wireValue.toByte(), 0x00, 0x00, 0x00)
        )
        podToAppOut.write(ancEcho)
        podToAppOut.flush()
        assertTrue("Expected TRANSPARENCY echo", ancEchoLatch.await(2, TimeUnit.SECONDS))

        // 6. Close stream -> clean disconnect
        podToAppOut.close()
        assertTrue("Expected clean disconnect", doneLatch.await(2, TimeUnit.SECONDS))

        val finalSnap = snapshots.last()
        assertEquals(AapConnectionState.DISCONNECTED, finalSnap.connectionState)
        assertEquals(87, finalSnap.leftBattery?.levelPercent)
        assertEquals(92, finalSnap.rightBattery?.levelPercent)
        assertEquals(55, finalSnap.caseBattery?.levelPercent)
        assertEquals(AapAncMode.TRANSPARENCY, finalSnap.ancMode)
        assertNotNull(finalSnap.lastPacketHex)
    }

    @Test
    fun strategyFallback_advancesPastTimeoutToWinningSocket() = runBlocking {
        val tried = mutableListOf<String>()
        val result = StrategyFallbackRunner.tryAll(
            strategies = listOf(
                "createInsecureL2capSocket" to suspend {
                    tried.add("createInsecureL2capSocket")
                    throw IOException("Timed out waiting for 3500 ms")
                },
                "LibrePods-Secure[A16QPR3]" to suspend {
                    tried.add("LibrePods-Secure[A16QPR3]")
                    "connected-socket"
                }
            )
        )

        assertEquals(listOf("createInsecureL2capSocket", "LibrePods-Secure[A16QPR3]"), tried)
        assertEquals("LibrePods-Secure[A16QPR3]", result.winnerName)
        assertEquals("connected-socket", result.winner)
        assertNull(result.lastError)
        assertTrue(result.summary.contains("Timed out"))
        assertTrue(result.summary.contains("LibrePods-Secure[A16QPR3]: OK"))
    }

    @Test(expected = CancellationException::class)
    fun strategyFallback_rethrowsCancellationException() = runBlocking {
        StrategyFallbackRunner.tryAll(
            strategies = listOf(
                "CancelledSocket" to suspend {
                    throw CancellationException("job cancelled")
                },
                "ShouldNotRun" to suspend {
                    "nope"
                }
            )
        )
        Unit
    }

    @Test
    fun strategyFallback_advancesPastRealWithTimeoutCancellationException() = runBlocking {
        val tried = mutableListOf<String>()
        val result = StrategyFallbackRunner.tryAll(
            strategies = listOf(
                "HangingSocket1" to suspend {
                    tried.add("HangingSocket1")
                    withSocketTimeout(30L) {
                        delay(5_000L)
                        "never"
                    }
                },
                "RawTimeoutSocket2" to suspend {
                    tried.add("RawTimeoutSocket2")
                    kotlinx.coroutines.withTimeout(30L) {
                        delay(5_000L)
                        "never"
                    }
                },
                "WorkingSocket3" to suspend {
                    tried.add("WorkingSocket3")
                    "connected"
                }
            )
        )
        assertEquals(listOf("HangingSocket1", "RawTimeoutSocket2", "WorkingSocket3"), tried)
        assertEquals("WorkingSocket3", result.winnerName)
        assertEquals("connected", result.winner)
        assertNull(result.lastError)
    }

    @Test
    fun parseIphoneAccevBattery_decodesAppleHfpBatteryEvents() {
        // [count=2, key=1 (battery), val=7 (80%), key=2 (docked), val=0]
        assertEquals(80, BluetoothClassicMonitor.parseIphoneAccevBattery(arrayOf(2, 1, 7, 2, 0)))
        // String values from some ROMs
        assertEquals(100, BluetoothClassicMonitor.parseIphoneAccevBattery(arrayOf("1", "1", "9")))
        assertEquals(10, BluetoothClassicMonitor.parseIphoneAccevBattery(arrayOf(1, 1, 0)))
        // No battery key or malformed args
        assertNull(BluetoothClassicMonitor.parseIphoneAccevBattery(arrayOf(1, 2, 0)))
        assertNull(BluetoothClassicMonitor.parseIphoneAccevBattery(arrayOf(1, 1, 15)))
        assertNull(BluetoothClassicMonitor.parseIphoneAccevBattery(emptyArray()))
        assertNull(BluetoothClassicMonitor.parseIphoneAccevBattery(null))
    }

    private fun readExact(input: PipedInputStream, dest: ByteArray) {
        var offset = 0
        while (offset < dest.size) {
            val n = input.read(dest, offset, dest.size - offset)
            if (n <= 0) throw AssertionError("Unexpected EOF at $offset/${dest.size}")
            offset += n
        }
    }
}
