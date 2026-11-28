package com.speedtest.sdk.net

import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okio.BufferedSink

/**
 * OkHttp [RequestBody] wrapper that tracks bytes written progressively.
 *
 * @param data The raw byte payload to upload
 * @param contentType The media type of the payload
 * @param onProgress Called with each chunk of new bytes written (each byte is reported once,
 *   even if OkHttp writes the body again on a retry)
 */
class CountingRequestBody(
    private val data: ByteArray,
    private val contentType: MediaType? = "application/octet-stream".toMediaType(),
    private val onProgress: (bytesWritten: Long) -> Unit,
) : RequestBody() {

    /** Bytes reported through [onProgress] so far. */
    @Volatile
    var countedBytes: Long = 0L
        private set

    override fun contentType(): MediaType? = contentType

    override fun contentLength(): Long = data.size.toLong()

    override fun writeTo(sink: BufferedSink) {
        var offset = 0
        val bufferSize = 8192
        while (offset < data.size) {
            val toWrite = minOf(bufferSize, data.size - offset)
            sink.write(data, offset, toWrite)
            offset += toWrite
            // Only bytes past the high-water mark are new: a re-write (OkHttp retry) is not counted twice.
            val newBytes = (offset - countedBytes).coerceAtLeast(0L)
            if (newBytes > 0) {
                countedBytes = offset.toLong()
                onProgress(newBytes)
            }
        }
    }
}
