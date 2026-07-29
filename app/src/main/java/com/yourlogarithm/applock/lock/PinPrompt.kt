package com.yourlogarithm.applock.lock

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.yourlogarithm.applock.R
import com.yourlogarithm.applock.data.PinResult
import com.yourlogarithm.applock.data.PinStore
import java.util.concurrent.Executors

/**
 * Runs PBKDF2 off the main thread.
 *
 * This is not optional: key derivation is deliberately slow, and on TV-class CPUs it takes long
 * enough that doing it inside the key handler trips "Input dispatching timed out" and ANRs the
 * app mid-unlock.
 */
object PinWorker {

    private const val TAG = "AppLockTV"

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "pin-kdf").apply { isDaemon = true }
    }

    private val main = Handler(Looper.getMainLooper())

    fun verify(pinStore: PinStore, pin: String, onResult: (PinResult) -> Unit) {
        executor.execute {
            val started = SystemClock.elapsedRealtime()
            val result = pinStore.verify(pin)
            Log.i(TAG, "pin verify took ${SystemClock.elapsedRealtime() - started}ms")
            main.post { onResult(result) }
        }
    }

    fun setPin(pinStore: PinStore, pin: String, onDone: () -> Unit) {
        executor.execute {
            val started = SystemClock.elapsedRealtime()
            pinStore.setPin(pin)
            Log.i(TAG, "pin hash took ${SystemClock.elapsedRealtime() - started}ms")
            main.post { onDone() }
        }
    }
}

/**
 * Wires a [PinWheelView] to a [PinStore]: verification, wrong-attempt feedback and cooldown
 * display. Shared by the overlay blocker, the fallback [LockActivity] and PIN setup so all three
 * behave identically.
 */
fun bindPinPrompt(
    view: PinWheelView,
    pinStore: PinStore,
    onSuccess: () -> Unit,
    onGiveUp: () -> Unit,
) {
    val context = view.context

    view.onCancel = onGiveUp
    view.onSubmit = { entered ->
        view.setBusy(true)
        PinWorker.verify(pinStore, entered) { result ->
            view.setBusy(false)
            when (result) {
                PinResult.Success -> onSuccess()

                is PinResult.CoolingDown -> view.startCooldown(result.remainingMillis)

                is PinResult.Wrong -> {
                    if (result.cooldownMillis > 0L) {
                        view.startCooldown(result.cooldownMillis)
                    } else {
                        val left = PinStore.FREE_ATTEMPTS - result.failCount
                        view.showError(
                            context.resources.getQuantityString(
                                R.plurals.lock_wrong_attempts_left,
                                left,
                                left,
                            ),
                        )
                    }
                }

                // Nothing to check against; do not strand the user behind a lock we cannot open.
                PinResult.NoPinSet -> onSuccess()
            }
        }
    }

    val pending = pinStore.cooldownRemainingMillis()
    if (pending > 0L) view.startCooldown(pending)
}
