package com.airbattery.app.bluetooth.aap

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Manages the background lifecycle of a direct BR/EDR L2CAP AAP connection
 * to the connected AirPods device with cancellable connect timeout and auto-retry.
 */
@SuppressLint("MissingPermission")
class AapL2capClient(
    private val onSnapshot: (AapSessionSnapshot) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var activeAddress: String? = null

    @Volatile
    private var activeSession: AapStreamSession? = null

    @Volatile
    private var activeSocket: BluetoothSocket? = null

    private var connectionJob: Job? = null

    fun ensureConnected(device: BluetoothDevice?) {
        if (device == null) {
            disconnect()
            return
        }
        val address = runCatching { device.address }.getOrNull() ?: return
        if (activeAddress == address && connectionJob?.isActive == true) {
            return
        }
        startConnectionLoop(device, address)
    }

    fun reconnectNow(device: BluetoothDevice?) {
        if (device == null) {
            disconnect()
            return
        }
        val address = runCatching { device.address }.getOrNull() ?: return
        startConnectionLoop(device, address)
    }

    fun setAncMode(mode: AapAncMode): Boolean {
        return activeSession?.setAncMode(mode) == true
    }

    fun disconnect() {
        activeAddress = null
        connectionJob?.cancel()
        connectionJob = null
        activeSession?.stop()
        activeSession = null
        closeSocketQuietly(activeSocket)
        activeSocket = null
        onSnapshot(AapSessionSnapshot(connectionState = AapConnectionState.DISCONNECTED))
    }

    private fun startConnectionLoop(device: BluetoothDevice, address: String) {
        connectionJob?.cancel()
        activeSession?.stop()
        closeSocketQuietly(activeSocket)
        activeAddress = address

        connectionJob = scope.launch {
            var attempt = 0
            while (isActive && attempt < RETRY_DELAYS_MS.size && activeAddress == address) {
                var strategyUsed: String? = null
                onSnapshot(
                    AapSessionSnapshot(
                        connectionState = AapConnectionState.CONNECTING,
                        strategy = strategyUsed
                    )
                )

                var sock: BluetoothSocket? = null
                try {
                    val created = L2capSocketFactory.createSocket(device, AapProtocol.AAP_PSM)
                    sock = created.first
                    strategyUsed = created.second
                    activeSocket = sock

                    connectWithTimeout(sock, CONNECT_TIMEOUT_MS, address)

                    val session = AapStreamSession(
                        input = sock.inputStream,
                        output = sock.outputStream,
                        strategy = strategyUsed,
                        onSnapshot = onSnapshot
                    )
                    activeSession = session
                    // Reset retry counter once socket connects cleanly.
                    attempt = 0
                    session.runLoop()
                } catch (e: SecurityException) {
                    onSnapshot(
                        AapSessionSnapshot(
                            connectionState = AapConnectionState.DISCONNECTED,
                            strategy = strategyUsed,
                            lastError = "Thiếu quyền BLUETOOTH_CONNECT: ${e.message}"
                        )
                    )
                    return@launch
                } catch (e: Exception) {
                    val detail = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
                    onSnapshot(
                        AapSessionSnapshot(
                            connectionState = AapConnectionState.DISCONNECTED,
                            strategy = strategyUsed,
                            lastError = "L2CAP thất bại (${attempt + 1}/${RETRY_DELAYS_MS.size}): $detail"
                        )
                    )
                } finally {
                    activeSession?.stop()
                    activeSession = null
                    closeSocketQuietly(sock)
                    if (activeSocket === sock) {
                        activeSocket = null
                    }
                }

                if (!isActive || activeAddress != address) break
                val waitMs = RETRY_DELAYS_MS.getOrElse(attempt) { 10_000L }
                attempt += 1
                delay(waitMs)
            }
        }
    }

    private suspend fun connectWithTimeout(
        socket: BluetoothSocket,
        timeoutMs: Long,
        address: String
    ) {
        val result = CompletableDeferred<Result<Unit>>()
        val cancelled = AtomicBoolean(false)
        val thread = Thread({
            val outcome = runCatching { socket.connect() }
            result.complete(outcome)
            if (cancelled.get() && outcome.isSuccess) {
                closeSocketQuietly(socket)
            }
        }, "AAP-L2CAP-$address").apply {
            isDaemon = true
            start()
        }

        try {
            withTimeout(timeoutMs) {
                result.await().getOrThrow()
            }
        } catch (e: Exception) {
            cancelled.set(true)
            closeSocketQuietly(socket)
            thread.interrupt()
            throw e
        }
    }

    private fun closeSocketQuietly(socket: BluetoothSocket?) {
        runCatching { socket?.close() }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 5_000L
        private val RETRY_DELAYS_MS = longArrayOf(2_000L, 4_000L, 8_000L, 12_000L)
    }
}
