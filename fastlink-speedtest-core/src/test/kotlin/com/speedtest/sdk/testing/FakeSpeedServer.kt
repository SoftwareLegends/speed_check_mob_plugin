package com.speedtest.sdk.testing

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Test-only fake of the speed-test server contract:
 * `HEAD|GET /health`, `GET /api/files`, `GET /download/<file>` (Range -> 206 + Content-Range) and `POST /upload`.
 *
 * Downloads can be throttled to an AGGREGATE rate across all connections ([downloadBytesPerSecond]): every range
 * request reserves a slot on a shared timeline and waits for it before the body is returned.
 * When [requiredAuth] is set, a request without that exact `Authorization` header gets 401.
 */
class FakeSpeedServer(
    private val downloadBytesPerSecond: Long? = null,
    private val requiredAuth: String? = null,
    private val fileSize: Long = 1_073_741_824L,
) {
    val requests = CopyOnWriteArrayList<RecordedRequest>()
    val server = MockWebServer()

    private val lock = Any()
    private var nextFreeNanos = System.nanoTime()

    val baseUrl: String get() = server.url("/").toString().removeSuffix("/")

    fun start(): FakeSpeedServer {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                if (requiredAuth != null && request.getHeader("Authorization") != requiredAuth) {
                    return MockResponse().setResponseCode(401)
                }
                val path = request.path.orEmpty().substringBefore('?')
                return when {
                    path == "/health" -> MockResponse().setResponseCode(200).setBody("ok")
                    path == "/api/files" -> MockResponse().setResponseCode(200)
                        .setHeader("Content-Type", "application/json")
                        .setBody(filesJson())
                    path.startsWith("/download/") -> download(request)
                    path == "/upload" && request.method == "POST" -> MockResponse().setResponseCode(200).setBody("ok")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        return this
    }

    fun shutdown() = server.shutdown()

    private fun filesJson(): String {
        val names = listOf(
            "test-1MB.bin", "test-5MB.bin", "test-10MB.bin", "test-25MB.bin", "test-50MB.bin", "test-100MB.bin",
            "test-200MB.bin", "test-300MB.bin", "test-500MB.bin", "test-1024MB.bin",
        )
        return names.joinToString(prefix = "{\"files\":[", postfix = "]}") {
            "{\"name\":\"$it\",\"size\":$fileSize,\"label\":\"$it\"}"
        }
    }

    private fun download(request: RecordedRequest): MockResponse {
        val range = Regex("bytes=(\\d+)-(\\d+)").matchEntire(request.getHeader("Range").orEmpty())
            ?: return MockResponse().setResponseCode(416)
        val start = range.groupValues[1].toLong()
        // Like real servers, answer with at most MAX_RANGE_BYTES (Content-Range reports what is sent); keeps test heap small.
        val end = minOf(range.groupValues[2].toLong(), fileSize - 1, start + MAX_RANGE_BYTES - 1)
        val length = (end - start + 1).toInt()
        if (downloadBytesPerSecond != null) waitForSlot(length)
        return MockResponse()
            .setResponseCode(206)
            .setHeader("Content-Range", "bytes $start-$end/$fileSize")
            .setBody(Buffer().write(ByteArray(length)))
    }

    private fun waitForSlot(bytes: Int) {
        val rate = downloadBytesPerSecond!!
        val readyAt = synchronized(lock) {
            val begin = maxOf(System.nanoTime(), nextFreeNanos)
            nextFreeNanos = begin + bytes * 1_000_000_000L / rate
            nextFreeNanos
        }
        val waitMs = (readyAt - System.nanoTime()) / 1_000_000
        if (waitMs > 0) Thread.sleep(waitMs)
    }

    private companion object {
        const val MAX_RANGE_BYTES = 512L * 1024
    }
}
