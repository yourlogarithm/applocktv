package com.yourlogarithm.applock

import com.yourlogarithm.applock.data.KeyValueStore
import com.yourlogarithm.applock.util.Clock

class FakeStore : KeyValueStore {
    private val values = HashMap<String, Any?>()

    override fun getString(key: String): String? = values[key] as? String

    override fun putString(key: String, value: String?) {
        values[key] = value
    }

    override fun getInt(key: String, default: Int): Int = values[key] as? Int ?: default

    override fun putInt(key: String, value: Int) {
        values[key] = value
    }

    override fun getLong(key: String, default: Long): Long = values[key] as? Long ?: default

    override fun putLong(key: String, value: Long) {
        values[key] = value
    }

    override fun getBoolean(key: String, default: Boolean): Boolean =
        values[key] as? Boolean ?: default

    override fun putBoolean(key: String, value: Boolean) {
        values[key] = value
    }

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String): Set<String> =
        (values[key] as? Set<String>) ?: emptySet()

    override fun putStringSet(key: String, value: Set<String>) {
        values[key] = value.toSet()
    }
}

class FakeClock(
    var wall: Long = 1_700_000_000_000L,
    var elapsed: Long = 10_000L,
) : Clock {
    override fun wallMillis(): Long = wall

    override fun elapsedMillis(): Long = elapsed

    fun advance(millis: Long) {
        wall += millis
        elapsed += millis
    }
}
