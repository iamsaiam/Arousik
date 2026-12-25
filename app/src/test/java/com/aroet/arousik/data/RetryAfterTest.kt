package com.aroet.arousik.data

import org.junit.Assert.assertEquals
import org.junit.Test

class RetryAfterTest {
    @Test fun deltaSecondsAreRespectedAndClampedToAtLeastOneSecond() {
        assertEquals(15_000L, parseRetryAfterUntil("15", nowMs = 0L))
        assertEquals(1_000L, parseRetryAfterUntil("0", nowMs = 0L))
    }

    @Test fun httpDateRetryAfterIsRespected() {
        val now = 1_794_139_200_000L // 2026-11-08T12:00:00Z
        assertEquals(now + 150_000L, parseRetryAfterUntil("Sun, 08 Nov 2026 12:02:30 GMT", now))
    }

    @Test fun invalidRetryAfterUsesSafeFallback() {
        assertEquals(60_000L, parseRetryAfterUntil("invalid", nowMs = 0L))
    }
}
