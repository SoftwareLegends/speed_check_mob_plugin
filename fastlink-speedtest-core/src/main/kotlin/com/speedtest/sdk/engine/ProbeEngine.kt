package com.speedtest.sdk.engine

import com.speedtest.sdk.SpeedTestException
import com.speedtest.sdk.net.DownloadApi
import com.speedtest.sdk.util.ClientLogger
import com.speedtest.sdk.util.SdkLogger
import com.speedtest.sdk.SpeedTestLogLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Runs 1-2 probe downloads to estimate connection speed for tier selection.
 *
 * Algorithm:
 * 1. Micro probe: 256 KB from test-1MB.bin
 * 2. If >= 10 Mbps, second probe: 4 MB from test-5MB.bin
 */
internal class ProbeEngine(
    private val downloadApi: DownloadApi,
    private val logger: ClientLogger = SdkLogger.forConfig(SpeedTestLogLevel.NONE, null),
) {

    suspend fun run(): Double = withContext(Dispatchers.IO) {
        // Micro probe: 256 KB
        logger.d(TAG, "Micro probe: 256 KB from test-1MB.bin")
        val microMbps = probeRange("test-1MB.bin", 0, 262143)
        logger.d(TAG, "Micro probe result: $microMbps Mbps")

        if (microMbps >= 10.0) {
            // Second probe: 4 MB
            logger.d(TAG, "Speed >= 10 Mbps, running second probe: 4 MB from test-5MB.bin")
            val fullMbps = probeRange("test-5MB.bin", 0, 4194303)
            logger.d(TAG, "Second probe result: $fullMbps Mbps")
            fullMbps
        } else {
            logger.d(TAG, "Speed < 10 Mbps, skipping second probe")
            microMbps
        }
    }

    private fun probeRange(fileName: String, start: Long, end: Long): Double {
        val expectedBytes = end - start + 1
        val startTime = System.nanoTime()

        downloadApi.downloadRange(fileName, start, end).use { rangeResponse ->
            val buffer = ByteArray(8192)
            var totalRead = 0L
            while (true) {
                val bytesRead = rangeResponse.stream.read(buffer)
                if (bytesRead == -1) break
                totalRead += bytesRead
            }
            val elapsedMs = (System.nanoTime() - startTime) / 1_000_000.0
            if (totalRead == 0L) {
                throw SpeedTestException(
                    SpeedTestException.Reason.NO_DATA_TRANSFERRED,
                    "Probe of $fileName transferred no data",
                )
            }
            if (elapsedMs <= 0) return 0.0
            return (totalRead * 8.0) / (elapsedMs * 1000.0)
        }
    }

    companion object {
        private const val TAG = "ProbeEngine"
    }
}
