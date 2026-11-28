package com.speedtest.sdk

import com.speedtest.sdk.util.LogSink
import com.speedtest.sdk.util.PrintlnLogSink
import com.speedtest.sdk.util.SdkLogger
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Test

class SdkLoggerTest {
    @Before
    fun resetLogger() {
        SdkLogger.reset()
    }

    @After
    fun restoreSink() {
        SdkLogger.reset()
        SdkLogger.sink = PrintlnLogSink
    }

    @Test
    fun `logger routes to injected sink without android Log`() {
        val calls = mutableListOf<LogCall>()
        val exception = RuntimeException("boom")
        SdkLogger.sink = object : LogSink {
            override fun log(priority: Int, tag: String, message: String, throwable: Throwable?) {
                calls += LogCall(priority, tag, message, throwable)
            }
        }
        val logger = SdkLogger.forConfig(SpeedTestLogLevel.DEBUG, null)
        logger.d("x", "hello")
        logger.e("x", "bad", exception)

        assertEquals(2, calls.size)
        assertEquals(android.util.Log.DEBUG, calls[0].priority)
        assertEquals(android.util.Log.ERROR, calls[1].priority)
        assertEquals("SpeedTestSDK:[x] hello", calls[0].tagMessage())
        assertEquals("SpeedTestSDK:[x] bad", calls[1].tagMessage())
        assertEquals(exception, calls[1].throwable)
    }

    private data class LogCall(val priority: Int, val tag: String, val message: String, val throwable: Throwable?) {
        fun tagMessage() = "$tag:$message"
    }
}
