package com.speedtest.sdk

import com.speedtest.sdk.math.SpeedSampler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedSamplerTest {

    /** Feeds [bytes] then samples after [intervalMs]. */
    private fun SpeedSampler.step(bytes: Long, intervalMs: Long = 50): Double {
        totalBytes.addAndGet(bytes)
        Thread.sleep(intervalMs)
        return sample()
    }

    @Test
    fun `peak tracks the highest smoothed speed and not later drops`() {
        val sampler = SpeedSampler().also { it.start() }
        repeat(4) { sampler.step(250_000) } // ~40 Mbps
        val peak = sampler.peakMbps
        assertTrue("peak=$peak", peak > 0.0)
        repeat(3) { sampler.step(0) }
        assertEquals(peak, sampler.peakMbps, 0.0)
    }

    @Test
    fun `steady throughput becomes stable and a stall resets stability`() {
        val sampler = SpeedSampler().also { it.start() }
        assertFalse("nothing transferred is not stable", sampler.isStable(holdMs = 0))
        repeat(8) { sampler.step(250_000) }
        Thread.sleep(150)
        assertTrue(sampler.isStable(holdMs = 100))
        repeat(2) { sampler.step(0) } // EWMA falls below 95% of peak
        assertFalse(sampler.isStable(holdMs = 100))
    }

    @Test
    fun `scoring samples exclude the warmup window`() {
        val sampler = SpeedSampler()
        val startTime = System.currentTimeMillis()
        sampler.start()
        repeat(3) { sampler.step(100_000, intervalMs = 60) }
        val all = sampler.getSamples()
        assertEquals(3, all.size)

        val warmupMs = all[1].timestampMs - startTime // first two samples fall inside warmup (second is at boundary)
        val scoring = sampler.getScoringsamples(startTime, warmupMs)
        assertEquals(listOf(all[1], all[2]), scoring)
        assertTrue(sampler.getScoringsamples(startTime, 0).size == 3)
        assertTrue(sampler.getScoringsamples(startTime, 60_000).isEmpty())
    }
}
