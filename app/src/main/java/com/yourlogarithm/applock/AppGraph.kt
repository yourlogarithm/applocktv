package com.yourlogarithm.applock

import android.content.Context
import com.yourlogarithm.applock.data.AuthToken
import com.yourlogarithm.applock.data.LockRepository
import com.yourlogarithm.applock.data.PinStore
import com.yourlogarithm.applock.data.SharedPrefsStore
import com.yourlogarithm.applock.util.SystemTimeClock

/**
 * Hand-rolled singleton graph. The accessibility service, the lock screen and the settings UI all
 * live in the same process and must share one [PinStore] (attempt counters) and one
 * [LockRepository] (so a toggle in settings is visible to the service immediately).
 */
object AppGraph {

    private lateinit var appContext: Context

    val pinStore: PinStore by lazy { PinStore(SharedPrefsStore.create(appContext), SystemTimeClock) }

    val lockRepository: LockRepository by lazy {
        LockRepository(SharedPrefsStore.create(appContext))
    }

    private val authToken = AuthToken(SystemTimeClock)

    fun init(context: Context) {
        if (!::appContext.isInitialized) appContext = context.applicationContext
    }

    fun markAuthenticated() = authToken.grant()

    fun isAuthenticated(): Boolean = authToken.isValid()

    fun clearAuthentication() = authToken.clear()
}
