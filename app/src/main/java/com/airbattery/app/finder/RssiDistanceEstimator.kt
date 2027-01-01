package com.airbattery.app.finder

import kotlin.math.roundToInt

data class ProximityReading(
    val smoothedRssi: Int,
    val percent: Int,
    val label: String
)

/**
 * Smooths raw BLE RSSI readings using an exponential moving average (EMA)
 * and maps them to a 0..100 proximity score and Vietnamese distance estimate.
 */
class RssiDistanceEstimator(
    private val alpha: Float = 0.35f
) {
    private var smoothed: Float? = null

    fun addSample(rawRssi: Int): ProximityReading {
        val clamped = rawRssi.coerceIn(MIN_RSSI, MAX_RSSI).toFloat()
        val current = smoothed
        val next = if (current == null) {
            clamped
        } else {
            alpha * clamped + (1f - alpha) * current
        }
        smoothed = next
        val rounded = next.roundToInt()
        return ProximityReading(
            smoothedRssi = rounded,
            percent = rssiToPercent(rounded),
            label = rssiToLabel(rounded)
        )
    }

    fun reset() {
        smoothed = null
    }

    companion object {
        const val MIN_RSSI = -100
        const val MAX_RSSI = -30

        fun rssiToPercent(rssi: Int): Int {
            val clamped = rssi.coerceIn(MIN_RSSI, MAX_RSSI)
            return (((clamped - MIN_RSSI).toFloat() / (MAX_RSSI - MIN_RSSI)) * 100f)
                .roundToInt()
                .coerceIn(0, 100)
        }

        fun rssiToLabel(rssi: Int): String = when {
            rssi >= -52 -> "Rất gần (< 0.5m)"
            rssi >= -64 -> "Gần (0.5 – 2m)"
            rssi >= -76 -> "Trung bình (2 – 5m)"
            else -> "Xa (> 5m)"
        }
    }
}
