package com.speedtest.sdk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedTestConfigTest {

    private val config = SpeedTestConfig(
        baseUrl = "https://speed.example.com",
        username = "user",
        password = "secret",
    )

    @Test
    fun `toString masks the password`() {
        val text = config.toString()
        assertFalse(text.contains("secret"))
        assertTrue(text.contains("password=***"))
        assertTrue(text.contains("baseUrl=https://speed.example.com"))
        assertTrue(text.contains("username=user"))
    }

    @Test
    fun `toString shows null when no password is set`() {
        assertTrue(config.copy(password = null).toString().contains("password=null"))
    }

    @Test
    fun `equals and hashCode still compare the password`() {
        val same = config.copy()
        assertEquals(config, same)
        assertEquals(config.hashCode(), same.hashCode())
        assertNotEquals(config, config.copy(password = "other"))
    }

    @Test
    fun `default report interval remains 200 milliseconds`() {
        val config = SpeedTestConfig(baseUrl = "https://speed.example.com")

        assertEquals(200L, config.reportIntervalMs)
    }

    @Test
    fun `logging is disabled by default`() {
        val config = SpeedTestConfig(baseUrl = "https://speed.example.com")

        assertEquals(SpeedTestLogLevel.NONE, config.logLevel)
        assertEquals(null, config.logger)
    }

    @Test
    fun `report interval accepts inclusive bounds`() {
        assertEquals(100L, SpeedTestConfig("https://speed.example.com", reportIntervalMs = 100).reportIntervalMs)
        assertEquals(2_000L, SpeedTestConfig("https://speed.example.com", reportIntervalMs = 2_000).reportIntervalMs)
    }

    @Test
    fun `report interval outside bounds is rejected clearly`() {
        assertInvalidConfig("reportIntervalMs") {
            SpeedTestConfig("https://speed.example.com", reportIntervalMs = 99)
        }
        assertInvalidConfig("reportIntervalMs") {
            SpeedTestConfig("https://speed.example.com", reportIntervalMs = 2_001)
        }
    }

    @Test
    fun `base URL must be an HTTP URL with a host`() {
        assertInvalidConfig("baseUrl") { SpeedTestConfig(baseUrl = "") }
        assertInvalidConfig("baseUrl") { SpeedTestConfig(baseUrl = "ftp://speed.example.com") }
        assertInvalidConfig("baseUrl") { SpeedTestConfig(baseUrl = "https:///missing-host") }
    }

    @Test
    fun `timeouts must be positive`() {
        assertInvalidConfig("downloadTimeoutMs") {
            SpeedTestConfig(baseUrl = "https://speed.example.com", downloadTimeoutMs = -1)
        }
    }

    @Test
    fun `overall timeout must cover phase budgets`() {
        assertInvalidConfig("overallTimeoutMs") {
            SpeedTestConfig(
                baseUrl = "https://speed.example.com",
                pingTimeoutMs = 1_000,
                downloadTimeoutMs = 2_000,
                uploadTimeoutMs = 3_000,
                overallTimeoutMs = 5_999,
            )
        }
    }

    private fun assertInvalidConfig(messageFragment: String, build: () -> Unit) {
        val exception = try {
            build()
            throw AssertionError("Expected IllegalArgumentException")
        } catch (exception: IllegalArgumentException) {
            exception
        }

        assertTrue(exception.message.orEmpty().contains(messageFragment))
    }
}
