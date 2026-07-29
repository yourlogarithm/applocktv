package com.yourlogarithm.applock.lock

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import com.yourlogarithm.applock.AppGraph
import com.yourlogarithm.applock.R

/**
 * Sets or changes the PIN, using the same wheel as the lock screen so the muscle memory matches.
 *
 * Three phases: prove the current PIN (only when one exists), choose the new one, confirm it.
 */
class PinSetupActivity : Activity() {

    private enum class Phase { CURRENT, NEW, CONFIRM }

    private lateinit var wheel: PinWheelView
    private var phase = Phase.NEW
    private var firstEntry: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppGraph.init(this)

        wheel = PinWheelView(this)
        setContentView(wheel)
        wheel.requestFocus()

        enterPhase(if (AppGraph.pinStore.hasPin()) Phase.CURRENT else Phase.NEW)
    }

    private fun enterPhase(next: Phase) {
        phase = next
        wheel.reset()
        wheel.subtitle = ""
        wheel.title = when (next) {
            Phase.CURRENT -> getString(R.string.pin_setup_current)
            Phase.NEW -> getString(R.string.pin_setup_enter)
            Phase.CONFIRM -> getString(R.string.pin_setup_confirm)
        }

        if (next == Phase.CURRENT) {
            // Shared prompt logic, so changing the PIN is subject to the same wrong-attempt
            // backoff as unlocking an app.
            bindPinPrompt(
                view = wheel,
                pinStore = AppGraph.pinStore,
                onSuccess = { enterPhase(Phase.NEW) },
                onGiveUp = ::cancel,
            )
        } else {
            wheel.onCancel = ::cancel
            wheel.onSubmit = ::onEntered
        }
    }

    private fun onEntered(pin: String) {
        when (phase) {
            Phase.NEW -> {
                firstEntry = pin
                enterPhase(Phase.CONFIRM)
            }

            Phase.CONFIRM -> {
                if (pin == firstEntry) {
                    // Hashing is slow by design, so it cannot happen on the main thread.
                    wheel.setBusy(true)
                    PinWorker.setPin(AppGraph.pinStore, pin) {
                        wheel.setBusy(false)
                        AppGraph.markAuthenticated()
                        setResult(RESULT_OK)
                        finish()
                    }
                } else {
                    firstEntry = null
                    enterPhase(Phase.NEW)
                    wheel.showError(getString(R.string.pin_setup_mismatch))
                }
            }

            Phase.CURRENT -> Unit // handled by bindPinPrompt
        }
    }

    private fun cancel() {
        setResult(RESULT_CANCELED)
        finish()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean =
        wheel.handleKey(keyCode) || super.onKeyDown(keyCode, event)

    companion object {
        fun intent(context: Context): Intent = Intent(context, PinSetupActivity::class.java)
    }
}
