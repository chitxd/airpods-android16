package com.airbattery.app.bluetooth.aap

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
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
 * Pure-Kotlin helper that iterates over ordered connection strategies until one succeeds,
 * recording a concise per-strategy diagnostic log.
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
 * Manages a direct BR/EDR L2CAP AAP connection to AirPods using all socket strategies
 * from LibrePods and CAPod. Remembers the winning strategy for fast reconnects.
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

    @Volatile
    private var preferredStrategyName: String? = null

    private var connectionJob: Job? = null

    fun ensureConnected(adapter: BluetoothAdapter?, device: BluetoothDevice?) {
        if (device == null) {
            disconnect()
            return
        }
        val address = runCatching { device.address }.getOrNull() ?: return
        if (activeAddress == address && connectionJob?.isActive == true) {
            return
        }
        startConnectionLoop(adapter, device, address)
    }

    fun reconnectNow(adapter: BluetoothAdapter?, device: BluetoothDevice?) {
        if (device == null) {
            disconnect()
            return
        }
        val address = runCatching { device.address }.getOrNull() ?: return
        startConnectionLoop(adapter, device, address)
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

    private fun startConnectionLoop(
        adapter: BluetoothAdapter?,
        device: BluetoothDevice,
        address: String
    ) {
        connectionJob?.cancel()
        activeSession?.stop()
        closeSocketQuietly(activeSocket)
        activeAddress = address

        connectionJob = scope.launch {
            var cycle = 0
            while (isActive && cycle < RETRY_DELAYS_MS.size && activeAddress == address) {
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
                } catch (e: SecurityException) {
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
                    preferredStrategyName = winnerName
                    activeSocket = connectedSocket
                    val session = AapStreamSession(
                        input = connectedSocket.inputStream,
                        output = connectedSocket.outputStream,
                        strategy = winnerName,
                        onSnapshot = { snap ->
                            onSnapshot(snap.copy(attemptSummary = result.summary))
                        }
                    )
                    activeSession = session
                    cycle = 0
                    try {
                        session.runLoop()
                    } finally {
                        activeSession = null
                        closeSocketQuietly(connectedSocket)
                        if (activeSocket === connectedSocket) activeSocket = null
                    }
                } else {
                    onSnapshot(
                        AapSessionSnapshot(
                            connectionState = AapConnectionState.DISCONNECTED,
                            strategy = null,
                            lastError = "Tất cả ${ordered.size} kiểu socket L2CAP đều thất bại (vòng ${cycle + 1}/${RETRY_DELAYS_MS.size}).",
                            attemptSummary = result.summary
                        )
                    )
                }

                if (!isActive || activeAddress != address) break
                val waitMs = RETRY_DELAYS_MS.getOrElse(cycle) { 12_000L }
                cycle += 1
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
        private const val PER_STRATEGY_TIMEOUT_MS = 3_500L
        private val RETRY_DELAYS_MS = longArrayOf(3_000L, 6_000L, 12_000L)
    }
}
