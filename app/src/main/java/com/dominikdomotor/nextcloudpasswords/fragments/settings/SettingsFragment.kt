package com.dominikdomotor.nextcloudpasswords.fragments.settings

import com.dominikdomotor.nextcloudpasswords.data.ApiResult
import android.os.Build
import javax.inject.Inject
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.inputmethod.InputMethodManager
import androidx.core.view.doOnPreDraw
import com.dominikdomotor.nextcloudpasswords.fragments.BackHandler
import com.dominikdomotor.nextcloudpasswords.ui.fadeInAsReplacement
import android.provider.Settings as AndroidSettings
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.SwitchCompat
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.net.toUri
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.activities.AutofillInspectorActivity
import com.dominikdomotor.nextcloudpasswords.autofill.debug.AutofillCaptureStore
import com.dominikdomotor.nextcloudpasswords.activities.EnterServerURLActivity
import com.dominikdomotor.nextcloudpasswords.data.AccentColor
import com.dominikdomotor.nextcloudpasswords.dataclasses.AppLockKind
import com.dominikdomotor.nextcloudpasswords.dataclasses.Settings
import com.dominikdomotor.nextcloudpasswords.dataclasses.ThemeSeedSource
import com.dominikdomotor.nextcloudpasswords.data.PasswordViews
import com.dominikdomotor.nextcloudpasswords.dataclasses.PasswordView
import com.dominikdomotor.nextcloudpasswords.ui.label
import com.dominikdomotor.nextcloudpasswords.ui.AppDialog
import com.dominikdomotor.nextcloudpasswords.ui.Donation
import com.dominikdomotor.nextcloudpasswords.ui.BiometricGate
import com.dominikdomotor.nextcloudpasswords.ui.theme.ThemeApplier
import com.dominikdomotor.nextcloudpasswords.ui.theme.ThemeCache
import com.google.android.material.textfield.TextInputLayout
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

@AndroidEntryPoint
class SettingsFragment : Fragment(), BackHandler {

    private val viewModel: SettingsViewModel by viewModels()

    private var search: SettingsSearch? = null

    /** True while the search field is pinned above the list in place of the button in it. */
    private var searching = false

    /** Guards the switch/field listeners while state from the view model is being applied. */
    private var applyingState = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? =
        inflater.inflate(R.layout.fragment_settings, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setUpAutofillSection(view)
        setUpPasswordGenerationSection(view)
        setUpSecuritySection(view)
        setUpSearch(view, savedInstanceState?.getBoolean(STATE_SEARCHING) == true)

        view.findViewById<ConstraintLayout>(R.id.clearOfflinePasswordCacheSetting).setOnClickListener {
            AppDialog(requireActivity())
                .title(R.string.clear_offline_storage)
                .message(R.string.clear_offline_storage_confirmation)
                .button(R.string.cancel)
                .button(R.string.clear, destructive = true) { viewModel.clearCaches() }
                .showCompact()
        }
        view.findViewById<ConstraintLayout>(R.id.donateSetting).setOnClickListener { openDonationPage() }
        setUpPasskeyTagging(view)
        view.bindSwitchRow(R.id.syncSettingsSettingSwitch) { on -> viewModel.setSettingsSync(on) }
        view.findViewById<ConstraintLayout>(R.id.resetSettingsSetting).setOnClickListener {
            val shared = viewModel.settings.value.syncSettings
            AppDialog(requireActivity())
                .title(R.string.reset_settings)
                .message(if (shared) R.string.reset_settings_message_shared else R.string.reset_settings_message)
                .button(R.string.cancel)
                .button(R.string.reset_settings_confirm, destructive = true) { viewModel.resetSettings() }
                .showCompact()
        }
        view.findViewById<ConstraintLayout>(R.id.logoutSetting).setOnClickListener { confirmLogout() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.settings.collect { render(view, it) } }
                launch {
                    viewModel.totals.collect { (passwords, folders) ->
                        view.findViewById<TextView>(R.id.accountCounts).text =
                            getString(
                                R.string.counts_joined,
                                resources.getQuantityString(R.plurals.password_count, passwords, passwords),
                                resources.getQuantityString(R.plurals.folder_count, folders, folders),
                            )
                    }
                }
            }
        }
    }

    /**
     * Pushes view-model state into the widgets.
     *
     * The screen used to read settings once in `onViewCreated`, so a change made elsewhere (an E2E unlock storing the
     * passphrase, say) was not reflected until the fragment was recreated.
     */
    private fun render(view: View, settings: Settings) {
        applyingState = true

        view.findViewById<SwitchCompat>(R.id.inlineAutofillSuggestionsSettingSwitch).isChecked =
            settings.inlineAutofillSuggestions
        view.findViewById<SwitchCompat>(R.id.manualAutofillFallbackSettingSwitch).isChecked =
            settings.autofillManualFallback
        view.findViewById<SwitchCompat>(R.id.relatedSitesAutofillSettingSwitch).isChecked =
            settings.autofillMatchRelatedSites
        view.findViewById<SwitchCompat>(R.id.expandBottomSheetSettingSwitch).isChecked = settings.expandBottomSheet
        view.findViewById<SwitchCompat>(R.id.animateSearchResultsSettingSwitch).isChecked =
            settings.animateSearchResults
        view.findViewById<SwitchCompat>(R.id.showCountsSettingSwitch).isChecked = settings.showCounts
        view.findViewById<SwitchCompat>(R.id.tagPasskeysSettingSwitch).isChecked = settings.tagPasskeys
        view.findViewById<SwitchCompat>(R.id.syncSettingsSettingSwitch).isChecked = settings.syncSettings
        view.findViewById<SwitchCompat>(R.id.excludeSimilarCharactersSettingSwitch).isChecked =
            settings.excludeSimilarCharacters
        view.findViewById<SwitchCompat>(R.id.allowScreenshotsSettingSwitch).isChecked = settings.allowScreenshots
        view.findViewById<SwitchCompat>(R.id.hidePasswordsSettingSwitch).isChecked = settings.hidePasswords
        view.findViewById<SwitchCompat>(R.id.floatingSearchSettingSwitch).isChecked = settings.floatingSearchButton
        view.findViewById<TextView>(R.id.passwordViewsSettingDescription).text = passwordViewsSummary(settings)
        view.findViewById<SwitchCompat>(R.id.tintedTextSettingSwitch).isChecked = settings.tintedText
        view.findViewById<SwitchCompat>(R.id.clearClipboardSettingSwitch).isChecked = settings.clearClipboard

        view.setTextIfChanged(R.id.passwordLengthSettingNumber, settings.passwordLength.toString())
        view.setTextIfChanged(R.id.clipboardSecondsSettingNumber, settings.clipboardClearSeconds.toString())
        view.setTextIfChanged(R.id.includeSymbolsSettingNumber, settings.includedSymbolsQuantity.toString())
        view.setTextIfChanged(R.id.includedSymbolCharacters, settings.includedSymbols)
        view.setTextIfChanged(R.id.similarCharacters, settings.similarCharacters)

        // The list only means anything while the exclusion is switched on.
        view.findViewById<TextInputLayout>(R.id.similarCharactersLayout).apply {
            isEnabled = settings.excludeSimilarCharacters
            alpha = if (settings.excludeSimilarCharacters) 1f else DISABLED_ALPHA
        }

        // Nothing to forget when none is stored, so the row states that instead of offering the action.
        val accent = AccentColor.of(settings)
        view.findViewById<View>(R.id.accentColourSwatch).background =
            GradientDrawable().apply {
                setColor(accent)
                cornerRadius = resources.getDimension(R.dimen.radius_item)
            }
        view
            .findViewById<TextView>(R.id.accentColourSettingDescription)
            .setText(
                if (AccentColor.isServerColour(settings)) R.string.accent_colour_from_server
                else R.string.accent_colour_custom
            )

        val (modeLabel, sourceLabel) = AppearanceDialog.summaryFor(settings.themeMode, settings.themeSeedSource)
        view.findViewById<TextView>(R.id.appearanceSettingDescription).text =
            getString(R.string.theme_setting_description, getString(modeLabel), getString(sourceLabel))

        view.findViewById<TextView>(R.id.languageSettingDescription).text =
            LanguageDialog.chosen()?.name ?: getString(R.string.appearance_mode_system)

        val lockOn = settings.appLockKind != AppLockKind.NONE
        view
            .findViewById<TextView>(R.id.appLockSettingDescription)
            .setText(
                when (settings.appLockKind) {
                    AppLockKind.NONE -> R.string.app_lock_description_off
                    AppLockKind.PIN -> R.string.app_lock_description_pin
                    AppLockKind.PASSWORD -> R.string.app_lock_description_password
                }
            )
        view.findViewById<SwitchCompat>(R.id.appLockBiometricsSettingSwitch).isChecked =
            lockOn && settings.appLockBiometrics
        // Dimmed rather than disabled while there is no lock: a tap then says what is missing instead of doing nothing.
        view.findViewById<View>(R.id.appLockBiometricsSetting).alpha = if (lockOn) 1f else DISABLED_ALPHA

        val stored = settings.e2ePassphrase.isNotEmpty()
        view
            .findViewById<TextView>(R.id.storedE2ePassphraseDescription)
            .setText(if (stored) R.string.forget_stored_e2e_passphrase else R.string.no_e2e_passphrase_stored)
        view.findViewById<ConstraintLayout>(R.id.storedE2ePassphraseSetting).apply {
            isEnabled = stored
            alpha = if (stored) 1f else DISABLED_ALPHA
        }

        applyingState = false

        // A change can show or hide a row - the Chrome walkthrough goes away once Chrome has asked - so the filter is
        // worked out again over the rows as they are now.
        if (searching) search?.apply(view.findViewById<EditText>(R.id.settingsSearch).text?.toString().orEmpty())
    }

    private fun setUpAutofillSection(view: View) {
        view.findViewById<ConstraintLayout>(R.id.openAutofillOptionsSetting).setOnClickListener {
            val intent =
                Intent(AndroidSettings.ACTION_REQUEST_SET_AUTOFILL_SERVICE)
                    .setData("package:${requireContext().packageName}".toUri())
            runCatching { startActivity(intent) }
        }
        view.bindSwitch(R.id.inlineAutofillSuggestionsSettingSwitch) { s, on -> s.inlineAutofillSuggestions = on }
        view.bindSwitch(R.id.manualAutofillFallbackSettingSwitch) { s, on -> s.autofillManualFallback = on }
        view.bindSwitch(R.id.relatedSitesAutofillSettingSwitch) { s, on -> s.autofillMatchRelatedSites = on }
        view.findViewById<ConstraintLayout>(R.id.autofillBlockedAppsSetting).setOnClickListener {
            showBlockedAppsDialog()
        }
        view.findViewById<ConstraintLayout>(R.id.autofillRememberedSetting).setOnClickListener {
            showRememberedDialog()
        }
        view.findViewById<ConstraintLayout>(R.id.autofillHintWordsSetting).setOnClickListener { showHintWordsDialog() }
        setUpChromeAutofillRow(view)
        setUpEdgeAutofillNote(view)

        // Debug builds only. `enabled` is a compile time constant, so the row, the activity it opens and the capture
        // machinery behind it are all removed from the shipped app.
        if (AutofillCaptureStore.enabled) {
            view.findViewById<ConstraintLayout>(R.id.autofillInspectorSetting).apply {
                visibility = View.VISIBLE
                setOnClickListener { startActivity(Intent(requireContext(), AutofillInspectorActivity::class.java)) }
            }
        }
    }

    /**
     * The Chrome walkthrough, shown only to the people it applies to.
     *
     * Hidden when Chrome is not installed, and once Chrome has actually sent a fill request - at that point the opt-in
     * has been made and repeating the instructions would be noise. Until then the row carries a warning line, because
     * the failure it describes is completely silent: Chrome simply never asks, and nothing in the app can notice.
     */
    private fun setUpChromeAutofillRow(view: View) {
        val row = view.findViewById<ConstraintLayout>(R.id.chromeAutofillSetting)
        if (!ChromeAutofillDialog.chromeIsInstalled(requireContext())) {
            row.visibility = View.GONE
            return
        }
        row.setOnClickListener { ChromeAutofillDialog.show(requireActivity()) }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.settings.collect { settings ->
                    val description = view.findViewById<TextView>(R.id.chromeAutofillSettingDescription)
                    description.setText(
                        if (settings.autofillSeenChrome) R.string.chrome_autofill_setup_description
                        else R.string.chrome_autofill_setup_action_needed
                    )
                }
            }
        }
    }

    /**
     * A note for people who use Edge, and only for them.
     *
     * Edge sometimes does not ask for suggestions until it has been left and come back to. That is Edge's doing and
     * nothing here can change it - its own switch for other autofill services does not stay on - so the one useful
     * thing is to say what gets the suggestions to appear.
     */
    private fun setUpEdgeAutofillNote(view: View) {
        val installed = runCatching { requireContext().packageManager.getPackageInfo(EDGE_PACKAGE, 0) }.isSuccess
        view.findViewById<View>(R.id.edgeAutofillSetting).visibility = if (installed) View.VISIBLE else View.GONE
    }

    private fun showHintWordsDialog() {
        val settings = viewModel.settings.value
        AutofillHintWordsDialog.show(
            requireActivity(),
            settings.autofillUsernameWords,
            settings.autofillPasswordWords,
        ) { username, password ->
            viewModel.updateHintWords(username, password)
        }
    }

    private fun setUpPasswordGenerationSection(view: View) {
        bindNumberSelector(
            number = view.findViewById(R.id.passwordLengthSettingNumber),
            remove = view.findViewById(R.id.passwordLengthSettingRemove),
            add = view.findViewById(R.id.passwordLengthSettingAdd),
            min = MIN_PASSWORD_LENGTH,
        ) { value ->
            viewModel.update { it.passwordLength = value }
        }

        bindNumberSelector(
            number = view.findViewById(R.id.includeSymbolsSettingNumber),
            remove = view.findViewById(R.id.includeSymbolsSettingRemove),
            add = view.findViewById(R.id.includeSymbolsSettingAdd),
            min = 0,
        ) { value ->
            viewModel.update { it.includedSymbolsQuantity = value }
        }

        bindCharacterList(
            layout = view.findViewById(R.id.includedSymbolCharactersLayout),
            field = view.findViewById(R.id.includedSymbolCharacters),
            default = Settings.DEFAULT_SYMBOLS,
        ) { value ->
            viewModel.update { it.includedSymbols = value }
        }

        bindCharacterList(
            layout = view.findViewById(R.id.similarCharactersLayout),
            field = view.findViewById(R.id.similarCharacters),
            default = Settings.DEFAULT_SIMILAR_CHARACTERS,
        ) { value ->
            viewModel.update { it.similarCharacters = value }
        }

        view.bindSwitch(R.id.excludeSimilarCharactersSettingSwitch) { s, on -> s.excludeSimilarCharacters = on }
        view.findViewById<ConstraintLayout>(R.id.accentColourSetting).setOnClickListener { showAccentColourDialog() }
        view.findViewById<ConstraintLayout>(R.id.appearanceSetting).setOnClickListener { showAppearanceDialog() }
        view.findViewById<ConstraintLayout>(R.id.languageSetting).setOnClickListener {
            LanguageDialog.show(requireActivity())
        }

        // Not bindSwitch: this one regenerates the palette and restarts the activity, which a plain settings write
        // does not do.
        view.bindSwitchRow(R.id.tintedTextSettingSwitch) { enabled -> applyAppearance { it.tintedText = enabled } }
        view.bindSwitch(R.id.expandBottomSheetSettingSwitch) { s, on -> s.expandBottomSheet = on }
        view.bindSwitch(R.id.animateSearchResultsSettingSwitch) { s, on -> s.animateSearchResults = on }
        view.bindSwitch(R.id.showCountsSettingSwitch) { s, on -> s.showCounts = on }
    }

    /**
     * The switch for the passkey tag asks first, either way: it changes entries on the server, for every device.
     *
     * The switch goes back to where it was unless the change is confirmed, so it never shows what was not done.
     */
    private fun setUpPasskeyTagging(view: View) {
        val switch = view.findViewById<SwitchCompat>(R.id.tagPasskeysSettingSwitch)
        view.bindSwitchRow(R.id.tagPasskeysSettingSwitch) { on ->
            var confirmed = false
            AppDialog(requireActivity())
                .title(if (on) R.string.tag_passkeys_on_title else R.string.tag_passkeys_off_title)
                .message(if (on) R.string.tag_passkeys_on_message else R.string.tag_passkeys_off_message)
                .button(R.string.cancel)
                .button(if (on) R.string.tag_passkeys_on_confirm else R.string.tag_passkeys_off_confirm, destructive = !on) {
                    confirmed = true
                    viewModel.setPasskeyTagging(on)
                }
                .onDismiss { if (!confirmed) switch.isChecked = viewModel.settings.value.tagPasskeys }
                .showCompact()
        }
    }

    private fun setUpSecuritySection(view: View) {
        view.findViewById<ConstraintLayout>(R.id.appLockSetting).setOnClickListener { showAppLockDialog() }
        val biometrics = view.findViewById<SwitchCompat>(R.id.appLockBiometricsSettingSwitch)
        view.bindSwitchRow(R.id.appLockBiometricsSettingSwitch) { enabled ->
            val refusal =
                when {
                    !enabled -> null
                    !viewModel.appLock.isEnabled -> R.string.app_lock_biometrics_needs_lock
                    !BiometricGate.current.isAvailable(requireContext()) -> R.string.app_lock_biometrics_unavailable
                    else -> null
                }
            if (refusal != null) {
                biometrics.isChecked = false
                viewModel.showMessage(refusal)
            } else {
                viewModel.appLock.setBiometrics(enabled)
            }
        }

        view.findViewById<ConstraintLayout>(R.id.passwordViewsSetting).setOnClickListener {
            val settings = viewModel.settings.value
            PasswordViewsDialog.show(
                requireActivity(),
                PasswordViews.offered(settings.passwordViews),
                settings.defaultPasswordView.takeUnless { settings.rememberPasswordView },
                settings.passwordViewsAtTop,
            ) { offered, start, atTop ->
                viewModel.update {
                    it.passwordViews = offered
                    it.rememberPasswordView = start == null
                    if (start != null) it.defaultPasswordView = start
                    it.passwordViewsAtTop = atTop
                }
            }
        }

        view.bindSwitchRow(R.id.floatingSearchSettingSwitch) { enabled ->
            viewModel.update { it.floatingSearchButton = enabled }
        }
        view.bindSwitchRow(R.id.hidePasswordsSettingSwitch) { enabled ->
            viewModel.update { it.hidePasswords = enabled }
        }
        view.bindSwitchRow(R.id.allowScreenshotsSettingSwitch) { enabled ->
            viewModel.update { it.allowScreenshots = enabled }
            requireActivity().window.apply {
                if (enabled) clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }

        view.bindSwitch(R.id.clearClipboardSettingSwitch) { s, on -> s.clearClipboard = on }
        bindNumberSelector(
            number = view.findViewById(R.id.clipboardSecondsSettingNumber),
            remove = view.findViewById(R.id.clipboardSecondsSettingRemove),
            add = view.findViewById(R.id.clipboardSecondsSettingAdd),
            min = MIN_CLIPBOARD_SECONDS,
        ) { value ->
            viewModel.update { it.clipboardClearSeconds = value }
        }

        view.findViewById<ConstraintLayout>(R.id.storedE2ePassphraseSetting).setOnClickListener {
            AppDialog(requireActivity())
                .message(R.string.forget_e2e_passphrase_confirmation)
                .button(R.string.cancel)
                .button(R.string.forget, destructive = true) { viewModel.forgetStoredPassphrase() }
                .showCompact()
        }
    }

    /**
     * Saves an appearance change and restarts the activity so it takes effect.
     *
     * The tabs are shown and hidden rather than recreated, so nothing short of an activity restart re-inflates them
     * with the new palette. Whether one is needed is decided by comparing the theme cache before and after: the cache
     * holds exactly the values that change how the app is painted, so "did the cache change" is the same question as
     * "does anything need repainting", and no caller has to work that out for itself.
     *
     * Setting the night mode can trigger a restart of its own, which is why the explicit one is conditional - doing both
     * restarts the activity twice and flashes the old colours in between. It only restarts when the night state it is
     * about to apply actually differs from the one on screen, though, and a changed night *mode* does not always mean
     * that: system and AMOLED are different modes that resolve to the same dark state on a phone already in dark mode,
     * so switching between those two used to leave the palette untouched in both directions. Asking what each mode
     * resolves to, rather than trusting that the mode changed, covers that case as well.
     *
     * This lives in a click handler and not in the settings observer on purpose: `render()` runs on every emission, and
     * recreating from there would loop forever.
     */
    private fun applyAppearance(update: (Settings) -> Unit) {
        val before = ThemeCache.read(requireContext())
        viewModel.update(update)
        ThemeCache.write(requireContext(), viewModel.settings.value)
        if (ThemeCache.read(requireContext()) == before) return

        val activity = requireActivity()
        val mode = viewModel.settings.value.themeMode
        val nightMode = ThemeApplier.nightModeFor(mode)
        val nightModeChanged = AppCompatDelegate.getDefaultNightMode() != nightMode
        val restartsItself =
            nightModeChanged && ThemeApplier.resolvesToDark(activity, mode) != ThemeApplier.isDark(activity)
        if (nightModeChanged) AppCompatDelegate.setDefaultNightMode(nightMode)
        if (!restartsItself) activity.recreate()
    }

    private fun showAppLockDialog() {
        val appLock = viewModel.appLock
        val setUp = { kind: AppLockKind ->
            AppLockDialog.showSetUp(requireActivity(), kind) { secret, chosen -> viewModel.setAppLock(secret, chosen) }
        }
        if (!appLock.isEnabled) {
            setUp(AppLockKind.PIN)
        } else {
            AppLockDialog.showCurrent(
                requireActivity(),
                viewLifecycleOwner.lifecycleScope,
                appLock,
                onTurnOff = { viewModel.removeAppLock() },
                onChange = { setUp(appLock.kind) },
            )
        }
    }

    /**
     * The search: a button at the top of the list that becomes a field pinned above it.
     *
     * A button rather than a field that is always there, so the search takes no room from the settings until it is
     * wanted, and scrolls away with them. Pressing it puts the real field in its place and slides that up to the top,
     * which reads as the button itself moving there. The rows found are the rows themselves, not a list of links to
     * them, so a switch can be flipped straight from the results.
     */
    private fun setUpSearch(view: View, restoreSearching: Boolean) {
        val field = view.findViewById<EditText>(R.id.settingsSearch)
        search =
            SettingsSearch(
                view.findViewById(R.id.settingsList),
                view.findViewById(R.id.settingsSearchEmpty),
                R.id.settingsSearchButton,
                valueIds = setOf(R.id.accountCounts),
            ) {
                getString(R.string.settings_search_empty, it)
            }
        field.doAfterTextChanged { text ->
            if (!searching) return@doAfterTextChanged
            search?.apply(text?.toString().orEmpty())
            view.findViewById<View>(R.id.settingsScroll).scrollTo(0, 0)
        }
        // Enter has nothing left to do, the list already shows the answer; it puts the keyboard away to see more.
        field.setOnEditorActionListener { _, _, _ ->
            hideKeyboard(field)
            true
        }
        view.findViewById<View>(R.id.settingsSearchButton).setOnClickListener { openSearch(animate = true) }
        view.findViewById<TextInputLayout>(R.id.settingsSearchLayout).setStartIconOnClickListener { closeSearch() }
        // The field's text is restored by the framework after this; posted so the filter sees it.
        if (restoreSearching) view.post { if (isAdded) openSearch(animate = false) }
    }

    private fun openSearch(animate: Boolean) {
        val view = view ?: return
        if (searching) return
        searching = true
        val button = view.findViewById<View>(R.id.settingsSearchButton)
        val layout = view.findViewById<View>(R.id.settingsSearchLayout)
        val field = view.findViewById<EditText>(R.id.settingsSearch)

        val buttonTop = IntArray(2).also(button::getLocationInWindow)[1]
        button.visibility = View.GONE
        layout.visibility = View.VISIBLE
        search?.apply(field.text?.toString().orEmpty())
        if (animate) {
            // Starts where the button was and travels to where the field belongs. Measured after the layout pass
            // that makes room for the field, since until then the field has no place of its own.
            layout.alpha = 0f
            layout.doOnPreDraw {
                val fieldTop = IntArray(2).also(layout::getLocationInWindow)[1]
                layout.translationY = (buttonTop - fieldTop).toFloat()
                layout.alpha = 1f
                layout
                    .animate()
                    .translationY(0f)
                    .setDuration(resources.getInteger(R.integer.tab_transition_millis).toLong())
                    .start()
            }
        }
        field.requestFocus()
        field.post { field.context.getSystemService(InputMethodManager::class.java)?.showSoftInput(field, 0) }
    }

    private fun closeSearch() {
        val view = view ?: return
        if (!searching) return
        searching = false
        val layout = view.findViewById<View>(R.id.settingsSearchLayout)
        val field = view.findViewById<EditText>(R.id.settingsSearch)
        hideKeyboard(field)
        field.text?.clear()
        field.clearFocus()
        search?.apply("")
        layout.animate().cancel()
        layout.translationY = 0f
        layout.visibility = View.GONE
        view.findViewById<View>(R.id.settingsSearchButton).apply {
            visibility = View.VISIBLE
            fadeInAsReplacement()
        }
        view.findViewById<View>(R.id.settingsScroll).scrollTo(0, 0)
    }

    private fun hideKeyboard(field: View) {
        field.context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(field.windowToken, 0)
    }

    /** Back leaves the search first, and only then the tab. */
    override val handlesBack: Boolean
        get() = searching

    override fun handleBack(): Boolean {
        if (!searching) return false
        closeSearch()
        return true
    }

    /** A search left open would still be filtering the list when the tab is next shown. */
    override fun onResume() {
        super.onResume()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (hidden) closeSearch()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_SEARCHING, searching)
    }

    override fun onDestroyView() {
        search = null
        searching = false
        super.onDestroyView()
    }

    /** The line under the views row: what is offered, where the list starts, and where the row sits. */
    private fun passwordViewsSummary(settings: Settings): String {
        val offered = PasswordViews.offered(settings.passwordViews) - PasswordView.ALL
        if (offered.isEmpty()) return getString(R.string.password_views_description_off)
        val start =
            if (settings.rememberPasswordView) getString(R.string.password_views_start_last_inline)
            else getString(PasswordViews.showing(offered + PasswordView.ALL, null, settings.defaultPasswordView).label)
        return getString(
            if (settings.passwordViewsAtTop) R.string.password_views_description_top
            else R.string.password_views_description_bottom,
            offered.joinToString { getString(it.label) },
            start,
        )
    }

    private fun showAppearanceDialog() {
        val settings = viewModel.settings.value
        AppearanceDialog.show(requireActivity(), settings.themeMode, settings.themeSeedSource) { mode, source ->
            applyAppearance {
                it.themeMode = mode
                it.themeSeedSource = source
            }
        }
    }

    private fun showAccentColourDialog() {
        val settings = viewModel.settings.value
        AccentColorDialog.show(
            requireActivity(),
            current = AccentColor.of(settings),
            serverDefault = AccentColor.serverDefault(settings),
        ) { chosen ->
            // Null means the picker landed back on the server's colour, which is stored as "no override".
            // Choosing a colour is also the whole point, so it becomes the seed the palette is generated from -
            // otherwise the picker would set a swatch the app then ignored because the source still said SERVER.
            // Resetting hands it back, which is what makes the reset button mean "go back to the server's colour".
            applyAppearance {
                it.accentColorOverride = chosen?.let(AccentColor::format).orEmpty()
                it.themeSeedSource = if (chosen == null) ThemeSeedSource.SERVER else ThemeSeedSource.CUSTOM
            }
        }
    }

    private fun showBlockedAppsDialog() {
        viewLifecycleOwner.lifecycleScope.launch {
            val blocked = viewModel.settings.value.autofillBlockedApps.toSet()
            val apps = AutofillBlockedAppsDialog.loadApps(requireContext(), blocked)
            if (!isAdded) return@launch
            AutofillBlockedAppsDialog.show(requireActivity(), apps, blocked) { selected ->
                viewModel.update { it.autofillBlockedApps = selected.sorted() }
            }
        }
    }

    private fun showRememberedDialog() {
        viewLifecycleOwner.lifecycleScope.launch {
            val links = viewModel.rememberedAutofillChoices()
            val rows =
                AutofillRememberedDialog.load(
                    requireContext(),
                    links,
                    viewModel.passwordsForDisplay(),
                    viewModel::faviconFor,
                )
            if (!isAdded) return@launch
            AutofillRememberedDialog.show(requireActivity(), rows) { viewModel.keepRememberedAutofillChoices(it) }
        }
    }

    /** In the browser, never inside the app: the payment is between the user and the provider. */
    private fun openDonationPage() {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Donation.START_URL))) }
    }

    private fun confirmLogout() {
        AppDialog(requireActivity())
            .message(R.string.are_you_sure)
            .button(R.string.cancel)
            .button(R.string.yes, destructive = true) {
                viewModel.logout {
                    startActivity(Intent(requireActivity(), EnterServerURLActivity::class.java))
                    requireActivity().finish()
                }
            }
            .showCompact()
    }

    /**
     * Wires the −/+ buttons and keeps the field in sync.
     *
     * `toIntOrNull` tolerates the field being momentarily empty while the user retypes a value.
     */
    /**
     * A plus/minus pair around a numeric field.
     *
     * Deliberately not locale-formatted: the same field is read back with `toIntOrNull`, and localised digits or a
     * thousands separator would make the value unparseable.
     */
    @SuppressLint("SetTextI18n")
    private fun bindNumberSelector(
        number: EditText,
        remove: ImageButton,
        add: ImageButton,
        min: Int,
        onChanged: (Int) -> Unit,
    ) {
        fun step(delta: Int) {
            val current = number.text.toString().toIntOrNull() ?: min
            val next = (current + delta).coerceIn(min, MAX_NUMERIC_SETTING)
            if (next != current) {
                number.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                number.setText(next.toString())
            }
        }
        remove.setOnClickListener { step(-1) }
        add.setOnClickListener { step(1) }
        number.doAfterTextChanged { text ->
            if (applyingState) return@doAfterTextChanged
            text?.toString()?.toIntOrNull()?.takeIf { (it in min..MAX_NUMERIC_SETTING) }?.let(onChanged)
        }
    }

    /**
     * A free-text character list with a reset affordance.
     *
     * The reset writes through the same path as typing, so the field, the stored value and the generator never disagree
     * — the text change is what saves, and [render] then echoes it back.
     */
    private fun bindCharacterList(
        layout: TextInputLayout,
        field: EditText,
        default: String,
        onChanged: (String) -> Unit,
    ) {
        field.doAfterTextChanged { text -> if (!applyingState) onChanged(text?.toString().orEmpty()) }
        layout.setEndIconOnClickListener {
            field.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            field.setText(default)
        }
    }

    private fun View.bindSwitch(id: Int, apply: (Settings, Boolean) -> Unit) {
        bindSwitchRow(id) { checked -> viewModel.update { apply(it, checked) } }
    }

    /**
     * Wires a switch and the whole row it sits in to the same action.
     *
     * The row is what people actually aim at: the switch is a small target pinned to the far edge, and every other row
     * on this screen already opens on a tap anywhere along it, so hitting one of these and having nothing happen reads
     * as the screen being broken. Taken from the switch's own parent rather than a row id passed in, so a row cannot be
     * given the affordance in the layout and left without a handler behind it.
     *
     * Returns the switch for callers that need it for anything else.
     */
    private fun View.bindSwitchRow(id: Int, onToggled: (Boolean) -> Unit): SwitchCompat {
        val switch = findViewById<SwitchCompat>(id)
        switch.setOnClickListener { if (!applyingState) onToggled(switch.isChecked) }
        (switch.parent as? View)?.setOnClickListener {
            if (applyingState) return@setOnClickListener
            switch.isChecked = !switch.isChecked
            onToggled(switch.isChecked)
        }
        return switch
    }

    /** Avoids moving the cursor while the user is typing in the field being rendered. */
    private fun View.setTextIfChanged(id: Int, value: String) {
        val field = findViewById<EditText>(id)
        if (field.text.toString() != value) field.setText(value)
    }

    private companion object {
        const val MIN_PASSWORD_LENGTH = 6

        /** Long enough to actually paste something before it goes. */
        const val MIN_CLIPBOARD_SECONDS = 5
        const val MAX_NUMERIC_SETTING = 255
        const val EDGE_PACKAGE = "com.microsoft.emmx"
        const val DISABLED_ALPHA = 0.4f
        const val STATE_SEARCHING = "searching"
    }
}
