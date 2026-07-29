package com.yourlogarithm.applock.lock

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import com.yourlogarithm.applock.AppGraph
import com.yourlogarithm.applock.R

/**
 * Full-screen PIN prompt as an activity. Used for two things:
 *
 *  1. [MODE_AUTH] — gating our own settings screen, where an activity is the natural fit.
 *  2. [MODE_BLOCK] — fallback blocker for firmware that refuses the accessibility overlay.
 */
class LockActivity : Activity() {

    private lateinit var wheel: PinWheelView
    private var mode: String = MODE_AUTH
    private var targetPackage: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppGraph.init(this)

        mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_AUTH
        targetPackage = intent.getStringExtra(EXTRA_PACKAGE)
        val label = intent.getStringExtra(EXTRA_LABEL)
            ?: targetPackage
            ?: getString(R.string.app_name)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE,
        )

        wheel = PinWheelView(this).apply {
            title = if (mode == MODE_BLOCK) {
                getString(R.string.lock_title, label)
            } else {
                getString(R.string.auth_title)
            }
            subtitle = getString(R.string.lock_subtitle)
        }
        setContentView(wheel)
        wheel.requestFocus()

        bindPinPrompt(
            view = wheel,
            pinStore = AppGraph.pinStore,
            onSuccess = ::onUnlocked,
            onGiveUp = ::onGaveUp,
        )
    }

    private fun onUnlocked() {
        if (mode == MODE_BLOCK) {
            targetPackage?.let { pkg ->
                com.yourlogarithm.applock.service.AppLockAccessibilityService.notifyUnlocked(pkg)
            }
        } else {
            AppGraph.markAuthenticated()
            setResult(RESULT_OK)
        }
        finish()
    }

    private fun onGaveUp() {
        if (mode == MODE_BLOCK) {
            targetPackage?.let { pkg ->
                com.yourlogarithm.applock.service.AppLockAccessibilityService.notifyCancelled(pkg)
            }
            goHome()
        } else {
            setResult(RESULT_CANCELED)
        }
        finish()
    }

    private fun goHome() {
        val home = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(home) }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean =
        wheel.handleKey(keyCode) || super.onKeyDown(keyCode, event)

    @Deprecated("Kept for API < 33; the wheel owns back handling.")
    override fun onBackPressed() {
        onGaveUp()
    }

    companion object {
        const val MODE_AUTH = "auth"
        const val MODE_BLOCK = "block"

        private const val EXTRA_MODE = "mode"
        private const val EXTRA_PACKAGE = "package"
        private const val EXTRA_LABEL = "label"

        /** Prompt to enter the PIN before opening our own settings. */
        fun authIntent(context: Context): Intent =
            Intent(context, LockActivity::class.java).putExtra(EXTRA_MODE, MODE_AUTH)

        /** Fallback blocker, launched by the service when the overlay is unavailable. */
        fun blockIntent(context: Context, packageName: String, label: String): Intent =
            Intent(context, LockActivity::class.java)
                .putExtra(EXTRA_MODE, MODE_BLOCK)
                .putExtra(EXTRA_PACKAGE, packageName)
                .putExtra(EXTRA_LABEL, label)
                .setFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TASK or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION,
                )
    }
}
