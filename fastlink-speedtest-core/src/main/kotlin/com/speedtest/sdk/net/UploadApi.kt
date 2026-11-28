package com.speedtest.sdk.net

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * API for uploading test payloads to the server.
 */
class UploadApi(
    private val client: OkHttpClient,
    private val baseUrl: String,
) {
    private val octetStream = "application/octet-stream".toMediaType()

    /**
     * Upload a payload with progress tracking.
     *
     * @param body The [CountingRequestBody] wrapping the payload
     * @return The response code (always 2xx)
     * @throws HttpStatusException on a non-2xx response; [com.speedtest.sdk.SpeedTestException]
     *   with reason AUTH_FAILED on 401/403
     */
    suspend fun upload(body: CountingRequestBody): Int {
        val request = Request.Builder()
            .url("$baseUrl/upload")
            .header("X-Speedcheck-Light", "1")
            .header("Cache-Control", "no-store")
            .header("Content-Type", "application/octet-stream")
            .post(body)
            .build()

        // Cancellable: cancelling the worker coroutine aborts the in-flight upload (FAS-322).
        client.newCall(request).await().use { response ->
            if (!response.isSuccessful) throw httpFailure("POST /upload", response.code)
            return response.code
        }
    }
}
