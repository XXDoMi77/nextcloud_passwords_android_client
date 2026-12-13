package com.dominikdomotor.nextcloudpasswords.ui

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Asking for a fingerprint or a face, behind an interface so a test can stand in for the sensor.
 *
 * An emulator has no finger to offer, and enrolling one from a test means driving the system's own settings screens.
 * With this seam the app's side of it - the switch, the button on the lock screen, what happens on success - is tested
 * for real, and only the system's prompt itself is not.
 */
interface BiometricGate {
    /** Whether the device has a sensor with something enrolled on it. */
    fun isAvailable(context: Context): Boolean

    /** Shows the prompt. [onSuccess] runs on the main thread; a cancelled or failed prompt is simply left behind. */
    fun authenticate(activity: FragmentActivity, title: String, cancelLabel: String, onSuccess: () -> Unit)

    companion object {
        /** Replaced by tests; the system's prompt everywhere else. */
        @VisibleForTesting @Volatile var current: BiometricGate = SystemBiometricGate
    }
}

private object SystemBiometricGate : BiometricGate {
    override fun isAvailable(context: Context) =
        BiometricManager.from(context).canAuthenticate(BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS

    override fun authenticate(activity: FragmentActivity, title: String, cancelLabel: String, onSuccess: () -> Unit) {
        val callback =
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
            }
        val info =
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setNegativeButtonText(cancelLabel)
                .setAllowedAuthenticators(BIOMETRIC_WEAK)
                .build()
        BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback).authenticate(info)
    }
}
