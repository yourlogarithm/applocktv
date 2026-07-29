package com.yourlogarithm.applock.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persisted user configuration: which packages are locked, how long an unlock survives the app
 * leaving the foreground, and whether system Settings is protected.
 *
 * Reads are cheap (backed by [StateFlow]) because the accessibility service consults
 * [lockedPackages] on every window change.
 */
class LockRepository(private val store: KeyValueStore) {

    private val _lockedPackages = MutableStateFlow(store.getStringSet(KEY_LOCKED))
    val lockedPackages: StateFlow<Set<String>> = _lockedPackages.asStateFlow()

    private val _graceMillis = MutableStateFlow(store.getLong(KEY_GRACE, DEFAULT_GRACE_MILLIS))
    val graceMillis: StateFlow<Long> = _graceMillis.asStateFlow()

    fun isLocked(packageName: String): Boolean = packageName in _lockedPackages.value

    fun setLocked(packageName: String, locked: Boolean) {
        val next = _lockedPackages.value.toMutableSet().apply {
            if (locked) add(packageName) else remove(packageName)
        }
        persistLocked(next)
    }

    fun setGraceMillis(millis: Long) {
        val clamped = millis.coerceIn(0L, MAX_GRACE_MILLIS)
        store.putLong(KEY_GRACE, clamped)
        _graceMillis.value = clamped
    }

    var onboardingComplete: Boolean
        get() = store.getBoolean(KEY_ONBOARDED, false)
        set(value) = store.putBoolean(KEY_ONBOARDED, value)

    /**
     * Whether the system Settings app is protected. The package is resolved at runtime and
     * passed in, because AOSP TV, Google TV and vendor skins do not agree on its name.
     */
    val protectSystemSettings: Boolean
        get() = store.getBoolean(KEY_PROTECT_SETTINGS, false)

    fun setProtectSystemSettings(enabled: Boolean, settingsPackages: Set<String>) {
        store.putBoolean(KEY_PROTECT_SETTINGS, enabled)
        val next = _lockedPackages.value.toMutableSet().apply {
            if (enabled) addAll(settingsPackages) else removeAll(settingsPackages)
        }
        persistLocked(next)
    }

    private fun persistLocked(next: Set<String>) {
        store.putStringSet(KEY_LOCKED, next)
        _lockedPackages.value = next
    }

    companion object {
        const val DEFAULT_GRACE_MILLIS = 30_000L
        const val MAX_GRACE_MILLIS = 30 * 60_000L

        private const val KEY_LOCKED = "locked_packages"
        private const val KEY_GRACE = "grace_millis"
        private const val KEY_ONBOARDED = "onboarding_complete"
        private const val KEY_PROTECT_SETTINGS = "protect_system_settings"
    }
}
