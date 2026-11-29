package com.speedtest.sdk.engine

import com.speedtest.sdk.SpeedTestException
import com.speedtest.sdk.SpeedTestState
import com.speedtest.sdk.math.SpeedSampler
import com.speedtest.sdk.math.SustainedScorer
import com.speedtest.sdk.model.PhaseResult
import com.speedtest.sdk.model.Tier
import com.speedtest.sdk.net.DownloadApi
import com.speedtest.sdk.net.FilesApi
import com.speedtest.sdk.util.ClientLogger
import com.speedtest.sdk.util.SdkLogger
import com.speedtest.sdk.SpeedTestLogLevel
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicInteger

/**
 * Multi-connection download engine with connection ramping and stability detection.
 */
internal class DownloadEngine(
    private val downloadApi: DownloadApi,
    private val tier: Tier,
    private val fileSizes: Map<String, Long>,
    private val logger: ClientLogger = SdkLogger.forConfig(SpeedTestLogLevel.NONE, null),
    private val maxMs: Long = 30_000,
    private val reportIntervalMs: Long = 200,
    private val onState: ((SpeedTestState.Downloading) -> Unit)? = null,
) {

    suspend fun run(): PhaseResult = coroutineScope {
        logger.d(TAG, "Starting download — conn=${tier.conn}, maxConn=${tier.maxConn}, chunk=${tier.dlChunk / 1024}KB, maxMs=$maxMs")
        val sampler = SpeedSampler()
        val fileIndex = AtomicInteger(0)
        val workers = mutableListOf<Job>()

        sampler.start()
        val startTime = System.currentTimeMillis()
        var lastRampTime = startTime
        var activeConns = tier.conn

        // Launch initial workers
        logger.d(TAG, "Launching $activeConns initial download workers")
        repeat(tier.conn) {
            workers += launch(Dispatchers.IO) {
                DownloadWorker(downloadApi, tier, sampler, fileIndex, fileSizes).run()
            }
        }

        // Configurable sampling loop
        try {
            while (isActive) {
                delay(reportIntervalMs)
                val now = System.currentTimeMillis()
                val elapsed = now - startTime

                val currentMbps = sampler.sample()

                val progress = (elapsed.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f)

                onState?.invoke(
                    SpeedTestState.Downloading(
                        currentMbps = currentMbps,
                        peakMbps = sampler.peakMbps,
                        elapsedMs = elapsed,
                        connections = activeConns,
                        progress = progress,
                    )
                )

                // Connection ramping
                if (now - lastRampTime >= tier.rampMs && activeConns < tier.maxConn) {
                    activeConns++
                    logger.d(TAG, "Ramping: launching worker #$activeConns at ${elapsed}ms")
                    workers += launch(Dispatchers.IO) {
                        DownloadWorker(downloadApi, tier, sampler, fileIndex, fileSizes).run()
                    }
                    lastRampTime = now
                }

                // Stop conditions
                if (elapsed >= maxMs) {
                    logger.d(TAG, "Hard-stop: maxMs=$maxMs reached")
                    break
                }
                if (elapsed >= tier.minRunMs && sampler.isStable(3000)) {
                    logger.d(TAG, "Early-stop: stability reached at ${elapsed}ms (minRunMs=${tier.minRunMs})")
                    // Emit a final 100% snapshot so the UI can show "complete"
                    onState?.invoke(
                        SpeedTestState.Downloading(
                            currentMbps = currentMbps,
                            peakMbps = sampler.peakMbps,
                            elapsedMs = elapsed,
                            connections = activeConns,
                            progress = 1f,
                        )
                    )
                    break
                }
            }
        } finally {
            workers.forEach { it.cancel() }
        }

        if (sampler.totalBytes.get() == 0L) {
            throw SpeedTestException(
                SpeedTestException.Reason.NO_DATA_TRANSFERRED,
                "No data transferred during download phase: every request failed",
            )
        }

        val elapsed = System.currentTimeMillis() - startTime
        val scoringSamples = sampler.getScoringsamples(startTime, tier.warmupMs)
        val allSamples = sampler.getSamples()

        val finalMbps = SustainedScorer.score(scoringSamples, sampler.peakMbps)
        logger.d(TAG, "Download scoring: ${scoringSamples.size} scoring samples (of ${allSamples.size} total), peak=${sampler.peakMbps} Mbps, sustained=$finalMbps Mbps")

        val trimmedMean = if (scoringSamples.isNotEmpty()) {
            val speeds = scoringSamples.map { it.speedMbps }.sorted()
            val trimCount = (speeds.size * 0.1).toInt()
            val trimmed = speeds.subList(trimCount, speeds.size - trimCount)
            if (trimmed.isEmpty()) speeds.average() else trimmed.average()
        } else 0.0

        PhaseResult(
            finalMbps = finalMbps,
            peakMbps = sampler.peakMbps,
            trimmedMeanMbps = trimmedMean,
            durationMs = elapsed,
        )
    }

    companion object {
        private const val TAG = "DLEngine"
    }
}
