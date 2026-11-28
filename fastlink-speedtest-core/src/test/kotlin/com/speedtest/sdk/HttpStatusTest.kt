package com.speedtest.sdk

import com.speedtest.sdk.engine.PingEngine
import com.speedtest.sdk.engine.UploadEngine
import com.speedtest.sdk.engine.UploadWorker
import com.speedtest.sdk.math.SpeedSampler
import com.speedtest.sdk.util.PayloadCache
import com.speedtest.sdk.model.Tier
import com.speedtest.sdk.net.CountingRequestBody
import com.speedtest.sdk.net.FilesApi
import com.speedtest.sdk.net.HealthApi
import com.speedtest.sdk.net.SpeedTestApiClient
import com.speedtest.sdk.net.UploadApi
import com.speedtest.sdk.util.LogSink
import com.speedtest.sdk.util.PrintlnLogSink
import com.speedtest.sdk.util.SdkLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.Collections

/** FAS-320: only successful (2xx) responses count toward results. */
class HttpStatusTest {

    private lateinit var server: MockWebServer
    private val logs: MutableList<String> = Collections.synchronizedList(mutableListOf())

    @Before
    fun setup() {
        SdkLogger.sink = object : LogSink {
            override fun log(priority: Int, tag: String, message: String, throwable: Throwable?) {
                logs += message
                PrintlnLogSink.log(priority, tag, message, throwable)
            }
        }
        server = MockWebServer()
    }

    @After
    fun teardown() {
        server.shutdown()
        SdkLogger.sink = PrintlnLogSink
    }

    private fun respondAll(code: Int) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setResponseCode(code)
        }
        server.start()
    }

    private fun baseUrl() = server.url("/").toString().removeSuffix("/")
    private fun httpClient() = SpeedTestApiClient.create(SpeedTestConfig(baseUrl = baseUrl()))
    private val tier: Tier get() = Tier.TABLE.first()

    @Test
    fun `upload returning 500 counts no bytes and fails the phase`() {
        respondAll(500)
        val e = try {
            runBlocking { UploadEngine(UploadApi(httpClient(), baseUrl()), tier, payloadCache = PayloadCache(), maxMs = 2_000).run() }
            fail("expected SpeedTestException"); return
        } catch (e: SpeedTestException) {
            e
        }
        assertEquals(SpeedTestException.Reason.NO_DATA_TRANSFERRED, e.reason)
        assertTrue("message should name the status: ${e.message}", e.message!!.contains("500"))
    }

    @Test
    fun `failed upload requests subtract their bytes from the sampler`() = runBlocking {
        respondAll(500)
        val sampler = SpeedSampler().apply { start() }
        val job = launch(Dispatchers.IO) {
            UploadWorker(
                UploadApi(httpClient(), baseUrl()),
                tier,
                sampler,
                PayloadCache(),
                SdkLogger.forConfig(SpeedTestLogLevel.NONE, null),
            ).run()
        }
        delay(1_000)
        job.cancel()
        job.join()
        assertTrue("requests were made", server.requestCount > 1)
        // At most one in-flight payload (cancelled before its response) may remain counted.
        assertTrue("totalBytes=${sampler.totalBytes.get()}", sampler.totalBytes.get() <= tier.ulMaxPayload)
        assertTrue("totalBytes=${sampler.totalBytes.get()} must not grow with every 500", sampler.totalBytes.get() < server.requestCount.toLong() * tier.ulChunk)
    }

    @Test
    fun `upload returning 401 fails fast with an authentication error`() {
        respondAll(401)
        val start = System.currentTimeMillis()
        val e = try {
            runBlocking { UploadEngine(UploadApi(httpClient(), baseUrl()), tier, payloadCache = PayloadCache(), maxMs = 10_000).run() }
            fail("expected SpeedTestException"); return
        } catch (e: SpeedTestException) {
            e
        }
        assertEquals(SpeedTestException.Reason.AUTH_FAILED, e.reason)
        assertTrue(e.message!!.contains("authentication", ignoreCase = true))
        assertTrue("should fail fast, took ${System.currentTimeMillis() - start} ms", System.currentTimeMillis() - start < 5_000)
    }

    @Test
    fun `health returning 401 records no samples and reports authentication`() {
        respondAll(401)
        val samples = mutableListOf<Int>()
        val e = try {
            runBlocking {
                PingEngine(
                    HealthApi(httpClient(), baseUrl()),
                    logger = SdkLogger.forConfig(SpeedTestLogLevel.NONE, null),
                    maxMs = 1_000,
                    onSample = { s, _ -> samples += s },
                ).run()
            }
            fail("expected SpeedTestException"); return
        } catch (e: SpeedTestException) {
            e
        }
        assertTrue("no RTT samples expected, got $samples", samples.isEmpty())
        assertEquals(SpeedTestException.Reason.AUTH_FAILED, e.reason)
        assertTrue(e.message!!.contains("authentication", ignoreCase = true))
    }

    @Test
    fun `files returning 404 throws so the caller falls back to known sizes`() {
        server.enqueue(MockResponse().setResponseCode(404).setBody("{\"files\":[]}"))
        server.start()
        try {
            FilesApi(httpClient(), baseUrl()).getFiles()
            fail("expected an exception for 404")
        } catch (e: Exception) {
            assertTrue(e.message!!.contains("404"))
        }
    }

    @Test
    fun `full test with files 404 logs a fallback warning`() {
        // /api/files 404, everything else 401 so the run ends quickly after the file list step.
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) =
                if (request.path.orEmpty().startsWith("/api/files")) MockResponse().setResponseCode(404)
                else MockResponse().setResponseCode(401)
        }
        server.start()
        val client = SpeedTestClient(
            SpeedTestConfig(
                baseUrl = baseUrl(),
                pingTimeoutMs = 700,
                logLevel = SpeedTestLogLevel.DEBUG,
                logger = { _, _, message, _ -> logs += message },
            )
        )
        try {
            runBlocking { client.runFullTest() }
        } catch (_: SpeedTestException) {
        }
        assertTrue("logs: $logs", logs.any { it.contains("fallback sizes") && it.contains("404") })
    }

    @Test
    fun `body written twice is counted once`() {
        val data = ByteArray(20_000)
        var counted = 0L
        val body = CountingRequestBody(data) { counted += it }
        body.writeTo(Buffer())
        body.writeTo(Buffer()) // e.g. OkHttp retry
        assertEquals(data.size.toLong(), counted)
        assertEquals(data.size.toLong(), body.countedBytes)
    }
}
