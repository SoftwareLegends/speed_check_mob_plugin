package com.speedtest.sdk

import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Protocol
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import com.speedtest.sdk.util.PrintlnLogSink
import com.speedtest.sdk.util.SdkLogger
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class SpeedTestReportIntervalTest {

    private lateinit var server: MockWebServer

    @Before
    fun setup() {
        SdkLogger.sink = PrintlnLogSink
        server = MockWebServer().apply {
            protocols = listOf(Protocol.H2_PRIOR_KNOWLEDGE)
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    return MockResponse()
                        .setResponseCode(206)
                        .setHeader("Content-Range", "bytes 0-65535/1048576")
                        .setBody(Buffer().write(ByteArray(65_536)))
                        .throttleBody(1_024, 100, TimeUnit.MILLISECONDS)
                }
            }
            start()
        }
    }

    @After
    fun teardown() {
        server.shutdown()
    }

    @Test
    fun `download emits approximately six reports in three seconds at 500 millisecond interval`() = runBlocking {
        val client = SpeedTestClient(
            SpeedTestConfig(
                baseUrl = server.url("/").toString().removeSuffix("/"),
                downloadTimeoutMs = 3_000,
                reportIntervalMs = 500,
                // The mock server speaks h2c only; the SDK default is HTTP/1.1 since FAS-321.
                protocol = SpeedTestProtocol.H2_PRIOR_KNOWLEDGE,
            )
        )
        val reports = mutableListOf<SpeedTestState.Downloading>()
        val collector: Job = launch {
            client.state.filterIsInstance<SpeedTestState.Downloading>().collect { reports += it }
        }

        try {
            client.runDownloadOnly(probeMbps = 0.1)
        } finally {
            collector.cancel()
        }

        assertTrue("Expected 5-7 download reports, got ${reports.size}", reports.size in 5..7)
    }
}
