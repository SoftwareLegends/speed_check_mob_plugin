package com.speedtest.sdk.net

import com.speedtest.sdk.util.SdkLogger
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * API for health check / ping endpoints.
 */
class HealthApi(
    private val client: OkHttpClient,
    private val baseUrl: String,
) {

    /**
     * Pre-warm the connection with a HEAD request.
     */
    fun headHealth() {
        SdkLogger.d(TAG, "HEAD /health")
        val request = Request.Builder()
            .url("$baseUrl/health")
            .head()
            .build()
        client.newCall(request).execute().use { response ->
            SdkLogger.d(TAG, "HEAD /health -> ${response.code}")
        }
    }

    /**
     * Send a GET /health request and return the RTT in milliseconds.
     * @throws HttpStatusException on a non-2xx response (not a valid sample);
     *   [com.speedtest.sdk.SpeedTestException] with reason AUTH_FAILED on 401/403.
     */
    fun pingHealth(): Int {
        val request = Request.Builder()
            .url("$baseUrl/health")
            .get()
            .build()

        val startNanos = System.nanoTime()
        client.newCall(request).execute().use { response ->
            response.body?.string() // consume body
            if (!response.isSuccessful) {
                throw httpFailure("GET /health", response.code)
            }
            val elapsedNanos = System.nanoTime() - startNanos
            return (elapsedNanos / 1_000_000).toInt()
        }
    }

    companion object {
        private const val TAG = "HealthApi"
    }
}
