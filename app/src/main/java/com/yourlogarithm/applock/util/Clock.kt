package com.yourlogarithm.applock.util

import android.os.SystemClock

/**
 * Time source, injectable so the cooldown/grace logic can be unit tested on the JVM.
 *
 * [wallMillis] can be moved backwards by the user changing the TV clock; [elapsedMillis]
 * cannot, but resets to ~0 on reboot. The PIN cooldown consults both.
 */
interface Clock {
    fun wallMillis(): Long

    fun elapsedMillis(): Long
}

object SystemTimeClock : Clock {
    override fun wallMillis(): Long = System.currentTimeMillis()

    override fun elapsedMillis(): Long = SystemClock.elapsedRealtime()
}
