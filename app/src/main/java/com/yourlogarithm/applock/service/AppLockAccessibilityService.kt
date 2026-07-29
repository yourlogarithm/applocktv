package com.yourlogarithm.applock.service

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.yourlogarithm.applock.AppGraph
import com.yourlogarithm.applock.data.InstalledApps
import com.yourlogarithm.applock.data.LockDecision
import com.yourlogarithm.applock.data.LockStateMachine
import com.yourlogarithm.applock.lock.LockActivity
import com.yourlogarithm.applock.lock.LockOverlayController
import com.yourlogarithm.applock.util.SystemTimeClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * Watches which app is in the foreground and blocks the locked ones behind the PIN wheel.
 *
 * An accessibility service is used because it is the only way to be told about foreground
 * changes promptly — `UsageStatsManager` polling adds latency and `getRunningTasks` has been
 * unavailable to apps since API 21.
 */
class AppLockAccessibilityService : AccessibilityService() {

    private var overlay: LockOverlayController? = null
    private var stateMachine: LockStateMachine? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var homePackages: Set<String> = emptySet()

    /** Standby relocks everything: a TV left inside an unlocked app must not resume into it. */
    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            Log.i(TAG, "screen off, dropping all unlocks")
            stateMachine?.reset()
            overlay?.hide()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        AppGraph.init(this)

        overlay = LockOverlayController(this)
        stateMachine = LockStateMachine(
            clock = SystemTimeClock,
            graceMillis = { AppGraph.lockRepository.graceMillis.value },
        )
        homePackages = InstalledApps.protectedHomePackages(this)

        registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))

        // Editing the lock list invalidates outstanding unlocks; drop(1) skips the current value
        // that collection replays on start.
        scope.launch {
            AppGraph.lockRepository.lockedPackages.drop(1).collect {
                Log.i(TAG, "lock list changed, dropping all unlocks")
                stateMachine?.reset()
            }
        }

        instance = this
        Log.i(TAG, "service connected; never-lock home packages: $homePackages")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) {
            return
        }
        val packageName = event.packageName?.toString() ?: return
        onForeground(packageName)
    }

    private fun onForeground(packageName: String) {
        val overlay = overlay ?: return
        val stateMachine = stateMachine ?: return

        if (packageName == this.packageName) return
        if (packageName in IGNORED_PACKAGES) return

        if (overlay.isShowing) {
            val blocked = overlay.lockedPackage
            if (packageName == blocked) return
            // Foreground moved on while we were blocking (e.g. the user hit HOME, which we never
            // see as a key event). Take the overlay down and treat the app as not unlocked.
            Log.i(TAG, "foreground moved to $packageName while blocking $blocked")
            overlay.hide()
            blocked?.let { stateMachine.onLockCancelled(it) }
        }

        val locked = AppGraph.lockRepository.isLocked(packageName) &&
            packageName !in homePackages &&
            AppGraph.pinStore.hasPin()

        when (stateMachine.onForeground(packageName, locked)) {
            LockDecision.ALLOW -> Unit
            LockDecision.SHOW_LOCK -> showLock(packageName)
        }
    }

    private fun showLock(packageName: String) {
        val overlay = overlay ?: return
        val label = labelOf(packageName)
        val shown = overlay.show(
            packageName = packageName,
            appLabel = label,
            onUnlocked = { pkg ->
                Log.i(TAG, "unlocked $pkg")
                stateMachine?.onUnlocked(pkg)
            },
            onCancelled = { pkg ->
                Log.i(TAG, "lock cancelled for $pkg, going home")
                stateMachine?.onLockCancelled(pkg)
                performGlobalAction(GLOBAL_ACTION_HOME)
            },
        )
        if (!shown) {
            Log.w(TAG, "using LockActivity fallback for $packageName")
            runCatching { startActivity(LockActivity.blockIntent(this, packageName, label)) }
                .onFailure { Log.e(TAG, "fallback activity launch failed", it) }
        }
    }

    private fun labelOf(packageName: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0))
            .toString()
    }.getOrDefault(packageName)

    /**
     * Remote keys arrive here before the app underneath sees them (the service declares
     * `flagRequestFilterKeyEvents`). While the overlay is up every key is consumed, which is what
     * makes the wheel work without the overlay window holding input focus — something TV firmware
     * does not reliably grant.
     */
    override fun onKeyEvent(event: KeyEvent?): Boolean {
        event ?: return false
        val overlay = overlay ?: return false
        if (!overlay.isShowing) return false
        if (event.action == KeyEvent.ACTION_DOWN) overlay.handleKey(event.keyCode)
        return true
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        Log.i(TAG, "service unbound")
        instance = null
        runCatching { unregisterReceiver(screenOffReceiver) }
        overlay?.hide()
        overlay = null
        stateMachine = null
        scope.cancel()
        return super.onUnbind(intent)
    }

    companion object {
        private const val TAG = "AppLockTV"

        /** System windows that must never be treated as a foreground app. */
        private val IGNORED_PACKAGES = setOf("android", "com.android.systemui")

        @Volatile
        private var instance: AppLockAccessibilityService? = null

        val isRunning: Boolean
            get() = instance != null

        /** Called by [LockActivity] when the fallback blocker succeeded. */
        fun notifyUnlocked(packageName: String) {
            instance?.stateMachine?.onUnlocked(packageName)
        }

        /** Called by [LockActivity] when the user gave up on the fallback blocker. */
        fun notifyCancelled(packageName: String) {
            instance?.stateMachine?.onLockCancelled(packageName)
        }
    }
}
