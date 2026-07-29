package com.yourlogarithm.applock.data

import android.content.Context
import android.content.SharedPreferences

/**
 * Minimal persistence surface. Exists so [PinStore] and [LockRepository] can be driven by an
 * in-memory map in unit tests without pulling in Robolectric.
 */
interface KeyValueStore {
    fun getString(key: String): String?

    fun putString(key: String, value: String?)

    fun getInt(key: String, default: Int): Int

    fun putInt(key: String, value: Int)

    fun getLong(key: String, default: Long): Long

    fun putLong(key: String, value: Long)

    fun getBoolean(key: String, default: Boolean): Boolean

    fun putBoolean(key: String, value: Boolean)

    fun getStringSet(key: String): Set<String>

    fun putStringSet(key: String, value: Set<String>)
}

class SharedPrefsStore(private val prefs: SharedPreferences) : KeyValueStore {

    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun putString(key: String, value: String?) {
        prefs.edit().putString(key, value).apply()
    }

    override fun getInt(key: String, default: Int): Int = prefs.getInt(key, default)

    override fun putInt(key: String, value: Int) {
        prefs.edit().putInt(key, value).apply()
    }

    override fun getLong(key: String, default: Long): Long = prefs.getLong(key, default)

    override fun putLong(key: String, value: Long) {
        prefs.edit().putLong(key, value).apply()
    }

    override fun getBoolean(key: String, default: Boolean): Boolean =
        prefs.getBoolean(key, default)

    override fun putBoolean(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }

    override fun getStringSet(key: String): Set<String> =
        prefs.getStringSet(key, emptySet())?.toSet() ?: emptySet()

    override fun putStringSet(key: String, value: Set<String>) {
        prefs.edit().putStringSet(key, value).apply()
    }

    companion object {
        private const val PREFS_NAME = "applocktv"

        fun create(context: Context): SharedPrefsStore =
            SharedPrefsStore(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))
    }
}
