package dev.vcretu.applocktv

import android.content.Context
import dev.vcretu.applocktv.data.AuthToken
import dev.vcretu.applocktv.data.LockRepository
import dev.vcretu.applocktv.data.PinStore
import dev.vcretu.applocktv.data.SharedPrefsStore
import dev.vcretu.applocktv.util.SystemTimeClock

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
