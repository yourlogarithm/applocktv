package com.yourlogarithm.applock.data

import com.yourlogarithm.applock.util.Clock

/** What the service should do about a package that just came to the foreground. */
enum class LockDecision {
    ALLOW,
    SHOW_LOCK,
}

/**
 * Tracks which packages are currently unlocked, and for how much longer.
 *
 * A package the user unlocked stays unlocked for as long as it is in the foreground. Once it is
 * left, the unlock survives for a grace period so that bouncing between an app and the home
 * screen (or a picture-in-picture blip, or an in-app activity that reports a different window)
 * does not re-prompt. Grace is measured on elapsed-realtime, so changing the TV clock cannot
 * extend it.
 *
 * No Android APIs here on purpose — this is the part worth unit testing.
 */
class LockStateMachine(
    private val clock: Clock,
    private val graceMillis: () -> Long,
) {

    /** Expiry per package; [UNBOUNDED] while the package is the current foreground one. */
    private val unlockedUntil = HashMap<String, Long>()

    var currentPackage: String? = null
        private set

    fun onForeground(packageName: String, isLocked: Boolean): LockDecision {
        if (packageName == currentPackage) {
            // Same app reporting another window; whatever we decided still stands.
            return if (isLocked && unlockedUntil[packageName] == null) {
                LockDecision.SHOW_LOCK
            } else {
                LockDecision.ALLOW
            }
        }

        // The app we are leaving starts burning its grace period now.
        currentPackage?.let { previous ->
            if (unlockedUntil[previous] == UNBOUNDED) {
                unlockedUntil[previous] = clock.elapsedMillis() + graceMillis()
            }
        }
        currentPackage = packageName

        val expiry = unlockedUntil[packageName]
        if (expiry != null && expiry > clock.elapsedMillis()) {
            unlockedUntil[packageName] = UNBOUNDED
            return LockDecision.ALLOW
        }
        unlockedUntil.remove(packageName)

        return if (isLocked) LockDecision.SHOW_LOCK else LockDecision.ALLOW
    }

    /** Correct PIN entered for [packageName]. */
    fun onUnlocked(packageName: String) {
        unlockedUntil[packageName] = UNBOUNDED
        currentPackage = packageName
    }

    /** User backed out of the lock screen instead of unlocking. */
    fun onLockCancelled(packageName: String) {
        unlockedUntil.remove(packageName)
        if (currentPackage == packageName) currentPackage = null
    }

    /** Drop all unlocks, e.g. because the lock list changed or the screen turned off. */
    fun reset() {
        unlockedUntil.clear()
        currentPackage = null
    }

    fun forget(packageName: String) {
        unlockedUntil.remove(packageName)
    }

    private companion object {
        const val UNBOUNDED = Long.MAX_VALUE
    }
}
