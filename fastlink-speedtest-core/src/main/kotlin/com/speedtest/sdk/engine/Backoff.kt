package com.speedtest.sdk.engine

import kotlinx.coroutines.delay

/**
 * Exponential backoff for worker error loops (50 ms .. 1 s). Call [onSuccess] after a good request
 * and [wait] after a failed one.
 */
internal class Backoff(
    private val initialMs: Long = 50,
    private val maxMs: Long = 1_000,
) {
    private var current = initialMs

    fun onSuccess() {
        current = initialMs
    }

    suspend fun wait() {
        delay(current)
        current = (current * 2).coerceAtMost(maxMs)
    }
}
