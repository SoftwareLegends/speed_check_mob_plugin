package com.speedtest.sdk

/** Thrown by [SpeedTestClient.runFullTest] when the test exceeds [SpeedTestConfig.overallTimeoutMs]. */
class SpeedTestTimeoutException(val timeoutMs: Long) :
    Exception("Speed test exceeded overall timeout of $timeoutMs ms")
