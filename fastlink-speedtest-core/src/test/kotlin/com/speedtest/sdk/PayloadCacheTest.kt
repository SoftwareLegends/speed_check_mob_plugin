package com.speedtest.sdk

import com.speedtest.sdk.util.PayloadCache
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class PayloadCacheTest {
    @Test
    fun `clearing one client cache leaves another client payload intact`() {
        val clientACache = PayloadCache()
        val clientBCache = PayloadCache()
        val clientBPayload = clientBCache.get(64)

        clientACache.get(64)
        clientACache.clear()

        assertSame(clientBPayload, clientBCache.get(64))
        assertNotSame(clientBPayload, clientACache.get(64))
    }
}
