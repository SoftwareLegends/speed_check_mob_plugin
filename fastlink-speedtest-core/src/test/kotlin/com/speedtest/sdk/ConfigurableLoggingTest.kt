package com.speedtest.sdk

import com.speedtest.sdk.util.SdkLogger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class ConfigurableLoggingTest {
    @After
    fun resetLogger() = SdkLogger.reset()

    @Test
    fun `default logging emits no debug lines and debug logging forwards phase boundaries`() {
        val defaultLines = mutableListOf<String>()
        SdkLogger.configure(SpeedTestConfig("https://speed.example.com").logLevel) { _, _, message, _ -> defaultLines += message }
        SdkLogger.d("Orchestrator", "=== Phase: PING ===")

        val debugLines = mutableListOf<String>()
        SdkLogger.configure(SpeedTestLogLevel.DEBUG) { _, _, message, _ -> debugLines += message }
        SdkLogger.d("Orchestrator", "=== Phase: PING ===")
        SdkLogger.d("Orchestrator", "Ping complete")

        assertEquals(emptyList<String>(), defaultLines)
        assertEquals(listOf("[Orchestrator] === Phase: PING ===", "[Orchestrator] Ping complete"), debugLines)
    }
}
