package com.dominikdomotor.nextcloudpasswords.activities

import android.content.Intent
import android.os.Bundle
import android.os.CountDownTimer
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import androidx.activity.addCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.data.AppLock
import com.dominikdomotor.nextcloudpasswords.data.PasswordRepository
import com.dominikdomotor.nextcloudpasswords.dataclasses.AppLockKind
import com.dominikdomotor.nextcloudpasswords.data.ApiResult
import com.dominikdomotor.nextcloudpasswords.ui.AppDialog
import com.dominikdomotor.nextcloudpasswords.ui.BiometricGate
import com.dominikdomotor.nextcloudpasswords.ui.reportFailure
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The screen that asks for the app lock's PIN or password.
 *
 * Put on top of whichever screen needs unlocking, rather than drawn inside it, because a screen's dialogs and sheets
 * are windows of their own: something drawn inside the activity would sit underneath a password's open details. It
 * answers with a result and leaves opening the session to whoever started it, since that may be the autofill search
 * in its own process, where this one's memory is not shared.
 */
@AndroidEntryPoint
class LockActivity : BaseActivity() {
    @Inject lateinit var repository: PasswordRepository

    private lateinit var secretLayout: TextInputLayout
    private lateinit var secret: TextInputEditText
    private var checking = false
    private var countdown: CountDownTimer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        setContentView(R.layout.activity_lock)
        padForSystemBarsAndKeyboard()

        secretLayout = findViewById(R.id.lockSecretLayout)
        secret = findViewById(R.id.lockSecret)

        lifecycleScope.launch {
            // Started by a screen that has loaded already; this only matters if the process was restarted under us.
            storageManager.load()
            if (!appLock.isEnabled) return@launch finishUnlocked()
            showFieldFor(appLock.kind)
            if (savedInstanceState == null) offerBiometrics(askNow = true) else offerBiometrics(askNow = false)
            // A lock taken off while this screen is up - by signing out, most likely - leaves nothing to ask for.
            storageManager.settings.first { it.appLockKind == AppLockKind.NONE }
            finishUnlocked()
        }

        secret.setOnEditorActionListener { _, action, event ->
            if (isEnter(action, event)) check()
            // Consumed either way, so a wrong PIN leaves the keyboard up for the next try.
            true
        }
        secret.doAfterTextChanged { if (countdown == null) secretLayout.error = null }
        findViewById<View>(R.id.lockUnlock).setOnClickListener { check() }
        findViewById<View>(R.id.lockForgot).setOnClickListener { confirmSignOut() }

        onBackPressedDispatcher.addCallback(this) {
            if (intent.getBooleanExtra(EXTRA_BACK_LEAVES_APP, true)) {
                // Stays where it is, on top; coming back to the app finds the lock again.
                moveTaskToBack(true)
            } else {
                setResult(RESULT_CANCELED)
                finish()
            }
        }
    }

    override fun onDestroy() {
        countdown?.cancel()
        super.onDestroy()
    }

    private fun showFieldFor(kind: AppLockKind) {
        val isPin = kind == AppLockKind.PIN
        secretLayout.setHint(if (isPin) R.string.app_lock_pin else R.string.app_lock_password)
        // Set before the focus, so the keyboard that comes up is already the right one: a number pad for a PIN.
        secret.inputType =
            if (isPin) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        secret.requestFocus()
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        resumeWaitIfAny()
    }

    private fun offerBiometrics(askNow: Boolean) {
        val gate = BiometricGate.current
        if (!appLock.usesBiometrics || !gate.isAvailable(this)) return
        val ask = {
            gate.authenticate(
                this,
                getString(R.string.app_lock_locked_title),
                getString(if (appLock.kind == AppLockKind.PIN) R.string.app_lock_use_pin else R.string.app_lock_use_password),
            ) {
                finishUnlocked()
            }
        }
        findViewById<View>(R.id.lockBiometrics).apply {
            visibility = View.VISIBLE
            setOnClickListener { ask() }
        }
        if (askNow) ask()
    }

    private fun check() {
        val typed = secret.text?.toString().orEmpty()
        if (checking || typed.isEmpty()) return
        checking = true
        lifecycleScope.launch {
            val attempt = appLock.unlock(typed)
            checking = false
            when (attempt) {
                AppLock.Attempt.Unlocked -> finishUnlocked()
                AppLock.Attempt.Wrong -> {
                    secret.text?.clear()
                    secretLayout.error =
                        getString(
                            if (appLock.kind == AppLockKind.PIN) R.string.app_lock_wrong_pin
                            else R.string.app_lock_wrong_password
                        )
                }
                is AppLock.Attempt.Wait -> {
                    secret.text?.clear()
                    showWait(attempt.untilMillis)
                }
            }
        }
    }

    private fun resumeWaitIfAny() {
        val until = storageManager.settings.value.appLockRetryAtMillis
        if (until > System.currentTimeMillis()) showWait(until)
    }

    /** Counts the wait down in the field's error line, and keeps the field shut until it is over. */
    private fun showWait(untilMillis: Long) {
        countdown?.cancel()
        secret.isEnabled = false
        countdown =
            object : CountDownTimer(untilMillis - System.currentTimeMillis(), 1_000) {
                    override fun onTick(remaining: Long) {
                        val seconds = ((remaining + 999) / 1_000).toInt()
                        secretLayout.error =
                            resources.getQuantityString(R.plurals.app_lock_try_again_in, seconds, seconds)
                    }

                    override fun onFinish() {
                        countdown = null
                        secretLayout.error = null
                        secret.isEnabled = true
                        secret.requestFocus()
                    }
                }
                .start()
    }

    /**
     * The way out for someone who has forgotten the secret: sign out, which wipes everything on the device.
     *
     * Not a way around the lock. Nothing is shown first, and what is removed is this device's copy; the passwords are
     * on the server and come back with the next sign-in.
     */
    private fun confirmSignOut() {
        AppDialog(this)
            .title(R.string.app_lock_forgot)
            .message(R.string.app_lock_forgot_explanation)
            .button(R.string.cancel)
            .button(R.string.logout, destructive = true) {
                lifecycleScope.launch {
                    when (val result = repository.logout()) {
                        is ApiResult.Success -> {
                            startActivity(
                                Intent(this@LockActivity, EnterServerURLActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                            )
                            finish()
                        }
                        is ApiResult.Failure -> result.reportFailure(uiMessageManager)
                    }
                }
            }
            .showCompact()
    }

    private fun finishUnlocked() {
        setResult(RESULT_OK)
        finish()
        // The screen underneath is the one the user asked for; it should simply be there, not slide in.
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }

    private fun padForSystemBarsAndKeyboard() {
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.lockRoot)) { view, insets ->
            val bars =
                insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or
                        WindowInsetsCompat.Type.displayCutout() or
                        WindowInsetsCompat.Type.ime()
                )
            view.updatePadding(left = bars.left, top = bars.top, right = bars.right, bottom = bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    companion object {
        /**
         * Whether an editor action is the user pressing Enter: the keyboard's own key, or the one on a real keyboard.
         *
         * A real keyboard reports no action at all, only the key going down and coming up, so only the first counts.
         */
        fun isEnter(action: Int, event: KeyEvent?): Boolean =
            action == EditorInfo.IME_ACTION_DONE ||
                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)

        /** False when the screen underneath belongs to another app's task, where back should cancel instead. */
        const val EXTRA_BACK_LEAVES_APP = "backLeavesApp"
    }
}
