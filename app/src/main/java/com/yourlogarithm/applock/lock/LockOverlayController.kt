package com.yourlogarithm.applock.lock

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import com.yourlogarithm.applock.AppGraph
import com.yourlogarithm.applock.R

/**
 * Owns the blocking window.
 *
 * The window is a `TYPE_ACCESSIBILITY_OVERLAY`, which is the one overlay type an accessibility
 * service may add with no further permission — `SYSTEM_ALERT_WINDOW` is effectively ungrantable
 * on Android TV, since the "draw over other apps" toggle is usually absent from the TV settings
 * UI. If the window manager still refuses the window, [show] reports failure and the caller
 * falls back to [LockActivity].
 */
class LockOverlayController(private val service: AccessibilityService) {

    private val windowManager =
        service.getSystemService(WindowManager::class.java)

    private var view: PinWheelView? = null

    var lockedPackage: String? = null
        private set

    val isShowing: Boolean
        get() = view != null

    /** @return true if the overlay is up, false if the caller must use the activity fallback. */
    fun show(
        packageName: String,
        appLabel: String,
        onUnlocked: (String) -> Unit,
        onCancelled: (String) -> Unit,
    ): Boolean {
        if (isShowing && lockedPackage == packageName) return true
        if (isShowing) hide()

        val wheel = PinWheelView(service).apply {
            title = service.getString(R.string.lock_title, appLabel)
            subtitle = service.getString(R.string.lock_subtitle)
        }

        bindPinPrompt(
            view = wheel,
            pinStore = AppGraph.pinStore,
            onSuccess = {
                val unlocked = packageName
                hide()
                onUnlocked(unlocked)
            },
            onGiveUp = {
                val cancelled = packageName
                hide()
                onCancelled(cancelled)
            },
        )

        return try {
            windowManager.addView(wheel, layoutParams())
            view = wheel
            lockedPackage = packageName
            wheel.requestFocus()
            Log.i(TAG, "blocking $packageName with accessibility overlay")
            true
        } catch (e: Exception) {
            // BadTokenException / SecurityException on firmware that refuses the overlay.
            Log.w(TAG, "accessibility overlay refused, falling back to activity", e)
            false
        }
    }

    fun hide() {
        val current = view ?: return
        view = null
        lockedPackage = null
        runCatching { windowManager.removeViewImmediate(current) }
            .onFailure { Log.w(TAG, "removing overlay failed", it) }
    }

    /** Feed a remote key press to the wheel. Returns true when it was consumed. */
    fun handleKey(keyCode: Int): Boolean = view?.handleKey(keyCode) ?: false

    private fun layoutParams(): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            // No FLAG_NOT_FOCUSABLE: take input focus where the firmware allows it. Keys are
            // delivered by the service's key filter regardless, so focus is a bonus, not a
            // requirement.
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

    private companion object {
        const val TAG = "AppLockTV"
    }
}
