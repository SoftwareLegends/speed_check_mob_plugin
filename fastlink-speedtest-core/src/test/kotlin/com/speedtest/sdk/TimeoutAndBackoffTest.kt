package com.speedtest.sdk

import com.speedtest.sdk.engine.DownloadWorker
import com.speedtest.sdk.engine.PingEngine
import com.speedtest.sdk.engine.UploadWorker
import com.speedtest.sdk.math.SpeedSampler
import com.speedtest.sdk.model.TierSelector
import com.speedtest.sdk.net.DownloadApi
import com.speedtest.sdk.net.HealthApi
import com.speedtest.sdk.net.SpeedTestApiClient
import com.speedtest.sdk.net.UploadApi
import com.speedtest.sdk.util.PrintlnLogSink
import com.speedtest.sdk.util.PayloadCache
import com.speedtest.sdk.util.SdkLogger
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class TimeoutAndBackoffTest {

    private lateinit var server: MockWebServer
    private val requests = AtomicInteger(0)

    @Before
    fun setup() {
        SdkLogger.sink = PrintlnLogSink
        server = MockWebServer()
        server.start()
    }

    @After
    fun teardown() {
        server.shutdown()
    }

    private fun baseUrl() = server.url("/").toString().removeSuffix("/")

    private fun serve(delayMs: Long = 0, code: Int = 200) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.incrementAndGet()
                return MockResponse().setResponseCode(code).setBody("OK")
                    .setBodyDelay(delayMs, TimeUnit.MILLISECONDS)
                    .setHeadersDelay(delayMs, TimeUnit.MILLISECONDS)
            }
        }
    }

    @Test
    fun `runFullTest ends at overallTimeoutMs with timeout error state`() = runBlocking {
        serve(delayMs = 5_000)
        // Phase budgets must add up to <= overallTimeoutMs (config validation, FAS-337); each request
        // takes 5 s, so the phases overrun and the overall timeout must stop the run at 3 s.
        val client = SpeedTestClient(
            SpeedTestConfig(
                baseUrl = baseUrl(),
                pingTimeoutMs = 1_000,
                downloadTimeoutMs = 1_000,
                uploadTimeoutMs = 1_000,
                overallTimeoutMs = 3_000,
            )
        )
        val start = System.currentTimeMillis()
        try {
            client.runFullTest()
            fail("expected timeout")
        } catch (e: SpeedTestTimeoutException) {
            assertEquals(3_000, e.timeoutMs)
        }
        val elapsed = System.currentTimeMillis() - start
        assertTrue("took $elapsed ms", elapsed < 3_500)
        val state = client.state.value
        assertTrue("state=$state", state is SpeedTestState.Error && state.phase == "timeout")
    }

    @Test
    fun `ping phase including warmup ends within budget`() = runBlocking {
        serve(delayMs = 1_000)
        val api = HealthApi(SpeedTestApiClient.create(SpeedTestConfig(baseUrl = baseUrl())), baseUrl())
        val start = System.currentTimeMillis()
        // Since FAS-319 a ping phase without any sample reports an error instead of empty stats;
        // this test only checks that the phase (warmup included) stays inside its budget.
        try {
            PingEngine(api, SdkLogger.forConfig(SpeedTestLogLevel.NONE, null), maxMs = 2_000).run()
        } catch (_: SpeedTestException) {
        }
        val elapsed = System.currentTimeMillis() - start
        assertTrue("took $elapsed ms", elapsed < 2_500)
    }

    @Test
    fun `ping budget holds when a single warmup request is slower than the budget`() = runBlocking {
        serve(delayMs = 3_000)
        val api = HealthApi(SpeedTestApiClient.create(SpeedTestConfig(baseUrl = baseUrl())), baseUrl())
        val start = System.currentTimeMillis()
        // Since FAS-319 a ping phase without any sample reports an error instead of empty stats;
        // this test only checks that the phase (warmup included) stays inside its budget.
        try {
            PingEngine(api, SdkLogger.forConfig(SpeedTestLogLevel.NONE, null), maxMs = 2_000).run()
        } catch (_: SpeedTestException) {
        }
        val elapsed = System.currentTimeMillis() - start
        assertTrue("took $elapsed ms", elapsed < 2_500)
    }

    @Test
    fun `download worker with unknown files makes no requests and errors`() = runBlocking {
        serve()
        val api = DownloadApi(SpeedTestApiClient.create(SpeedTestConfig(baseUrl = baseUrl())), baseUrl())
        val tier = TierSelector.pickTier(10.0)
        val worker = DownloadWorker(api, tier, SpeedSampler(), AtomicInteger(0), mapOf("other.bin" to 1024L))
        var failed = false
        withTimeoutOrNull(1_000) {
            try { worker.run() } catch (e: IllegalStateException) { failed = true }
        }
        assertTrue("worker should fail fast", failed)
        assertEquals(0, requests.get())
    }

    @Test
    fun `download worker backs off on server errors`() = runBlocking {
        serve(code = 500)
        val api = DownloadApi(SpeedTestApiClient.create(SpeedTestConfig(baseUrl = baseUrl())), baseUrl())
        val tier = TierSelector.pickTier(10.0)
        val sizes = tier.files.associateWith { 10_000_000L }
        withTimeoutOrNull(1_000) { DownloadWorker(api, tier, SpeedSampler(), AtomicInteger(0), sizes).run() }
        assertTrue("requests=${requests.get()}", requests.get() in 1..19)
    }

    @Test
    fun `upload worker backs off on server errors`() = runBlocking {
        serve(code = 500)
        val api = UploadApi(SpeedTestApiClient.create(SpeedTestConfig(baseUrl = baseUrl())), baseUrl())
        val tier = TierSelector.pickTier(10.0)
        withTimeoutOrNull(1_000) {
            UploadWorker(
                api,
                tier,
                SpeedSampler(),
                PayloadCache(),
                SdkLogger.forConfig(SpeedTestLogLevel.NONE, null),
            ).run()
        }
        assertTrue("requests=${requests.get()}", requests.get() in 1..8)
    }
}
