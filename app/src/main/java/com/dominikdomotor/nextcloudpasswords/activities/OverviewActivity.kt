package com.dominikdomotor.nextcloudpasswords.activities

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.MotionEvent
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import androidx.activity.OnBackPressedCallback
import androidx.activity.BackEventCompat
import androidx.activity.addCallback
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.databinding.ActivityOverviewBinding
import com.dominikdomotor.nextcloudpasswords.fragments.BackHandler
import com.dominikdomotor.nextcloudpasswords.fragments.folders.FoldersFragment
import com.dominikdomotor.nextcloudpasswords.fragments.passwords.PasswordsFragment
import com.dominikdomotor.nextcloudpasswords.fragments.settings.SettingsFragment
import com.dominikdomotor.nextcloudpasswords.managers.E2eSessionResult
import com.dominikdomotor.nextcloudpasswords.ui.AppDialog
import com.dominikdomotor.nextcloudpasswords.ui.ConfettiView
import com.dominikdomotor.nextcloudpasswords.ui.Donation
import com.dominikdomotor.nextcloudpasswords.ui.TabIndicator
import com.dominikdomotor.nextcloudpasswords.ui.TabSwipe
import com.dominikdomotor.nextcloudpasswords.ui.theme.applySystemBarAppearance
import com.dominikdomotor.nextcloudpasswords.ui.theme.themeColor
import com.google.android.material.R as MaterialR
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@AndroidEntryPoint
class OverviewActivity : BaseActivity() {
    override val requiresUnlock = true

    private lateinit var binding: ActivityOverviewBinding
    private val viewModel: OverviewViewModel by viewModels()

    private var e2eDialog: AppDialog? = null
    private var exitDialog: AppDialog? = null
    private var selectedTabId = R.id.navigation_passwords

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { !viewModel.loaded.value }
        super.onCreate(savedInstanceState)

        binding = ActivityOverviewBinding.inflate(layoutInflater)
        supportActionBar?.hide()
        applyWindowInsets()
        applySystemBars()
        setContentView(binding.root)

        setUpTabs(savedInstanceState)
        setUpBackNavigation()
        observeViewModel()
        thankForDonation(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        thankForDonation(intent)
    }

    /** Shown once per return from the donation page; the mark is removed so a rotation does not repeat it. */
    internal fun thankForDonation(intent: Intent?) {
        if (intent?.getBooleanExtra(Donation.EXTRA_THANKS, false) != true) return
        intent.removeExtra(Donation.EXTRA_THANKS)
        // The paper falls for as long as the thanks are up.
        val confetti = ConfettiView.celebrate(this)
        AppDialog(this)
            .title(R.string.donation_thanks_title)
            .message(R.string.donation_thanks_message)
            .button(R.string.close)
            .onDismiss { confetti?.stop() }
            .showCompact()
    }

    /**
     * Single owner of the back gesture: the visible tab gets first refusal, then back returns to the password list, and
     * only from there does it leave the app.
     */
    private fun setUpBackNavigation() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                /** Whether this gesture is being shown as the move back to the password list. */
                private var previewing = false

                override fun handleOnBackStarted(backEvent: BackEventCompat) {
                    val steps = TAB_ORDER.indexOf(R.id.navigation_passwords) - TAB_ORDER.indexOf(selectedTabId)
                    previewing = abs(steps) == 1 && visibleTab()?.handlesBack != true && tabSwipe.beginPreview(steps)
                }

                override fun handleOnBackProgressed(backEvent: BackEventCompat) {
                    if (previewing) tabSwipe.preview(backEvent.progress)
                }

                override fun handleOnBackCancelled() {
                    if (previewing) tabSwipe.endPreview(committed = false)
                    previewing = false
                }

                override fun handleOnBackPressed() {
                    if (previewing) {
                        previewing = false
                        tabSwipe.endPreview(committed = true)
                        return
                    }
                    if (visibleTab()?.handleBack() == true) return

                    if (selectedTabId != R.id.navigation_passwords) {
                        binding.navView.selectedItemId = R.id.navigation_passwords
                        return
                    }

                    confirmExit()
                }
            },
        )
    }

    private fun visibleTab(): BackHandler? =
        supportFragmentManager.findFragmentByTag(tagFor(selectedTabId)) as? BackHandler

    /** Leaving a password manager by accident is annoying, so back from the list asks first. */
    private fun confirmExit() {
        if (exitDialog?.isShowing == true) return
        exitDialog =
            AppDialog(this)
                .message(R.string.exit_app_confirmation)
                .button(R.string.cancel)
                .button(R.string.yes, destructive = true) { finish() }
                .onDismiss { exitDialog = null }
                .showCompact()
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    // Only redirect once the store has actually been read, or a cold start would
                    // bounce to the login screen before the saved session is known.
                    viewModel.loaded.collect { loaded -> if (loaded && viewModel.isSignedOut()) goToLogin() }
                }
                launch {
                    viewModel.signedOut.collect { signedOut ->
                        if (signedOut && viewModel.loaded.value && viewModel.isSignedOut()) goToLogin()
                    }
                }
                launch {
                    viewModel.loaded.first { it }
                    offerForgottenLogin()
                }
                launch {
                    viewModel.settingsChoice.collect { asked ->
                        if (asked && settingsDialog?.isShowing != true) askWhichSettings()
                    }
                }
                launch {
                    viewModel.passphraseRequired.collect { required ->
                        if (required && e2eDialog?.isShowing != true) showE2ePassphraseDialog()
                    }
                }
            }
        }
    }

    private var settingsDialog: AppDialog? = null

    /**
     * Asked once, when a device that already has settings of its own first meets an account that has some stored.
     * Closing it without an answer changes nothing on either side, and it is asked again the next time the app starts.
     */
    private fun askWhichSettings() {
        settingsDialog =
            AppDialog(this)
                .title(R.string.settings_choice_title)
                .message(
                    // Which settings the choice is about, by the names they have on the settings screen.
                    getString(R.string.settings_choice_message) +
                        viewModel
                            .settingsInQuestion()
                            .mapNotNull(SETTING_NAMES::get)
                            .distinct()
                            .joinToString("", prefix = "\n") { "\n\u2022 " + getString(it) }
                )
                .button(R.string.settings_choice_device) { viewModel.chooseSettings(fromServer = false) }
                .button(R.string.settings_choice_server) { viewModel.chooseSettings(fromServer = true) }
                .onDismiss { settingsDialog = null }
                .showCompact()
    }

    private fun goToLogin() {
        startActivity(Intent(this, EnterServerURLActivity::class.java))
        finish()
    }

    private fun applyWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.updatePadding(left = bars.left, top = bars.top, right = bars.right, bottom = 0)
            // The gesture bar is transparent, so the strip it occupies is painted by whatever sits behind it - and
            // that is the bottom navigation. Giving the inset to the root instead ended the navigation bar above the
            // strip and left the window background showing through below it: two tones with a seam between them.
            binding.navView.updatePadding(bottom = bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    /**
     * The two bars can sit on different tones, so each decides its own icon colour.
     *
     * The status bar is over the window surface; the gesture bar is over the bottom navigation, which has a colour of
     * its own because no Material role suits it in all three modes. A single decision for both - which is what
     * reading the night mode amounted to - got one of them wrong whenever a seed made those two tones fall on opposite
     * sides of readable. The attribute named here is the one `activity_overview.xml` paints, so the two cannot drift.
     */
    private fun applySystemBars() {
        applySystemBarAppearance(
            statusBarBackground = themeColor(MaterialR.attr.colorSurface),
            navigationBarBackground = themeColor(R.attr.colorNavigationBar),
        )
    }

    /** Keeps all three tabs alive and swaps visibility, so each keeps its scroll and search state. */
    private fun setUpTabs(savedInstanceState: Bundle?) {
        val fragments =
            mapOf(
                R.id.navigation_folders to (supportFragmentManager.findFragmentByTag(FOLDERS_TAG) ?: FoldersFragment()),
                R.id.navigation_passwords to
                    (supportFragmentManager.findFragmentByTag(PASSWORDS_TAG) ?: PasswordsFragment()),
                R.id.navigation_settings to
                    (supportFragmentManager.findFragmentByTag(SETTINGS_TAG) ?: SettingsFragment()),
            )
        selectedTabId = savedInstanceState?.getInt(SELECTED_TAB_KEY) ?: R.id.navigation_passwords

        supportFragmentManager
            .beginTransaction()
            .apply {
                fragments.forEach { (itemId, fragment) ->
                    if (!fragment.isAdded) add(R.id.nav_host_fragment_activity_overview, fragment, tagFor(itemId))
                    applyVisibility(fragment, itemId == selectedTabId)
                }
            }
            .commitNow()

        binding.navView.menu.findItem(selectedTabId).isChecked = true
        tabIndicator = TabIndicator(binding.navView).also { it.moveTo(TAB_ORDER.indexOf(selectedTabId), animate = false) }
        binding.navView.setOnItemSelectedListener { item ->
            if (item.itemId != selectedTabId) {
                // Tabs slide in the direction of travel, so moving right feels like moving right.
                val forwards = TAB_ORDER.indexOf(item.itemId) > TAB_ORDER.indexOf(selectedTabId)
                val transaction = supportFragmentManager.beginTransaction()
                if (!tabChangeIsAlreadyOnScreen) {
                    transaction.setCustomAnimations(
                        if (forwards) R.anim.slide_in_from_end else R.anim.slide_in_from_start,
                        if (forwards) R.anim.slide_out_to_start else R.anim.slide_out_to_end,
                    )
                }
                transaction.apply { fragments.forEach { (id, f) -> applyVisibility(f, id == item.itemId) } }
                // At once after a drag: the views are let go of straight afterwards, and a change that only
                // happened a frame later would show the old tab back in its place for that frame.
                if (tabChangeIsAlreadyOnScreen) transaction.commitNow() else transaction.commit()
                selectedTabId = item.itemId
                // After a drag the pill is already there, having come along with the finger.
                tabIndicator?.moveTo(TAB_ORDER.indexOf(item.itemId), animate = !tabChangeIsAlreadyOnScreen)
            }
            // Also on a re-tap of the current tab: someone who cleared the offline copy and comes back to an empty
            // list will press the tab again before they think to pull.
            if (item.itemId == R.id.navigation_passwords) viewModel.syncIfCacheEmpty()
            true
        }
    }

    /** Dragging sideways between the tabs; see [TabSwipe]. Made on first touch, once the layout is there. */
    private val tabSwipe by lazy {
        TabSwipe(
            host = binding.navHostFragmentActivityOverview,
            current = { supportFragmentManager.findFragmentByTag(tagFor(selectedTabId))?.view },
            neighbour = { steps ->
                TAB_ORDER.getOrNull(TAB_ORDER.indexOf(selectedTabId) + steps)?.let {
                    supportFragmentManager.findFragmentByTag(tagFor(it))?.view
                }
            },
            commit = { steps ->
                TAB_ORDER.getOrNull(TAB_ORDER.indexOf(selectedTabId) + steps)?.let { target ->
                    // The drag has already brought the tab in; the bar's own slide on top of that would play it
                    // a second time.
                    tabChangeIsAlreadyOnScreen = true
                    binding.navView.selectedItemId = target
                    tabChangeIsAlreadyOnScreen = false
                }
            },
            progress = { steps, fraction ->
                tabIndicator?.position = TAB_ORDER.indexOf(selectedTabId) + steps * fraction
            },
        )
    }

    private var tabChangeIsAlreadyOnScreen = false

    /** The pill under the selected tab; see [TabIndicator]. */
    private var tabIndicator: TabIndicator? = null

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (tabSwipe.onTouch(event) { cancel -> super.dispatchTouchEvent(cancel) }) return true
        return super.dispatchTouchEvent(event)
    }

    private fun androidx.fragment.app.FragmentTransaction.applyVisibility(fragment: Fragment, visible: Boolean) {
        if (visible) {
            show(fragment)
            setMaxLifecycle(fragment, Lifecycle.State.RESUMED)
        } else {
            hide(fragment)
            setMaxLifecycle(fragment, Lifecycle.State.STARTED)
        }
    }

    private fun tagFor(itemId: Int) =
        when (itemId) {
            R.id.navigation_folders -> FOLDERS_TAG
            R.id.navigation_settings -> SETTINGS_TAG
            else -> PASSWORDS_TAG
        }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(SELECTED_TAB_KEY, selectedTabId)
        super.onSaveInstanceState(outState)
    }

    /**
     * Offers a login that autofill captured but never got to show.
     *
     * Each time the app comes forward, until it is reviewed or discarded: closing the question any other way leaves
     * the login where it is, because throwing a password away should take a deliberate press.
     */
    private fun offerForgottenLogin() {
        if (forgottenLoginDialog?.isShowing == true) return
        val login = viewModel.forgottenLogin() ?: return
        forgottenLoginDialog =
            AppDialog(this)
                .title(R.string.unsaved_login)
                .message(getString(R.string.unsaved_login_explanation, login.label))
                .button(R.string.discard, destructive = true) { viewModel.discardForgottenLogin() }
                .button(R.string.review) { startActivity(Intent(this, SavePasswordActivity::class.java)) }
                .also { it.showCompact() }
    }

    private var forgottenLoginDialog: AppDialog? = null

    private fun showE2ePassphraseDialog() {
        val padding = (DIALOG_PADDING_DP * resources.displayMetrics.density).toInt()
        val content =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(padding, padding / 2, padding, 0)
            }
        // The string existed but nothing displayed it, so the one consequence worth knowing - that repeated wrong
        // attempts can cost the user this app's login - was never actually said.
        val explanation =
            TextView(this).apply {
                setText(R.string.e2e_unlock_description)
                setPadding(0, 0, 0, padding / 2)
            }
        val passphraseInput =
            EditText(this).apply {
                hint = getString(R.string.e2e_passphrase)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
        val storePassphrase =
            CheckBox(this).apply {
                text = getString(R.string.store_e2e_passphrase)
                isChecked = storageManager.settings.value.e2ePassphrase.isNotEmpty()
            }
        content.addView(explanation)
        content.addView(passphraseInput)
        content.addView(storePassphrase)

        val dialog = AppDialog(this)
        var unlocking = false
        dialog
            .title(R.string.e2e_unlock_required)
            .scrollingContent(content)
            .button(R.string.cancel) { viewModel.dismissPassphrasePrompt() }
            // Stays open on a wrong passphrase so the error lands on the field the user is looking at.
            .button(R.string.unlock, dismissOnClick = false) {
                if (unlocking) return@button
                passphraseInput.error = null
                unlocking = true
                viewModel.unlock(passphraseInput.text.toString(), storePassphrase.isChecked) { result ->
                    unlocking = false
                    when (result) {
                        E2eSessionResult.READY -> dialog.dismiss()
                        E2eSessionResult.INVALID_PASSPHRASE ->
                            passphraseInput.error = getString(R.string.invalid_e2e_passphrase)
                        E2eSessionResult.UNSUPPORTED_CHALLENGE ->
                            passphraseInput.error = getString(R.string.unsupported_e2e_challenge)
                        else -> passphraseInput.error = getString(R.string.something_went_wrong_try_again)
                    }
                }
            }
            .onDismiss { e2eDialog = null }
            .showCompact()
        e2eDialog = dialog
    }

    private companion object {
        /** What each shared setting is called on the settings screen; several belong to one row there. */
        val SETTING_NAMES =
            mapOf(
                "passwordLength" to R.string.password_length,
                "includeSymbols" to R.string.include_symbols,
                "includedSymbolCharacters" to R.string.included_symbol_characters,
                "excludeSimilarCharacters" to R.string.exclude_similar_characters,
                "similarCharacters" to R.string.similar_characters,
                "expandBottomSheet" to R.string.expand_bottom_sheet,
                "animateSearchResults" to R.string.animate_search_results,
                "showCounts" to R.string.show_counts,
                "tagPasskeys" to R.string.tag_passkeys,
                "floatingSearchButton" to R.string.floating_search,
                "passwordViews" to R.string.password_views,
                "defaultPasswordView" to R.string.password_views,
                "passwordViewsAtTop" to R.string.password_views,
                "rememberPasswordView" to R.string.password_views,
                "inlineAutofillSuggestions" to R.string.inline_autofill_suggestions,
                "autofillManualFallback" to R.string.manual_autofill_fallback,
                "autofillMatchRelatedSites" to R.string.autofill_related_sites,
                "autofillUsernameWords" to R.string.autofill_hint_words,
                "autofillPasswordWords" to R.string.autofill_hint_words,
                "autofillBlockedApps" to R.string.autofill_blocked_apps,
                "allowScreenshots" to R.string.allow_screenshots,
                "hidePasswords" to R.string.hide_passwords,
                "clearClipboard" to R.string.clear_clipboard,
                "clipboardClearSeconds" to R.string.clipboard_delay,
                "accentColorOverride" to R.string.accent_colour,
                "themeSeedSource" to R.string.theme_setting,
                "themeMode" to R.string.theme_setting,
                "tintedText" to R.string.tinted_text,
            )

        /** Left to right as the bottom bar shows them, which is what decides the slide direction. */
        val TAB_ORDER = listOf(R.id.navigation_folders, R.id.navigation_passwords, R.id.navigation_settings)

        const val SELECTED_TAB_KEY = "selected_tab"
        const val FOLDERS_TAG = "overview_folders"
        const val PASSWORDS_TAG = "overview_passwords"
        const val SETTINGS_TAG = "overview_settings"
        const val DIALOG_PADDING_DP = 20
    }
}
