package com.airbattery.app.bluetooth

import com.airbattery.app.model.AirPodsModel
import com.airbattery.app.model.AirPodsStatus
import com.airbattery.app.model.CaseBattery
import com.airbattery.app.model.ModelFilterMode

/**
 * Selects the strongest recent matching AirPods BLE beacon and caches the last known
 * charging case battery for a short window so closing the lid doesn't immediately blank it out.
 */
class BeaconSelector(
    private val staleTimeoutMs: Long = 900_000L,
    private val caseCacheTimeoutMs: Long = 900_000L
) {
    private val recentBeacons = LinkedHashMap<String, AirPodsStatus>()
    private var lastKnownCaseBattery: CaseBattery? = null
    private var lastKnownCaseTimestampMs: Long = 0L

    @Synchronized
    fun onBeaconReceived(
        status: AirPodsStatus,
        filterMode: ModelFilterMode,
        minRssi: Int,
        nowMs: Long = status.timestampMs
    ): AirPodsStatus? {
        if (matchesFilter(status, filterMode, minRssi)) {
            val key = status.bleAddress ?: UNKNOWN_KEY
            recentBeacons[key] = status
        }

        return selectCurrent(filterMode, minRssi, nowMs)
    }

    @Synchronized
    fun selectCurrent(
        filterMode: ModelFilterMode,
        minRssi: Int,
        nowMs: Long = System.currentTimeMillis()
    ): AirPodsStatus? {
        pruneStale(nowMs)

        val best = recentBeacons.values
            .filter { matchesFilter(it, filterMode, minRssi) }
            .maxWithOrNull(compareBy<AirPodsStatus> { it.rssi }.thenBy { it.timestampMs })
            ?: return null

        val resolvedCase = if (best.caseBattery.levelPercent != null) {
            lastKnownCaseBattery = best.caseBattery.copy(isCached = false)
            lastKnownCaseTimestampMs = best.timestampMs
            best.caseBattery
        } else {
            val cached = lastKnownCaseBattery
            if (cached != null && (nowMs - lastKnownCaseTimestampMs) <= caseCacheTimeoutMs) {
                cached.copy(isCached = true)
            } else {
                best.caseBattery
            }
        }

        return best.copy(caseBattery = resolvedCase)
    }

    @Synchronized
    fun clear() {
        recentBeacons.clear()
        lastKnownCaseBattery = null
        lastKnownCaseTimestampMs = 0L
    }

    private fun pruneStale(nowMs: Long) {
        val iterator = recentBeacons.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (nowMs - entry.value.timestampMs > staleTimeoutMs) {
                iterator.remove()
            }
        }

        if (lastKnownCaseBattery != null && (nowMs - lastKnownCaseTimestampMs) > caseCacheTimeoutMs) {
            lastKnownCaseBattery = null
            lastKnownCaseTimestampMs = 0L
        }
    }

    private fun matchesFilter(
        status: AirPodsStatus,
        filterMode: ModelFilterMode,
        minRssi: Int
    ): Boolean {
        if (status.rssi < minRssi) return false
        return when (filterMode) {
            ModelFilterMode.ALL_AIRPODS -> true
            ModelFilterMode.AIRPODS_PRO_1_ONLY -> status.model == AirPodsModel.AIRPODS_PRO_1
        }
    }

    companion object {
        private const val UNKNOWN_KEY = "unknown"
    }
}
