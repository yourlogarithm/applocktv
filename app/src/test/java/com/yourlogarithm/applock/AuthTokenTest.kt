package com.yourlogarithm.applock

import com.yourlogarithm.applock.data.AuthToken
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthTokenTest {

    private val clock = FakeClock()
    private val token = AuthToken(clock, ttlMillis = 60_000L)

    @Test
    fun `starts invalid`() {
        assertFalse(token.isValid())
    }

    @Test
    fun `valid right after granting`() {
        token.grant()
        assertTrue(token.isValid())
    }

    @Test
    fun `expires after the ttl`() {
        token.grant()
        clock.advance(59_999L)
        assertTrue(token.isValid())
        clock.advance(2L)
        assertFalse(token.isValid())
    }

    @Test
    fun `clearing revokes immediately`() {
        token.grant()
        token.clear()
        assertFalse(token.isValid())
    }

    /**
     * Regression: a cleared token was once stored as `Long.MIN_VALUE`, so `now - grantedAt`
     * overflowed negative and read as "inside the TTL" — the settings screen opened with no PIN.
     */
    @Test
    fun `cleared token stays invalid at large clock values`() {
        token.grant()
        token.clear()
        clock.elapsed = Long.MAX_VALUE / 2
        assertFalse(token.isValid())
    }
}
