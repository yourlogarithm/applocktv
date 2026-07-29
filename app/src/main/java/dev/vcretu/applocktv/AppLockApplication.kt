package dev.vcretu.applocktv

import android.app.Application

class AppLockApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppGraph.init(this)
    }
}
