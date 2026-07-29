package com.yourlogarithm.applock.data

import com.yourlogarithm.applock.util.Clock
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Outcome of a PIN check. */
sealed interface PinResult {
    data object Success : PinResult

    /** Wrong PIN. [cooldownMillis] > 0 when this failure just started a cooldown. */
    data class Wrong(val failCount: Int, val cooldownMillis: Long) : PinResult

    /** Attempt rejected without even checking, because a cooldown is running. */
    data class CoolingDown(val remainingMillis: Long) : PinResult

    data object NoPinSet : PinResult
}

/**
 * Stores the PIN as a PBKDF2-HMAC-SHA256 hash with a per-PIN random salt, and owns the
 * failed-attempt backoff. The plaintext PIN is never persisted.
 */
class PinStore(
    private val store: KeyValueStore,
    private val clock: Clock,
) {

    fun hasPin(): Boolean = store.getString(KEY_HASH) != null && store.getString(KEY_SALT) != null

    /** @throws IllegalArgumentException if [pin] is not exactly [PIN_LENGTH] digits. */
    fun setPin(pin: String) {
        require(isWellFormed(pin)) { "PIN must be exactly $PIN_LENGTH digits" }
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        store.putString(KEY_SALT, salt.encode())
        store.putString(KEY_HASH, derive(pin, salt).encode())
        clearFailures()
    }

    fun clearPin() {
        store.putString(KEY_SALT, null)
        store.putString(KEY_HASH, null)
        clearFailures()
    }

    /**
     * Milliseconds left on the current cooldown, 0 if attempts are allowed right now.
     *
     * Takes the stricter of the wall-clock and elapsed-realtime deadlines so winding the TV
     * clock forward cannot shorten a cooldown, then clamps to the scheduled delay so a reboot
     * (which zeroes elapsed-realtime) cannot lengthen it beyond the intended penalty.
     */
    fun cooldownRemainingMillis(): Long {
        val failures = failCount()
        val scheduled = delayForFailures(failures)
        if (scheduled == 0L) return 0L
        val byWall = store.getLong(KEY_DEADLINE_WALL, 0L) - clock.wallMillis()
        val byElapsed = store.getLong(KEY_DEADLINE_ELAPSED, 0L) - clock.elapsedMillis()
        return maxOf(byWall, byElapsed).coerceIn(0L, scheduled)
    }

    fun failCount(): Int = store.getInt(KEY_FAILS, 0)

    fun verify(pin: String): PinResult {
        if (!hasPin()) return PinResult.NoPinSet

        val cooling = cooldownRemainingMillis()
        if (cooling > 0L) return PinResult.CoolingDown(cooling)

        val salt = store.getString(KEY_SALT)?.decode() ?: return PinResult.NoPinSet
        val expected = store.getString(KEY_HASH)?.decode() ?: return PinResult.NoPinSet

        return if (MessageDigest.isEqual(derive(pin, salt), expected)) {
            clearFailures()
            PinResult.Success
        } else {
            val failures = failCount() + 1
            store.putInt(KEY_FAILS, failures)
            val delay = delayForFailures(failures)
            store.putLong(KEY_DEADLINE_WALL, clock.wallMillis() + delay)
            store.putLong(KEY_DEADLINE_ELAPSED, clock.elapsedMillis() + delay)
            PinResult.Wrong(failures, delay)
        }
    }

    private fun clearFailures() {
        store.putInt(KEY_FAILS, 0)
        store.putLong(KEY_DEADLINE_WALL, 0L)
        store.putLong(KEY_DEADLINE_ELAPSED, 0L)
    }

    private fun derive(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, KEY_BITS)
        return SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
    }

    // java.util.Base64 rather than android.util.Base64: available since API 26 (our minSdk) and
    // it also works in plain JVM unit tests, where the android.jar stubs would just throw.
    private fun ByteArray.encode(): String = Base64.getEncoder().encodeToString(this)

    private fun String.decode(): ByteArray = Base64.getDecoder().decode(this)

    companion object {
        const val PIN_LENGTH = 4

        /** Wrong attempts allowed before the first cooldown kicks in. */
        const val FREE_ATTEMPTS = 4

        private const val ALGORITHM = "PBKDF2WithHmacSHA256"

        /**
         * Tuned for TV-class CPUs: measured at ~50 ms per 1000 iterations on a Chromecast HD, so
         * 150 000 iterations cost 7.6 s — long enough to make every unlock feel broken.
         *
         * A high work factor buys little here anyway: the secret is a 4-digit PIN, so an attacker
         * holding the hash has only 10 000 candidates to try no matter how slow the KDF is. What
         * actually defends the PIN is that the hash sits in app-private storage with backups
         * disabled, plus the on-device attempt backoff. The salt is what stops precomputation.
         */
        private const val ITERATIONS = 12_000
        private const val KEY_BITS = 256
        private const val SALT_BYTES = 16

        private const val KEY_HASH = "pin_hash"
        private const val KEY_SALT = "pin_salt"
        private const val KEY_FAILS = "pin_fails"
        private const val KEY_DEADLINE_WALL = "pin_deadline_wall"
        private const val KEY_DEADLINE_ELAPSED = "pin_deadline_elapsed"

        /** Cooldown after the Nth consecutive wrong attempt, indexed from failure 5. */
        private val SCHEDULE_MILLIS =
            longArrayOf(30_000L, 60_000L, 120_000L, 300_000L, 900_000L)

        fun isWellFormed(pin: String): Boolean =
            pin.length == PIN_LENGTH && pin.all { it in '0'..'9' }

        fun delayForFailures(failures: Int): Long {
            if (failures <= FREE_ATTEMPTS) return 0L
            val index = (failures - FREE_ATTEMPTS - 1).coerceAtMost(SCHEDULE_MILLIS.lastIndex)
            return SCHEDULE_MILLIS[index]
        }
    }
}
