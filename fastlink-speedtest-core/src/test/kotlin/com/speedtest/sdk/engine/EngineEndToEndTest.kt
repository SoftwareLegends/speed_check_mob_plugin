package com.speedtest.sdk.engine

import com.speedtest.sdk.SpeedTestClient
import com.speedtest.sdk.SpeedTestConfig
import com.speedtest.sdk.SpeedTestState
import com.speedtest.sdk.testing.FakeSpeedServer
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Credentials
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** End-to-end pipeline tests (prewarm -> ping -> probe -> download -> upload) against [FakeSpeedServer]. */
class EngineEndToEndTest {

    private var fake: FakeSpeedServer? = null

    @After
    fun teardown() {
        fake?.shutdown()
    }

    private fun shortConfig(
        baseUrl: String,
        user: String? = null,
        pass: String? = null,
        pingMs: Long = 800,
        downloadMs: Long = 6_000,
        uploadMs: Long = 1_500,
    ) = SpeedTestConfig(
        baseUrl = baseUrl,
        username = user,
        password = pass,
        pingTimeoutMs = pingMs,
        downloadTimeoutMs = downloadMs,
        uploadTimeoutMs = uploadMs,
        requestTimeoutMs = 10_000,
        overallTimeoutMs = 30_000,
    )

    private fun runCollecting(client: SpeedTestClient) = runBlocking {
        val states = mutableListOf<SpeedTestState>()
        val collector = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            client.state.collect { synchronized(states) { states += it } }
        }
        try {
            val result = client.runFullTest()
            result to synchronized(states) { states.toList() }
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun `full test emits phases in order and a throttled 8 Mbps download is measured within 20 percent`() {
        val server = FakeSpeedServer(downloadBytesPerSecond = 1_000_000L).start().also { fake = it }

        val (result, states) = runCollecting(SpeedTestClient(shortConfig(server.baseUrl)))

        val order = states.filter { it !is SpeedTestState.Idle }
            .map { it::class.simpleName }
            .fold(mutableListOf<String?>()) { acc, name -> if (acc.lastOrNull() != name) acc += name; acc }
        assertEquals(
            listOf("Connecting", "MeasuringPing", "Probing", "Downloading", "Uploading", "Finished"),
            order,
        )
        println("E2E download finalMbps=${result.download.finalMbps} upload=${result.upload.finalMbps}")
        assertTrue("download finalMbps=${result.download.finalMbps}", result.download.finalMbps in 6.4..9.6)
        assertTrue("upload finalMbps=${result.upload.finalMbps}", result.upload.finalMbps > 0.0)
        assertTrue("ping samples", result.ping.samples.isNotEmpty())
        assertEquals(result, (states.last() as SpeedTestState.Finished).result)
    }

    @Test
    fun `basic auth header is sent on every request when credentials are configured`() {
        val expected = Credentials.basic("user", "secret")
        val server = FakeSpeedServer(requiredAuth = expected).start().also { fake = it }

        runCollecting(SpeedTestClient(shortConfig(server.baseUrl, "user", "secret", pingMs = 300, downloadMs = 1_500, uploadMs = 1_000)))

        val paths = server.requests.map { it.path.orEmpty().substringBefore('?') }
        assertTrue("health", paths.any { it == "/health" })
        assertTrue("files", paths.any { it == "/api/files" })
        assertTrue("download", paths.any { it.startsWith("/download/") })
        assertTrue("upload", paths.any { it == "/upload" })
        server.requests.forEach {
            assertEquals("Authorization on ${it.method} ${it.path}", expected, it.getHeader("Authorization"))
        }
    }
}
