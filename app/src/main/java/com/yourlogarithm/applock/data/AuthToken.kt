package com.yourlogarithm.applock.data

import com.yourlogarithm.applock.util.Clock

/**
 * Short-lived proof that the user entered the PIN, used to gate our own settings screen.
 *
 * Absence is modelled as `null` rather than a sentinel timestamp: with a `Long.MIN_VALUE`
 * sentinel, `now - grantedAt` overflows to a negative number, which compares as "well inside the
 * TTL" and hands out access forever. That bug let the settings screen open with no PIN at all.
 */
class AuthToken(
    private val clock: Clock,
    private val ttlMillis: Long = DEFAULT_TTL_MILLIS,
) {

    @Volatile
    private var grantedAtElapsed: Long? = null

    fun grant() {
        grantedAtElapsed = clock.elapsedMillis()
    }

    fun isValid(): Boolean {
        val grantedAt = grantedAtElapsed ?: return false
        return clock.elapsedMillis() - grantedAt < ttlMillis
    }

    fun clear() {
        grantedAtElapsed = null
    }

    companion object {
        const val DEFAULT_TTL_MILLIS = 60_000L
    }
}
