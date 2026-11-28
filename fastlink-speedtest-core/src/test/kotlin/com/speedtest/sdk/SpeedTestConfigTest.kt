package com.speedtest.sdk

import org.junit.Assert.*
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
}
