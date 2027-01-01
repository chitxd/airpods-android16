package com.airbattery.app.battery

import com.airbattery.app.model.BatterySource
import kotlin.math.abs
import kotlin.math.roundToInt

enum class PodSlot {
    LEFT,
    RIGHT
}

data class BatteryEstimateResult(
    val leftMinutes: Int?,
    val rightMinutes: Int?,
    val isCharging: Boolean,
    val learnedLeftDrainRate: Float?,
    val learnedRightDrainRate: Float?
)

/**
 * Pure-Kotlin battery drain & remaining-time estimator inspired by CAPod's DrainModel + BatteryEstimator.
 *  - Uses baseline AirPods Pro Gen 1 drain (~4.5h -> 0.22/hr) and charge (~40m -> 1.50/hr)
 *  - Learns true per-bud drain rate via least-squares linear regression once >= 3 samples span >= 10 minutes
 *  - Automatically resets a slot's sample window on direction change (drain <-> charge) or transport jump (BLE <-> AAP)
 */
class BatteryDrainEstimator(
    initialLeftDrainRate: Float? = null,
    initialRightDrainRate: Float? = null
) {
    private data class Sample(val fraction: Float, val timestampMs: Long)

    private enum class Direction { DRAIN, CHARGE }

    private class SlotTracker {
        var direction: Direction = Direction.DRAIN
        var source: BatterySource? = null
        val samples = ArrayDeque<Sample>()
        var lastDisplayedMinutes: Int? = null

        fun realign(nextDirection: Direction, nextSource: BatterySource) {
            if (direction != nextDirection || source != nextSource) {
                samples.clear()
                lastDisplayedMinutes = null
            }
            direction = nextDirection
            source = nextSource
        }

        fun record(fraction: Float, timestampMs: Long) {
            val last = samples.lastOrNull()
            if (last != null && timestampMs <= last.timestampMs) return
            if (last != null && abs(last.fraction - fraction) < 0.001f && (timestampMs - last.timestampMs) < MIN_DUPLICATE_GAP_MS) {
                return
            }
            samples.addLast(Sample(fraction, timestampMs))
            while (samples.size > MAX_SAMPLES) samples.removeFirst()
        }

        fun recentWindow(): List<Sample> {
            if (samples.isEmpty()) return emptyList()
            val newest = samples.last().timestampMs
            return samples.filter { newest - it.timestampMs <= MAX_WINDOW_MS }
        }
    }

    private val leftTracker = SlotTracker()
    private val rightTracker = SlotTracker()

    private var learnedLeftDrainRate: Float? = initialLeftDrainRate?.takeIf { it in MIN_DRAIN_RATE..MAX_DRAIN_RATE }
    private var learnedRightDrainRate: Float? = initialRightDrainRate?.takeIf { it in MIN_DRAIN_RATE..MAX_DRAIN_RATE }

    @Synchronized
    fun update(
        leftPercent: Int?,
        leftCharging: Boolean,
        rightPercent: Int?,
        rightCharging: Boolean,
        source: BatterySource,
        timestampMs: Long
    ): BatteryEstimateResult {
        val leftResult = updateSlot(
            tracker = leftTracker,
            percent = leftPercent,
            isCharging = leftCharging,
            source = source,
            timestampMs = timestampMs,
            existingLearnedRate = learnedLeftDrainRate,
            onLearnedRate = { learnedLeftDrainRate = it }
        )
        val rightResult = updateSlot(
            tracker = rightTracker,
            percent = rightPercent,
            isCharging = rightCharging,
            source = source,
            timestampMs = timestampMs,
            existingLearnedRate = learnedRightDrainRate,
            onLearnedRate = { learnedRightDrainRate = it }
        )

        return BatteryEstimateResult(
            leftMinutes = leftResult,
            rightMinutes = rightResult,
            isCharging = leftCharging || rightCharging,
            learnedLeftDrainRate = learnedLeftDrainRate,
            learnedRightDrainRate = learnedRightDrainRate
        )
    }

    @Synchronized
    fun reset() {
        leftTracker.samples.clear()
        leftTracker.lastDisplayedMinutes = null
        rightTracker.samples.clear()
        rightTracker.lastDisplayedMinutes = null
    }

    private fun updateSlot(
        tracker: SlotTracker,
        percent: Int?,
        isCharging: Boolean,
        source: BatterySource,
        timestampMs: Long,
        existingLearnedRate: Float?,
        onLearnedRate: (Float) -> Unit
    ): Int? {
        if (percent == null || percent !in 0..100) return null
        val direction = if (isCharging) Direction.CHARGE else Direction.DRAIN
        val fraction = percent / 100f

        tracker.realign(direction, source)
        tracker.record(fraction, timestampMs)

        val recent = tracker.recentWindow()
        val slope = if (recent.size >= MIN_SAMPLES &&
            (recent.last().timestampMs - recent.first().timestampMs) >= MIN_SPAN_MS
        ) {
            regressionSlopePerHour(recent)
        } else {
            null
        }

        val rawMinutes: Int? = if (direction == Direction.DRAIN) {
            val observedDrain = slope?.let { -it }?.takeIf { it in MIN_DRAIN_RATE..MAX_DRAIN_RATE }
            val effectiveRate = if (observedDrain != null) {
                val blended = if (existingLearnedRate == null) {
                    observedDrain
                } else {
                    observedDrain * LEARN_ALPHA + existingLearnedRate * (1f - LEARN_ALPHA)
                }
                onLearnedRate(blended)
                blended
            } else {
                existingLearnedRate ?: BASELINE_DRAIN_RATE_PER_HOUR
            }
            if (fraction <= 0f) null else ((fraction / effectiveRate) * 60.0).roundToInt().takeIf { it in 1..MAX_MINUTES }
        } else {
            if (percent >= 98) return null
            val observedCharge = slope?.takeIf { it in MIN_CHARGE_RATE..MAX_CHARGE_RATE }
            val effectiveRate = observedCharge ?: BASELINE_CHARGE_RATE_PER_HOUR
            val missing = (1f - fraction).coerceAtLeast(0f)
            ((missing / effectiveRate) * 60.0).roundToInt().takeIf { it in 1..MAX_MINUTES }
        }

        if (rawMinutes == null) return null
        val prev = tracker.lastDisplayedMinutes
        val smoothed = if (prev == null) {
            rawMinutes
        } else {
            val alpha = if (rawMinutes < prev) MINUTES_ALPHA_DOWN else MINUTES_ALPHA_UP
            (rawMinutes * alpha + prev * (1f - alpha)).roundToInt()
        }
        tracker.lastDisplayedMinutes = smoothed
        return smoothed
    }

    private fun regressionSlopePerHour(samples: List<Sample>): Float? {
        val first = samples.first()
        val n = samples.size.toDouble()
        var sumX = 0.0
        var sumY = 0.0
        var sumXY = 0.0
        var sumXX = 0.0
        for (s in samples) {
            val x = (s.timestampMs - first.timestampMs) / 3_600_000.0
            val y = s.fraction.toDouble()
            sumX += x
            sumY += y
            sumXY += x * y
            sumXX += x * x
        }
        val denom = n * sumXX - sumX * sumX
        if (abs(denom) < 1e-9) return null
        return ((n * sumXY - sumX * sumY) / denom).toFloat()
    }

    companion object {
        const val BASELINE_DRAIN_RATE_PER_HOUR = 0.22f // ~4h30m for AirPods Pro Gen 1
        const val BASELINE_CHARGE_RATE_PER_HOUR = 1.50f // ~40m full charge
        const val MIN_DRAIN_RATE = 0.04f
        const val MAX_DRAIN_RATE = 0.80f
        const val MIN_CHARGE_RATE = 0.20f
        const val MAX_CHARGE_RATE = 4.00f
        const val MIN_SAMPLES = 3
        const val MIN_SPAN_MS = 10 * 60_000L
        const val MAX_WINDOW_MS = 60 * 60_000L
        const val MAX_SAMPLES = 30
        const val MIN_DUPLICATE_GAP_MS = 30_000L
        const val MAX_MINUTES = 900
        const val LEARN_ALPHA = 0.25f
        const val MINUTES_ALPHA_DOWN = 0.35f
        const val MINUTES_ALPHA_UP = 0.20f

        fun formatVietnameseDuration(minutes: Int): String {
            val safe = minutes.coerceAtLeast(1)
            val hours = safe / 60
            val mins = safe % 60
            return when {
                hours > 0 && mins > 0 -> "~${hours}g ${mins}p"
                hours > 0 -> "~${hours}g"
                else -> "~${mins}p"
            }
        }
    }
}
