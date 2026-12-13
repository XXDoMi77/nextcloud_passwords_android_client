package com.dominikdomotor.nextcloudpasswords.activities

import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.inspector.WindowInspector
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityOptionsCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.dominikdomotor.nextcloudpasswords.data.AppLock
import com.dominikdomotor.nextcloudpasswords.dataclasses.AppLockKind
import com.dominikdomotor.nextcloudpasswords.managers.StorageManager
import com.dominikdomotor.nextcloudpasswords.managers.UiMessageDuration
import com.dominikdomotor.nextcloudpasswords.managers.UiMessageManager
import com.dominikdomotor.nextcloudpasswords.ui.theme.AppTheme
import com.dominikdomotor.nextcloudpasswords.ui.theme.PaletteGenerator
import com.dominikdomotor.nextcloudpasswords.ui.theme.ThemeApplier
import com.dominikdomotor.nextcloudpasswords.ui.theme.ThemeCache
import com.dominikdomotor.nextcloudpasswords.ui.theme.applySystemBarAppearance
import dagger.hilt.android.AndroidEntryPoint
import jakarta.inject.Inject
import kotlinx.coroutines.launch

@AndroidEntryPoint
abstract class BaseActivity : AppCompatActivity() {
    @Inject lateinit var uiMessageManager: UiMessageManager
    @Inject lateinit var storageManager: StorageManager
    @Inject lateinit var appLock: AppLock
    private var activeToast: Toast? = null

    /** What this activity was actually painted with, so a later divergence can be recognised. */
    private lateinit var appliedTheme: AppTheme

    private var repaintedForTheme = false

    /**
     * Whether this screen shows stored passwords and so waits behind the app lock.
     *
     * Off by default: the sign-in screens have nothing to protect, and the lock screen itself cannot wait for itself.
     */
    protected open val requiresUnlock: Boolean = false

    /** False for a screen opened inside another app's task, where back on the lock screen should give up instead. */
    protected open val lockBackLeavesApp: Boolean = true

    /** True for a screen autofill opens, which does not ask again a moment after autofill was unlocked. */
    protected open val honoursAutofillGrace: Boolean = false

    /**
     * True from asking for the lock screen until its answer arrives.
     *
     * The answer is delivered after `onStart`, so without this the screen coming back from a successful unlock would
     * still find the session closed and ask again. Saved, because the activity can be recreated while the lock screen
     * is on top of it and the answer still arrives afterwards.
     */
    private var lockScreenOpen = false

    private val lockScreen =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            lockScreenOpen = false
            if (result.resultCode == RESULT_OK) {
                appLock.openSession()
                if (honoursAutofillGrace) appLock.startAutofillGrace()
                showWindows()
            } else {
                finish()
            }
        }

    private val contentRoot: View
        get() = findViewById(android.R.id.content)

    /** The dialog windows [hideWindows] blanked, to be shown again once the session is open. */
    private val hiddenDialogs = mutableListOf<View>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lockScreenOpen = savedInstanceState?.getBoolean(STATE_LOCK_SCREEN_OPEN) ?: false

        // The one safe window to re-seed the palette, and the reason this lives in the base class rather than in each
        // activity. It has to be after super.onCreate(), which is where AppCompat resolves night mode and where the
        // splash screen hands over to postSplashScreenTheme, and before any binding is inflated - every widget reads
        // its colours once, at inflation. All four activities extend this, so :autofill_process is covered too.
        appliedTheme = ThemeCache.read(this)
        ThemeApplier.apply(this, appliedTheme)

        // Secure by default: settings load asynchronously, and the window must never be capturable
        // in the window between the activity starting and that load finishing.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)

        // Draw behind the system bars. Not a choice any more - Android 15 enforces edge-to-edge for apps
        // targeting 35+, and on 16 the opt-out attribute is disabled outright - so each screen takes the insets
        // and pads itself. enableEdgeToEdge supersedes setDecorFitsSystemWindows and also makes both bars
        // transparent on versions that still honour a bar colour.
        WindowCompat.enableEdgeToEdge(window)

        // After enableEdgeToEdge, which picks the bar icons from the device theme. The palette is what decides
        // here instead: it can produce a light surface while the phone is in dark mode, and the previous code
        // hardcoded light-on-dark, so white icons ended up on a near-white status bar. In the base class so the
        // login and autofill screens are covered as well.
        applySystemBarAppearance()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                storageManager.settings.collect { settings ->
                    if (settings.allowScreenshots) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    else window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)

                    // With the app lock on, the picture the recent-apps screen keeps of this one would show the
                    // passwords to someone who cannot get past the lock. Screenshots the user takes are their own
                    // business and stay under the setting above.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        setRecentsScreenshotEnabled(settings.appLockKind == AppLockKind.NONE)
                    }

                    // Mirror the theme where the next start can read it synchronously.
                    ThemeCache.write(this@BaseActivity, settings)
                    repaintIfThemeWasProvisional()
                }
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                uiMessageManager.messages.collect { message ->
                    activeToast?.cancel()
                    activeToast =
                        Toast.makeText(
                                this@BaseActivity,
                                message.text,
                                if (message.duration == UiMessageDuration.LONG) Toast.LENGTH_LONG
                                else Toast.LENGTH_SHORT,
                            )
                            .also(Toast::show)
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_LOCK_SCREEN_OPEN, lockScreenOpen)
    }

    override fun onStart() {
        super.onStart()
        if (!requiresUnlock) return
        if (storageManager.isLoaded) {
            enforceLock()
        } else {
            // Whether a lock is set is not known until the settings have been read, so nothing is shown until then.
            contentRoot.visibility = View.INVISIBLE
            lifecycleScope.launch {
                storageManager.load()
                enforceLock()
            }
        }
    }

    /**
     * Blanks this screen the moment it leaves view, if there is a lock to come back to.
     *
     * Coming back, the screen is drawn for a frame or two before the lock screen has covered it, and an open
     * password's details would be readable in that moment. Hidden on the way out, there is nothing to see on the way
     * back in. It is undone in [enforceLock] when the session turns out to be open still, which is the case for a
     * trip to another screen of this app.
     */
    override fun onStop() {
        super.onStop()
        if (requiresUnlock && !isChangingConfigurations && storageManager.isLoaded && appLock.isEnabled) hideWindows()
    }

    /**
     * Hides this screen and the dialogs and sheets it has open.
     *
     * Those are windows of their own and are not hidden with the content. They are found among the process's windows
     * by whose context their content was inflated with, since a dialog is built on the activity that shows it; the
     * lock screen's own window, and other screens', belong to someone else and are left alone.
     */
    private fun hideWindows() {
        contentRoot.visibility = View.INVISIBLE
        for (root in WindowInspector.getGlobalWindowViews()) {
            if (root === window.decorView || root.visibility != View.VISIBLE || !isOwnDialog(root)) continue
            root.visibility = View.INVISIBLE
            hiddenDialogs += root
        }
    }

    private fun showWindows() {
        contentRoot.visibility = View.VISIBLE
        hiddenDialogs.forEach { it.visibility = View.VISIBLE }
        hiddenDialogs.clear()
    }

    private fun isOwnDialog(root: View): Boolean {
        var context = root.findViewById<View>(android.R.id.content)?.context
        while (context is ContextWrapper) {
            if (context === this) return true
            context = context.baseContext
        }
        return false
    }

    /**
     * Hides this screen behind the lock screen while the session is closed.
     *
     * The content is made invisible as well as covered, so nothing of it shows in the moment before the lock screen
     * has drawn, or after it was cancelled and before this screen has finished closing.
     */
    private fun enforceLock() {
        if (!appLock.isLocked || (honoursAutofillGrace && appLock.inAutofillGrace)) {
            if (!lockScreenOpen) showWindows()
            return
        }
        hideWindows()
        if (lockScreenOpen) return
        lockScreenOpen = true
        lockScreen.launch(
            Intent(this, LockActivity::class.java).putExtra(LockActivity.EXTRA_BACK_LEAVES_APP, lockBackLeavesApp),
            ActivityOptionsCompat.makeCustomAnimation(this, 0, 0),
        )
    }

    /**
     * Repaints once if the activity started before the server's colour was known.
     *
     * The first sync after a login is the awkward case: the activity is already on screen by the time the capabilities
     * call comes back, so the app sat in its built-in blue until the user went into the settings and re-applied the
     * colour by hand. If the seed we painted with was the built-in default, the theme we used was provisional and this
     * restart is the app finishing its own start-up rather than interrupting anything.
     *
     * Deliberately not a general "follow the cache" rule. A colour the admin changes mid-session waits for the next
     * start: a recreate while someone is halfway through typing a new password would throw that away. The two guards
     * make this at most one repaint per activity, and only from the provisional state.
     */
    private fun repaintIfThemeWasProvisional() {
        if (repaintedForTheme || appliedTheme.seed != PaletteGenerator.NEXTCLOUD_BLUE) return
        if (ThemeCache.read(this) == appliedTheme) return
        repaintedForTheme = true
        recreate()
    }

    fun showMessage(message: String, duration: UiMessageDuration = UiMessageDuration.SHORT) {
        uiMessageManager.show(message, duration)
    }

    fun showMessage(messageResId: Int, duration: UiMessageDuration = UiMessageDuration.SHORT) {
        uiMessageManager.show(messageResId, duration)
    }

    private companion object {
        const val STATE_LOCK_SCREEN_OPEN = "lockScreenOpen"
    }
}
