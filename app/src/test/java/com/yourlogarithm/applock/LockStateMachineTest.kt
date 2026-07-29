package com.yourlogarithm.applock

import com.yourlogarithm.applock.data.LockDecision
import com.yourlogarithm.applock.data.LockStateMachine
import org.junit.Assert.assertEquals
import org.junit.Test

class LockStateMachineTest {

    private val clock = FakeClock()
    private var grace = 30_000L
    private val machine = LockStateMachine(clock) { grace }

    private val locked = "com.example.locked"
    private val other = "com.example.other"
    private val home = "com.example.home"

    @Test
    fun `locked app prompts on first launch`() {
        assertEquals(LockDecision.SHOW_LOCK, machine.onForeground(locked, isLocked = true))
    }

    @Test
    fun `unlocked app does not prompt`() {
        assertEquals(LockDecision.ALLOW, machine.onForeground(other, isLocked = false))
    }

    @Test
    fun `in-app window changes do not re-prompt after unlocking`() {
        machine.onForeground(locked, isLocked = true)
        machine.onUnlocked(locked)
        assertEquals(LockDecision.ALLOW, machine.onForeground(locked, isLocked = true))
        assertEquals(LockDecision.ALLOW, machine.onForeground(locked, isLocked = true))
    }

    @Test
    fun `returning within the grace period does not re-prompt`() {
        machine.onForeground(locked, isLocked = true)
        machine.onUnlocked(locked)

        machine.onForeground(home, isLocked = false)
        clock.advance(5_000L)

        assertEquals(LockDecision.ALLOW, machine.onForeground(locked, isLocked = true))
    }

    @Test
    fun `returning after the grace period prompts again`() {
        machine.onForeground(locked, isLocked = true)
        machine.onUnlocked(locked)

        machine.onForeground(home, isLocked = false)
        clock.advance(30_001L)

        assertEquals(LockDecision.SHOW_LOCK, machine.onForeground(locked, isLocked = true))
    }

    @Test
    fun `zero grace relocks as soon as the app is left`() {
        grace = 0L
        machine.onForeground(locked, isLocked = true)
        machine.onUnlocked(locked)
        machine.onForeground(home, isLocked = false)

        assertEquals(LockDecision.SHOW_LOCK, machine.onForeground(locked, isLocked = true))
    }

    @Test
    fun `cancelling the prompt means the next launch prompts again`() {
        machine.onForeground(locked, isLocked = true)
        machine.onLockCancelled(locked)
        machine.onForeground(home, isLocked = false)

        assertEquals(LockDecision.SHOW_LOCK, machine.onForeground(locked, isLocked = true))
    }

    @Test
    fun `still prompting while the user has not unlocked yet`() {
        assertEquals(LockDecision.SHOW_LOCK, machine.onForeground(locked, isLocked = true))
        // Same package reports another window before the PIN was entered.
        assertEquals(LockDecision.SHOW_LOCK, machine.onForeground(locked, isLocked = true))
    }

    @Test
    fun `unlocking one app does not unlock another`() {
        val second = "com.example.locked2"
        machine.onForeground(locked, isLocked = true)
        machine.onUnlocked(locked)
        assertEquals(LockDecision.SHOW_LOCK, machine.onForeground(second, isLocked = true))
    }

    @Test
    fun `grace is tracked per app`() {
        val second = "com.example.locked2"
        machine.onForeground(locked, isLocked = true)
        machine.onUnlocked(locked)
        machine.onForeground(second, isLocked = true)
        machine.onUnlocked(second)

        clock.advance(1_000L)
        // Both were unlocked recently, so both are still inside their grace window.
        assertEquals(LockDecision.ALLOW, machine.onForeground(locked, isLocked = true))
        assertEquals(LockDecision.ALLOW, machine.onForeground(second, isLocked = true))
    }

    @Test
    fun `reset drops every unlock`() {
        machine.onForeground(locked, isLocked = true)
        machine.onUnlocked(locked)
        machine.reset()
        assertEquals(LockDecision.SHOW_LOCK, machine.onForeground(locked, isLocked = true))
    }

    @Test
    fun `unlock does not survive the grace window while sitting on the home screen`() {
        machine.onForeground(locked, isLocked = true)
        machine.onUnlocked(locked)
        machine.onForeground(home, isLocked = false)
        clock.advance(29_000L)
        assertEquals(LockDecision.ALLOW, machine.onForeground(locked, isLocked = true))

        // Leaving again restarts the countdown from the moment of leaving, not from the unlock.
        machine.onForeground(home, isLocked = false)
        clock.advance(31_000L)
        assertEquals(LockDecision.SHOW_LOCK, machine.onForeground(locked, isLocked = true))
    }
}
