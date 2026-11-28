package com.speedtest.sdk

import kotlinx.coroutines.runBlocking
import com.speedtest.sdk.net.CountingRequestBody
import com.speedtest.sdk.net.SpeedTestApiClient
import com.speedtest.sdk.net.UploadApi
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ConfigurableLoggingTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer().apply {
            // The uploader adapts to multi-megabyte payloads; these tests only need request metadata.
            bodyLimit = 0
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when {
                    request.path == "/health" -> MockResponse().setResponseCode(200).setBody("OK")
                    request.path == "/api/files" -> MockResponse().setResponseCode(200)
                        .setBody("{\"files\":[{\"name\":\"test-1MB.bin\",\"size\":1048576}]}")
                    request.path!!.startsWith("/download/") -> MockResponse().setResponseCode(206)
                        .setHeader("Content-Range", "bytes 0-0/1048576")
                        .setBody(Buffer().writeByte(1))
                    request.path == "/upload" -> MockResponse().setResponseCode(204)
                    else -> MockResponse().setResponseCode(404)
                }
            }
            start()
        }
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun `default full test sends no debug lines to injected logger`() = runBlocking {
        val lines = mutableListOf<String>()

        runCatching {
            SpeedTestClient(testConfig(logger = { _, _, message, _ -> lines += message })).runFullTest()
        }

        assertEquals(emptyList<String>(), lines)
    }

    @Test
    fun `debug full test sends phase boundaries without per-sample or per-chunk lines`() = runBlocking {
        val lines = mutableListOf<String>()

        SpeedTestClient(testConfig(logLevel = SpeedTestLogLevel.DEBUG, logger = { _, _, message, _ -> lines += message })).runFullTest()

        assertTrue(lines.any { it.contains("=== Phase: PING ===") })
        assertTrue("logger lines: $lines", lines.any { it.contains("=== TEST COMPLETE ===") })
        assertTrue(lines.none { it.contains("Ping sample #") || it.contains("Download chunk failed") })
    }

    @Test
    fun `full test fixture retains no upload bodies`() = runBlocking {
        val apiClient = SpeedTestApiClient.create(testConfig(logger = { _, _, _, _ -> }))
        val uploadApi = UploadApi(apiClient, server.url("/").toString().removeSuffix("/"))

        uploadApi.upload(CountingRequestBody(ByteArray(1_024)) {})

        assertEquals(0L, server.takeRequest().body.size)
    }

    private fun testConfig(
        logLevel: SpeedTestLogLevel = SpeedTestLogLevel.NONE,
        logger: SpeedTestLogger,
    ) = SpeedTestConfig(
        baseUrl = server.url("/").toString().removeSuffix("/"),
        // The client now applies phase HTTP deadlines strictly; leave scheduler headroom for this
        // full-run logging fixture instead of conflating a deadline race with logging behavior.
        pingTimeoutMs = 3_000,
        downloadTimeoutMs = 3_000,
        uploadTimeoutMs = 3_000,
        overallTimeoutMs = 12_000,
        reportIntervalMs = 250,
        logLevel = logLevel,
        logger = logger,
    )
}
