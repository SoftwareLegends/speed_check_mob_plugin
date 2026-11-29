package com.speedtest.sdk

import kotlinx.coroutines.CancellationException
import org.junit.Test
import org.junit.Assert.assertEquals

/**
 * Compile-checks the code samples in USAGE.md. If a public API used there changes, this file stops compiling.
 * The functions are never executed against a server.
 */
class UsageSamplesTest {

    @Suppress("unused")
    private suspend fun headlessSample() {
        val client = SpeedTestClient(
            SpeedTestConfig(
                baseUrl = "https://speed.example.com",
                username = "user",
                password = "pass",
                downloadTimeoutMs = 30_000,
                uploadTimeoutMs = 30_000,
                reportIntervalMs = 500,
                protocol = SpeedTestProtocol.HTTP_1_1,
                logLevel = SpeedTestLogLevel.DEBUG,
                logger = SpeedTestLogger { priority, tag, message, _ -> println("$priority $tag $message") },
            ),
        )
        val state: SpeedTestState = client.state.value
        if (state is SpeedTestState.Error) println("${state.phase} ${state.throwable}")
        val ping = client.runPingOnly()
        val download = client.runDownloadOnly()
        val upload = client.runUploadOnly(probeMbps = 50.0)
        println("${ping.avg} ${download.finalMbps} ${upload.finalMbps}")
        client.cancel()
    }

    @Suppress("unused")
    private suspend fun errorsSample(client: SpeedTestClient) {
        try {
            val result = client.runFullTest()
            println("${result.ping.avg} ${result.download.finalMbps} ${result.upload.finalMbps}")
        } catch (e: SpeedTestTimeoutException) {
            println(e.timeoutMs)
        } catch (e: SpeedTestException) {
            when (e.reason) {
                SpeedTestException.Reason.AUTH_FAILED -> {}
                SpeedTestException.Reason.NO_PING_SAMPLES,
                SpeedTestException.Reason.NO_DATA_TRANSFERRED -> {}
            }
        } catch (e: CancellationException) {
            throw e
        }
    }

    @Test
    fun documentedDefaultsHold() {
        val c = SpeedTestConfig(baseUrl = "https://speed.example.com")
        assertEquals(SpeedTestProtocol.HTTP_1_1, c.protocol)
        assertEquals(SpeedTestLogLevel.NONE, c.logLevel)
        assertEquals(200L, c.reportIntervalMs)
        assertEquals(120_000L, c.overallTimeoutMs)
    }
}
