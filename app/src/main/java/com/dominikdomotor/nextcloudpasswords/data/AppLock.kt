package com.dominikdomotor.nextcloudpasswords.data

import android.os.SystemClock
import android.util.Base64
import com.dominikdomotor.nextcloudpasswords.dataclasses.AppLockKind
import com.dominikdomotor.nextcloudpasswords.managers.StorageManager
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The PIN or password that stands between opening the app and seeing what is in it.
 *
 * A gate on the screens, not a second layer of encryption: the stored passwords are encrypted with a key the Android
 * Keystore holds either way, and this decides whether the app shows them. What is kept of the secret is a salted
 * PBKDF2 hash, inside the same encrypted settings document as everything else.
 *
 * Whether the gate is open is held in memory only, so every start of the process begins locked, and it is closed again
 * each time the app leaves the foreground. The autofill service runs in a process of its own and therefore has its own
 * instance: unlocking the app does not unlock the autofill search, and the other way round.
 */
@Singleton
class AppLock @Inject constructor(private val storageManager: StorageManager) {
    @Volatile private var sessionUnlocked = false

    val kind: AppLockKind
        get() = storageManager.settings.value.appLockKind

    val isEnabled: Boolean
        get() = kind != AppLockKind.NONE

    /** True while a secret is set and has not been entered since the app last came to the foreground. */
    val isLocked: Boolean
        get() = isEnabled && !sessionUnlocked

    val usesBiometrics: Boolean
        get() = isEnabled && storageManager.settings.value.appLockBiometrics

    /**
     * A short while after autofill was unlocked in which it does not ask again.
     *
     * Signing in somewhere is often two screens, the username and then the password, and each is a fill of its own.
     * The app itself is in the background the whole time, so its session is closed throughout; without this the lock
     * would be asked for on both screens. Kept in memory and counted on a clock the user cannot set.
     */
    @Volatile private var autofillGraceUntil = 0L

    val inAutofillGrace: Boolean
        get() = SystemClock.elapsedRealtime() < autofillGraceUntil

    fun startAutofillGrace() {
        autofillGraceUntil = SystemClock.elapsedRealtime() + AUTOFILL_GRACE_MILLIS
    }

    /** Ends the grace early, for a test that will not wait a minute. */
    fun endAutofillGrace() {
        autofillGraceUntil = 0
    }

    /** For a way in that did not involve the secret: a fingerprint, or the screen that has just set it. */
    fun openSession() {
        sessionUnlocked = true
    }

    fun closeSession() {
        sessionUnlocked = false
    }

    /** Sets or replaces the secret. The caller is left unlocked, having just typed it. */
    suspend fun set(secret: String, kind: AppLockKind) {
        require(kind != AppLockKind.NONE)
        val salt = ByteArray(SALT_BYTES).also(SecureRandom()::nextBytes)
        val hash = withContext(Dispatchers.Default) { hash(secret, salt) }
        storageManager.updateSettings {
            it.appLockKind = kind
            it.appLockSalt = encode(salt)
            it.appLockHash = encode(hash)
            it.appLockFailedAttempts = 0
            it.appLockRetryAtMillis = 0
        }
        sessionUnlocked = true
    }

    fun remove() {
        storageManager.updateSettings {
            it.appLockKind = AppLockKind.NONE
            it.appLockSalt = ""
            it.appLockHash = ""
            it.appLockBiometrics = false
            it.appLockFailedAttempts = 0
            it.appLockRetryAtMillis = 0
        }
        sessionUnlocked = false
        autofillGraceUntil = 0
    }

    fun setBiometrics(enabled: Boolean) = storageManager.updateSettings { it.appLockBiometrics = enabled }

    /**
     * Checks [secret] and opens the session when it is right.
     *
     * Wrong attempts are counted in the settings rather than in memory, so closing the app does not hand out a fresh
     * set. The first few cost nothing; after that each one has to wait longer than the last.
     */
    suspend fun unlock(secret: String, now: Long = System.currentTimeMillis()): Attempt {
        val settings = storageManager.settings.value
        if (now < settings.appLockRetryAtMillis) return Attempt.Wait(settings.appLockRetryAtMillis)

        val matches =
            withContext(Dispatchers.Default) {
                // A salt that does not decode makes the hash throw; that is a wrong secret, not a crash.
                runCatching {
                        val salt = decode(settings.appLockSalt)
                        MessageDigest.isEqual(hash(secret, salt), decode(settings.appLockHash))
                    }
                    .getOrDefault(false)
            }
        if (matches) {
            if (settings.appLockFailedAttempts != 0 || settings.appLockRetryAtMillis != 0L) {
                storageManager.updateSettings {
                    it.appLockFailedAttempts = 0
                    it.appLockRetryAtMillis = 0
                }
            }
            sessionUnlocked = true
            return Attempt.Unlocked
        }

        val failures = settings.appLockFailedAttempts + 1
        val retryAt = now + waitAfter(failures)
        storageManager.updateSettings {
            it.appLockFailedAttempts = failures
            it.appLockRetryAtMillis = if (retryAt > now) retryAt else 0
        }
        return if (retryAt > now) Attempt.Wait(retryAt) else Attempt.Wrong
    }

    sealed interface Attempt {
        data object Unlocked : Attempt

        data object Wrong : Attempt

        /** Too many wrong attempts; nothing is checked before [untilMillis]. */
        data class Wait(val untilMillis: Long) : Attempt
    }

    companion object {
        /** Shorter than this and a PIN is guessed by hand in an afternoon. */
        const val MIN_LENGTH = 4

        const val FREE_ATTEMPTS = 5

        /** Long enough for the second screen of a sign-in, short enough to mean "just now". */
        const val AUTOFILL_GRACE_MILLIS = 60_000L
        private const val FIRST_WAIT_MILLIS = 30_000L
        private const val LONGEST_WAIT_MILLIS = 10 * 60_000L
        private const val SALT_BYTES = 16
        private const val HASH_BITS = 256
        private const val ITERATIONS = 120_000

        /** How long the attempt after [failures] wrong ones has to wait: nothing at first, then doubling. */
        fun waitAfter(failures: Int): Long {
            if (failures < FREE_ATTEMPTS) return 0
            val doublings = (failures - FREE_ATTEMPTS).coerceAtMost(10)
            return (FIRST_WAIT_MILLIS shl doublings).coerceAtMost(LONGEST_WAIT_MILLIS)
        }

        fun hash(secret: String, salt: ByteArray): ByteArray {
            val spec = PBEKeySpec(secret.toCharArray(), salt, ITERATIONS, HASH_BITS)
            return try {
                SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            } finally {
                spec.clearPassword()
            }
        }

        private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)

        private fun decode(text: String) = runCatching { Base64.decode(text, Base64.NO_WRAP) }.getOrDefault(ByteArray(0))
    }
}
