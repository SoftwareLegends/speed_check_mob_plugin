package com.speedtest.sdk

import app.cash.turbine.test
import com.speedtest.sdk.net.CountingRequestBody
import com.speedtest.sdk.net.SpeedTestApiClient
import com.speedtest.sdk.net.UploadApi
import com.speedtest.sdk.util.PrintlnLogSink
import com.speedtest.sdk.util.SdkLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/** FAS-322: cancel(), concurrent runs and terminal state for single-phase runs. */
class ClientLifecycleTest {

    private lateinit var server: MockWebServer

    @Before
    fun setup() {
        SdkLogger.sink = PrintlnLogSink
        server = MockWebServer()
    }

    @After
    fun teardown() {
        server.shutdown()
    }

    private fun baseUrl() = server.url("/").toString().removeSuffix("/")

    /** Serves /health, /api/files and any Range request. Probe ranges are fast; others are slow if [slowDownloads]. */
    private fun startServer(slowDownloads: Boolean) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                if (path.startsWith("/download/")) {
                    val range = request.getHeader("Range") ?: "bytes=0-1023"
                    val (start, end) = range.removePrefix("bytes=").split("-").map { it.toLong() }
                    val size = (end - start + 1).coerceAtMost(4L * 1024 * 1024).toInt()
                    val isProbe = start == 0L && (end == 262_143L || end == 4_194_303L)
                    val resp = MockResponse().setResponseCode(206)
                        .setHeader("Content-Range", "bytes $start-${start + size - 1}/1073741824")
                        .setBody(Buffer().write(ByteArray(size)))
                    if (slowDownloads && !isProbe) resp.throttleBody(16 * 1024, 50, TimeUnit.MILLISECONDS)
                    return resp
                }
                if (path.startsWith("/api/files")) return MockResponse().setResponseCode(404)
                if (path.startsWith("/upload")) return MockResponse().setResponseCode(200)
                return MockResponse().setResponseCode(200).setBody("OK")
            }
        }
        server.start()
    }

    private fun client(downloadTimeoutMs: Long = 20_000) = SpeedTestClient(
        SpeedTestConfig(baseUrl = baseUrl(), pingTimeoutMs = 700, downloadTimeoutMs = downloadTimeoutMs, uploadTimeoutMs = 1_500)
    )

    @Test
    fun `cancel during a full test ends in Idle within 1 s and emits no Error`() = runBlocking {
        startServer(slowDownloads = true)
        val c = client()
        c.state.test {
            val run = launch(Dispatchers.IO) {
                try { c.runFullTest() } catch (_: CancellationException) { }
            }
            while (true) {
                val s = awaitItem()
                assertFalse("unexpected $s", s is SpeedTestState.Error)
                if (s is SpeedTestState.Downloading) break
            }
            c.cancel()
            withTimeout(1_000) { run.join() }
            val after = cancelAndConsumeRemainingEvents()
            assertTrue("Error emitted after cancel: $after", after.none { it.toString().contains("Error(") })
        }
        assertEquals(SpeedTestState.Idle, c.state.value)
    }

    @Test
    fun `second concurrent run fails fast and does not disturb the first`() = runBlocking {
        startServer(slowDownloads = true)
        val c = client()
        val first = launch(Dispatchers.IO) {
            try { c.runFullTest() } catch (_: CancellationException) { }
        }
        withTimeout(10_000) { while (c.state.value !is SpeedTestState.Downloading) delay(20) }

        val start = System.currentTimeMillis()
        val e = try {
            c.runFullTest()
            fail("expected IllegalStateException"); return@runBlocking
        } catch (e: IllegalStateException) {
            e
        }
        assertTrue(e.message!!.contains("already running"))
        assertTrue("should fail fast", System.currentTimeMillis() - start < 500)
        delay(300)
        assertTrue("first test disturbed: ${c.state.value}", c.state.value is SpeedTestState.Downloading)
        assertTrue(first.isActive)

        c.cancel()
        withTimeout(2_000) { first.join() }
    }

    @Test
    fun `runDownloadOnly ends in a terminal state`() = runBlocking {
        startServer(slowDownloads = false)
        val c = client(downloadTimeoutMs = 1_500)
        val result = c.runDownloadOnly(probeMbps = 5.0)
        assertTrue(result.finalMbps > 0)
        assertEquals(SpeedTestState.Idle, c.state.value)
    }

    @Test
    fun `cancelling an in-flight upload cancels the HTTP call within 1 s`() = runBlocking {
        // Server reads the request but never answers: a blocking execute() would wait for the 10 s timeout.
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        server.start()
        val http = SpeedTestApiClient.create(SpeedTestConfig(baseUrl = baseUrl(), requestTimeoutMs = 10_000))
        val api = UploadApi(http, baseUrl())
        val job = launch(Dispatchers.IO) {
            api.upload(CountingRequestBody(ByteArray(64 * 1024)) { })
        }
        withTimeout(5_000) { while (server.requestCount == 0) delay(10) }
        val start = System.currentTimeMillis()
        job.cancel()
        withTimeout(1_000) { job.join() }
        assertTrue(System.currentTimeMillis() - start < 1_000)
    }
}
