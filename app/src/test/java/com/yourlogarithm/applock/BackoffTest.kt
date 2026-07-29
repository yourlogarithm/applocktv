package com.yourlogarithm.applock

import com.yourlogarithm.applock.data.PinResult
import com.yourlogarithm.applock.data.PinStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackoffTest {

    private val store = FakeStore()
    private val clock = FakeClock()
    private val pinStore = PinStore(store, clock).apply { setPin("1234") }

    private fun failOnce() = pinStore.verify("0000")

    @Test
    fun `first four failures are free`() {
        repeat(PinStore.FREE_ATTEMPTS) {
            val result = failOnce()
            assertTrue(result is PinResult.Wrong)
            assertEquals(0L, (result as PinResult.Wrong).cooldownMillis)
        }
        assertEquals(0L, pinStore.cooldownRemainingMillis())
    }

    @Test
    fun `fifth failure starts a 30 second cooldown`() {
        repeat(5) { failOnce() }
        assertEquals(30_000L, pinStore.cooldownRemainingMillis())
    }

    @Test
    fun `attempts during cooldown are rejected without checking the pin`() {
        repeat(5) { failOnce() }
        val result = pinStore.verify("1234")
        assertTrue("correct PIN must not pass during cooldown", result is PinResult.CoolingDown)
        // The rejected attempt must not count as another failure.
        assertEquals(5, pinStore.failCount())
    }

    @Test
    fun `cooldown expires and the correct pin then works`() {
        repeat(5) { failOnce() }
        clock.advance(30_000L)
        assertEquals(0L, pinStore.cooldownRemainingMillis())
        assertEquals(PinResult.Success, pinStore.verify("1234"))
    }

    @Test
    fun `delays escalate then cap`() {
        assertEquals(0L, PinStore.delayForFailures(4))
        assertEquals(30_000L, PinStore.delayForFailures(5))
        assertEquals(60_000L, PinStore.delayForFailures(6))
        assertEquals(120_000L, PinStore.delayForFailures(7))
        assertEquals(300_000L, PinStore.delayForFailures(8))
        assertEquals(900_000L, PinStore.delayForFailures(9))
        assertEquals(900_000L, PinStore.delayForFailures(50))
    }

    @Test
    fun `winding the tv clock forward does not shorten a cooldown`() {
        repeat(5) { failOnce() }
        clock.wall += 10 * 60_000L // user "fixes" the clock
        assertEquals(
            "elapsed-realtime deadline must still hold",
            30_000L,
            pinStore.cooldownRemainingMillis(),
        )
    }

    @Test
    fun `winding the tv clock backward does not extend past the scheduled delay`() {
        repeat(5) { failOnce() }
        clock.wall -= 10 * 60_000L
        assertEquals(30_000L, pinStore.cooldownRemainingMillis())
    }

    @Test
    fun `cooldowns escalate across successive rounds`() {
        repeat(5) { failOnce() }
        assertEquals(30_000L, pinStore.cooldownRemainingMillis())
        // A rejected attempt during the cooldown is not a new failure, so escalation only happens
        // once the cooldown has expired and another wrong PIN is actually checked.
        failOnce()
        assertEquals(5, pinStore.failCount())

        clock.advance(30_000L)
        failOnce()
        assertEquals(6, pinStore.failCount())
        assertEquals(60_000L, pinStore.cooldownRemainingMillis())
    }

    @Test
    fun `reboot does not inflate the cooldown beyond the scheduled delay`() {
        repeat(5) { failOnce() }
        clock.advance(30_000L)
        failOnce()
        assertEquals(60_000L, pinStore.cooldownRemainingMillis())
        // A reboot zeroes elapsed-realtime while wall time keeps running.
        clock.elapsed = 0L
        clock.wall += 5 * 60_000L
        assertEquals(60_000L, pinStore.cooldownRemainingMillis())
    }
}
