package com.speedtest.sdk.engine

import com.speedtest.sdk.math.SpeedSampler
import com.speedtest.sdk.model.Tier
import com.speedtest.sdk.SpeedTestException
import com.speedtest.sdk.net.CountingRequestBody
import com.speedtest.sdk.net.HttpStatusException
import com.speedtest.sdk.net.isAuthFailure
import com.speedtest.sdk.net.UploadApi
import com.speedtest.sdk.util.PayloadCache
import com.speedtest.sdk.util.SdkLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min

/**
 * A single upload connection that loops posting random payloads with adaptive sizing.
 */
class UploadWorker(
    private val uploadApi: UploadApi,
    private val tier: Tier,
    private val sampler: SpeedSampler,
    /** Called with the size of each upload the server accepted (2xx). */
    private val onConfirmed: (bytes: Long) -> Unit = {},
    /** Called with the error of each failed upload request. */
    private val onFailure: (Exception) -> Unit = {},
) {
    private val floorSize = max(65536L, min(tier.ulChunk, 262144L))
    private val hardMaxPayload = 8_388_608L // 8 MB

    suspend fun run() = withContext(Dispatchers.IO) {
        var payloadSize = tier.ulChunk
        val backoff = Backoff()

        while (coroutineContext.isActive) {
            var body: CountingRequestBody? = null
            try {
                val payload = PayloadCache.get(payloadSize.toInt())
                body = CountingRequestBody(payload) { bytesWritten ->
                    sampler.totalBytes.addAndGet(bytesWritten)
                }

                val startTime = System.currentTimeMillis()
                val code = uploadApi.upload(body)
                if (code !in 200..299) throw java.io.IOException("Upload failed with HTTP $code")
                onConfirmed(body.countedBytes)
                val duration = System.currentTimeMillis() - startTime
                backoff.onSuccess()

                // Adaptive sizing
                val prevSize = payloadSize
                payloadSize = when {
                    duration < 450 -> min(payloadSize * 2, min(tier.ulMaxPayload, hardMaxPayload))
                    duration > 3000 -> max(payloadSize / 2, floorSize)
                    else -> payloadSize
                }
                if (payloadSize != prevSize) {
                    SdkLogger.d(TAG, "Adaptive resize: ${prevSize / 1024}KB -> ${payloadSize / 1024}KB (duration=${duration}ms)")
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                // The server rejected this upload: its bytes do not count toward throughput.
                if (e is HttpStatusException || e is SpeedTestException) {
                    body?.let { sampler.totalBytes.addAndGet(-it.countedBytes) }
                }
                // Wrong credentials: every further request would fail too, so fail the phase now.
                if (e.isAuthFailure()) throw e
                if (!coroutineContext.isActive) break
                onFailure(e)
                val prevSize = payloadSize
                payloadSize = max(payloadSize / 2, floorSize)
                SdkLogger.w(TAG, "Upload failed, resize ${prevSize / 1024}KB -> ${payloadSize / 1024}KB: ${e.message}")
                backoff.wait()
            }
        }
    }

    companion object {
        private const val TAG = "ULWorker"
    }
}
