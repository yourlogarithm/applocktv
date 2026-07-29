package com.yourlogarithm.applock

import com.yourlogarithm.applock.data.PinResult
import com.yourlogarithm.applock.data.PinStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PinStoreTest {

    private val store = FakeStore()
    private val clock = FakeClock()
    private val pinStore = PinStore(store, clock)

    @Test
    fun `no pin by default`() {
        assertFalse(pinStore.hasPin())
        assertEquals(PinResult.NoPinSet, pinStore.verify("1234"))
    }

    @Test
    fun `correct pin verifies`() {
        pinStore.setPin("4271")
        assertTrue(pinStore.hasPin())
        assertEquals(PinResult.Success, pinStore.verify("4271"))
    }

    @Test
    fun `wrong pin fails and counts`() {
        pinStore.setPin("0000")
        val result = pinStore.verify("0001")
        assertTrue(result is PinResult.Wrong)
        assertEquals(1, (result as PinResult.Wrong).failCount)
        assertEquals(0L, result.cooldownMillis)
    }

    @Test
    fun `plaintext pin is never stored`() {
        pinStore.setPin("1379")
        assertNull(store.getString("pin"))
        assertNotEquals("1379", store.getString("pin_hash"))
        assertFalse(store.getString("pin_hash")!!.contains("1379"))
    }

    @Test
    fun `same pin hashes differently per salt`() {
        pinStore.setPin("1234")
        val first = store.getString("pin_hash")
        pinStore.setPin("1234")
        assertNotEquals(first, store.getString("pin_hash"))
    }

    @Test
    fun `success resets the failure counter`() {
        pinStore.setPin("1234")
        pinStore.verify("0000")
        pinStore.verify("0000")
        assertEquals(2, pinStore.failCount())
        assertEquals(PinResult.Success, pinStore.verify("1234"))
        assertEquals(0, pinStore.failCount())
    }

    @Test
    fun `malformed pins are rejected at setup`() {
        assertFalse(PinStore.isWellFormed("123"))
        assertFalse(PinStore.isWellFormed("12345"))
        assertFalse(PinStore.isWellFormed("12a4"))
        assertTrue(PinStore.isWellFormed("0000"))
    }

    @Test
    fun `changing the pin invalidates the old one`() {
        pinStore.setPin("1111")
        pinStore.setPin("2222")
        assertTrue(pinStore.verify("1111") is PinResult.Wrong)
        assertEquals(PinResult.Success, pinStore.verify("2222"))
    }

    @Test
    fun `clearing the pin removes it`() {
        pinStore.setPin("1111")
        pinStore.clearPin()
        assertFalse(pinStore.hasPin())
    }
}
