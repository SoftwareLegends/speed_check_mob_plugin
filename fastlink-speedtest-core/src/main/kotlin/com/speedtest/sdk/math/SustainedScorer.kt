package com.speedtest.sdk.math

import com.speedtest.sdk.model.SpeedSample
import kotlin.math.min

/**
 * Computes the sustained speed score.
 *
 * The sustained speed is the highest speed S such that the connection spent at least
 * [MIN_SUSTAINED_MS] of cumulative time at a speed >= S. There are no fixed-width buckets,
 * so the result is equally accurate at 0.7 Mbps and at 900 Mbps.
 */
object SustainedScorer {

    private const val MIN_SUSTAINED_MS = 3000L

    /**
     * Compute the final sustained speed.
     *
     * @param samples Speed samples with timestamps
     * @param peakMbps Observed peak speed for clamping
     * @return Final speed in Mbps
     */
    fun score(samples: List<SpeedSample>, peakMbps: Double): Double {
        if (samples.isEmpty()) return 0.0
        if (samples.size == 1) return min(samples[0].speedMbps, peakMbps)

        // Each sample holds its speed until the next sample: (speed, time spent at that speed).
        val intervals = (0 until samples.size - 1).mapNotNull { i ->
            val dt = samples[i + 1].timestampMs - samples[i].timestampMs
            val speed = samples[i].speedMbps
            if (dt > 0 && speed >= 0.0) speed to dt else null
        }

        // Walk from the fastest interval down, accumulating time. The speed at which the
        // accumulated time first reaches MIN_SUSTAINED_MS was held (or beaten) for >= 3 s.
        var timeAtOrAbove = 0L
        var sustainedMbps: Double? = null
        for ((speed, dt) in intervals.sortedByDescending { it.first }) {
            timeAtOrAbove += dt
            if (timeAtOrAbove >= MIN_SUSTAINED_MS) {
                sustainedMbps = speed
                break
            }
        }

        // Fallback chain when the scoring window is shorter than 3 s: peak -> trimmed mean.
        return when {
            sustainedMbps != null -> min(sustainedMbps, peakMbps)
            peakMbps > 0.0 -> peakMbps
            else -> trimmedMean(samples.map { it.speedMbps })
        }
    }

    private fun trimmedMean(values: List<Double>, trimPercent: Double = 0.1): Double {
        if (values.isEmpty()) return 0.0
        if (values.size == 1) return values[0]

        val sorted = values.sorted()
        val trimCount = (sorted.size * trimPercent).toInt()
        val trimmed = sorted.subList(trimCount, sorted.size - trimCount)

        return if (trimmed.isEmpty()) sorted.average() else trimmed.average()
    }
}
