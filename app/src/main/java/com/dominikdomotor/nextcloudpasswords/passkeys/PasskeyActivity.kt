package com.dominikdomotor.nextcloudpasswords.passkeys

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.activities.BaseActivity
import com.dominikdomotor.nextcloudpasswords.activities.LockActivity
import javax.inject.Inject
import kotlinx.coroutines.launch

/**
 * What the two passkey screens share: nothing to show, and one question to ask before a key is made or used.
 *
 * "Is this the owner?" is answered by the app lock where one is set, since that is the lock the user chose for
 * these secrets, and otherwise by the phone's own fingerprint, face or screen lock. A phone with neither cannot
 * answer it. The key is then still usable, but the answer to the site says nobody was verified, and a site that
 * insists on it is told no.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
abstract class PasskeyActivity : BaseActivity() {
    @Inject lateinit var store: PasskeyStore

    private var afterLock: ((Boolean) -> Unit)? = null

    private val lockScreen =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) afterLock?.invoke(true) else refuse()
        }

    /** Reads the request and answers it; called once the store is loaded. */
    protected abstract fun handle()

    /**
     * Tells the caller this did not happen, in the request's own kind of answer.
     *
     * @param reason what went wrong, or null when the user backed out. The two reach a site differently: backing
     *   out is the ordinary "not allowed" every site handles, and a reason is an error it may show.
     */
    protected abstract fun refuse(reason: String? = null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Recreated under the lock screen: a request is answered once, and the first instance's answer is lost
        // with it. Giving up cleanly beats answering twice.
        if (savedInstanceState != null) return refuse()
        lifecycleScope.launch {
            // Started by the system, possibly into a fresh process that has read nothing yet.
            storageManager.load()
            store.adoptDeviceOnlyPasskeys()
            handle()
            // A passkey made earlier may still be waiting for the server, if the app has not been opened since.
            store.uploadSoon()
        }
    }

    /**
     * Asks who is there, then runs [then] with whether anybody was verified.
     *
     * @param required the site accepts nothing less than a verified user
     * @param reason the line under the prompt's title saying what is being confirmed
     */
    protected fun verifyUser(required: Boolean, reason: String, then: (verified: Boolean) -> Unit) {
        val deviceLock =
            BiometricManager.from(this).canAuthenticate(BIOMETRIC_STRONG or DEVICE_CREDENTIAL) ==
                BiometricManager.BIOMETRIC_SUCCESS
        when {
            appLock.isEnabled -> {
                afterLock = then
                lockScreen.launch(Intent(this, LockActivity::class.java).putExtra(LockActivity.EXTRA_BACK_LEAVES_APP, false))
            }
            deviceLock -> askDevice(reason, then)
            required -> refuse("This device has no screen lock to verify its user with.")
            else -> then(false)
        }
    }

    private fun askDevice(reason: String, then: (Boolean) -> Unit) {
        val callback =
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = then(true)

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = refuse()
            }
        val prompt =
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(getString(R.string.passkey_verify_title))
                .setSubtitle(reason)
                .setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)
                .build()
        BiometricPrompt(this, ContextCompat.getMainExecutor(this), callback).authenticate(prompt)
    }

    protected companion object {
        /**
         * Stands where the client data would be when the browser keeps its own.
         *
         * A browser that hands over only the hash puts its own client data into what the site receives and ignores
         * this, so it says what it is instead of pretending to be the real thing.
         */
        val CLIENT_DATA_KEPT_BY_BROWSER = """{"note":"the browser supplies the client data"}""".toByteArray()
    }
}
