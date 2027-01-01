package com.airbattery.app.bluetooth.aap

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Pure-Kotlin helper that wraps a socket operation with [withTimeout] and converts
 * [TimeoutCancellationException] (which extends [CancellationException]) into an [IOException]
 * so fallback loops never mistakenly abort.
 */
suspend fun <T> withSocketTimeout(timeoutMs: Long, block: suspend () -> T): T {
    return try {
        withTimeout(timeoutMs) {
            block()
        }
    } catch (e: TimeoutCancellationException) {
        throw IOException("Timed out waiting for $timeoutMs ms", e)
    }
}

/**
 * Pure-Kotlin helper that iterates over ordered connection strategies until one succeeds,
 * recording a concise per-strategy diagnostic log. Always rethrows true [CancellationException],
 * while treating [TimeoutCancellationException] as a per-strategy timeout failure.
 */
object StrategyFallbackRunner {
    data class AttemptResult<T>(
        val winnerName: String?,
        val winner: T?,
        val summary: String,
        val lastError: String?
    )

    suspend fun <T> tryAll(
        strategies: List<Pair<String, suspend () -> T>>,
        onAttemptStart: (String) -> Unit = {},
        onFailureCleanup: (T?) -> Unit = {}
    ): AttemptResult<T> {
        val logParts = mutableListOf<String>()
        var lastErr: String? = null

        for ((name, action) in strategies) {
            onAttemptStart(name)
            try {
                val value = action()
                logParts.add("$name: OK")
                return AttemptResult(
                    winnerName = name,
                    winner = value,
                    summary = logParts.joinToString("\n"),
                    lastError = null
                )
            } catch (e: TimeoutCancellationException) {
                onFailureCleanup(null)
                val shortMsg = (e.message?.takeIf { it.isNotBlank() } ?: "Timed out")
                    .replace("\n", " ")
                    .take(80)
                lastErr = "$name: $shortMsg"
                logParts.add(lastErr)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                throw e
            } catch (e: Exception) {
                onFailureCleanup(null)
                val shortMsg = (e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName)
                    .replace("\n", " ")
                    .take(80)
                lastErr = "$name: $shortMsg"
                logParts.add(lastErr)
            }
        }

        return AttemptResult(
            winnerName = null,
            winner = null,
            summary = logParts.joinToString("\n"),
            lastError = lastErr ?: "Không có chiến lược L2CAP nào khả dụng."
        )
    }
}

/**
 * Manages a direct BR/EDR L2CAP AAP connection to AirPods.
 * Runs a single clean pass over the device's real L2CAP methods per connection so that
 * HyperOS/Android 16 non-root rejections never flood the Bluetooth radio and interfere
 * with BLE scanning. Manual [reconnectNow] triggers a fresh pass anytime.
 */
@SuppressLint("MissingPermission")
class AapL2capClient(
    private val onSnapshot: (AapSessionSnapshot) -> Unit,
    private val onAllStrategiesTimedOut: () -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var activeAddress: String? = null

    @Volatile
    private var attemptedAddress: String? = null

    @Volatile
    private var activeSession: AapStreamSession? = null

    @Volatile
    private var activeSocket: BluetoothSocket? = null

    @Volatile
    private var preferredStrategyName: String? = null

    private var connectionJob: Job? = null

    fun ensureConnected(adapter: BluetoothAdapter?, device: BluetoothDevice?) {
        if (device == null) {
            disconnect()
            return
        }
        val address = runCatching { device.address }.getOrNull() ?: return
        // Do not retry automatically if a full pass already ran for this connection session.
        if (activeAddress == address && (connectionJob?.isActive == true || activeSession != null)) {
            return
        }
        if (attemptedAddress == address) {
            return
        }
        startSinglePass(adapter, device, address)
    }

    fun reconnectNow(adapter: BluetoothAdapter?, device: BluetoothDevice?) {
        if (device == null) {
            disconnect()
            return
        }
        val address = runCatching { device.address }.getOrNull() ?: return
        attemptedAddress = null
        startSinglePass(adapter, device, address)
    }

    fun setAncMode(mode: AapAncMode): Boolean {
        return activeSession?.setAncMode(mode) == true
    }

    fun disconnect() {
        activeAddress = null
        attemptedAddress = null
        connectionJob?.cancel()
        connectionJob = null
        activeSession?.stop()
        activeSession = null
        closeSocketQuietly(activeSocket)
        activeSocket = null
        onSnapshot(AapSessionSnapshot(connectionState = AapConnectionState.DISCONNECTED))
    }

    private fun startSinglePass(
        adapter: BluetoothAdapter?,
        device: BluetoothDevice,
        address: String
    ) {
        connectionJob?.cancel()
        activeSession?.stop()
        closeSocketQuietly(activeSocket)
        activeAddress = address
        attemptedAddress = address

        connectionJob = scope.launch {
            var emittedTerminalDisconnect = false
            var sessionEstablished = false
            try {
                val baseCandidates = L2capSocketFactory.buildCandidates(adapter, device, AapProtocol.AAP_PSM)
                val preferred = preferredStrategyName
                val ordered = if (preferred != null) {
                    baseCandidates.sortedByDescending { it.name == preferred }
                } else {
                    baseCandidates
                }

                val attemptActions = ordered.map { candidate ->
                    candidate.name to suspend {
                        var sock: BluetoothSocket? = null
                        try {
                            sock = candidate.create()
                            activeSocket = sock
                            connectWithTimeout(sock, PER_STRATEGY_TIMEOUT_MS, address)
                            sock
                        } catch (e: CancellationException) {
                            closeSocketQuietly(sock)
                            if (activeSocket === sock) activeSocket = null
                            throw e
                        } catch (e: Exception) {
                            closeSocketQuietly(sock)
                            if (activeSocket === sock) activeSocket = null
                            throw e
                        }
                    }
                }

                val result = try {
                    StrategyFallbackRunner.tryAll(
                        strategies = attemptActions,
                        onAttemptStart = { name ->
                            onSnapshot(
                                AapSessionSnapshot(
                                    connectionState = AapConnectionState.CONNECTING,
                                    strategy = name
                                )
                            )
                        }
                    )
                } catch (_: CancellationException) {
                    return@launch
                } catch (e: SecurityException) {
                    emittedTerminalDisconnect = true
                    onSnapshot(
                        AapSessionSnapshot(
                            connectionState = AapConnectionState.DISCONNECTED,
                            lastError = "Thiếu quyền BLUETOOTH_CONNECT: ${e.message}"
                        )
                    )
                    return@launch
                }

                val connectedSocket = result.winner
                val winnerName = result.winnerName
                if (connectedSocket != null && winnerName != null) {
                    sessionEstablished = true
                    preferredStrategyName = winnerName
                    activeSocket = connectedSocket
                    val session = AapStreamSession(
                        input = connectedSocket.inputStream,
                        output = connectedSocket.outputStream,
                        strategy = winnerName,
                        onSnapshot = { snap ->
                            if (snap.connectionState == AapConnectionState.DISCONNECTED) {
                                emittedTerminalDisconnect = true
                            }
                            onSnapshot(snap.copy(attemptSummary = result.summary))
                        }
                    )
                    activeSession = session
                    try {
                        session.runLoop()
                    } finally {
                        activeSession = null
                        closeSocketQuietly(connectedSocket)
                        if (activeSocket === connectedSocket) activeSocket = null
                    }
                } else if (isActive) {
                    emittedTerminalDisconnect = true
                    onAllStrategiesTimedOut()
                    onSnapshot(
                        AapSessionSnapshot(
                            connectionState = AapConnectionState.DISCONNECTED,
                            strategy = "${ordered.size} kiểu socket thật",
                            lastError = "HyperOS / Android 16 (chưa root) chặn kênh L2CAP 0x1001 (${ordered.size} kiểu socket đều timeout). Đã tự tắt tự-thử L2CAP để giảm độ trễ BLE xuống mức thấp nhất.",
                            attemptSummary = result.summary
                        )
                    )
                }
            } finally {
                if (!emittedTerminalDisconnect && activeSession == null && (!sessionEstablished || isActive)) {
                    onSnapshot(
                        AapSessionSnapshot(
                            connectionState = AapConnectionState.DISCONNECTED,
                            lastError = if (sessionEstablished) "Mất kết nối AAP" else "Phiên thử L2CAP đã dừng"
                        )
                    )
                }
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
            withSocketTimeout(timeoutMs) {
                result.await().getOrThrow()
            }
        } catch (e: TimeoutCancellationException) {
            cancelled.set(true)
            closeSocketQuietly(socket)
            thread.interrupt()
            throw IOException("Timed out waiting for $timeoutMs ms", e)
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
        private const val PER_STRATEGY_TIMEOUT_MS = 2_000L
    }
}
