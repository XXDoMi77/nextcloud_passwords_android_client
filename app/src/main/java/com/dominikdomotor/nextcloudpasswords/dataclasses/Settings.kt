package com.dominikdomotor.nextcloudpasswords.dataclasses

import com.dominikdomotor.nextcloudpasswords.data.PasswordViews
import com.dominikdomotor.nextcloudpasswords.autofill.HintWords
import com.google.gson.annotations.SerializedName

data class Settings(
    @SerializedName("loggedIn") var loggedIn: Boolean = false,
    @SerializedName("server") var server: String = "",
    @SerializedName("username") var username: String = "",
    @SerializedName("token") var token: String = "",
    @SerializedName("basicAuth") var basicAuth: String = "",
    @SerializedName("trustedCertificateHost") var trustedCertificateHost: String = "",
    @SerializedName("trustedCertificateSha256") var trustedCertificateSha256: String = "",
    @SerializedName("e2ePassphrase") var e2ePassphrase: String = "",
    @SerializedName("passwordLength") var passwordLength: Int = 20,
    @SerializedName("includeSymbols") var includedSymbolsQuantity: Int = 1,
    @SerializedName("includedSymbolCharacters") var includedSymbols: String = DEFAULT_SYMBOLS,
    @SerializedName("excludeSimilarCharacters") var excludeSimilarCharacters: Boolean = true,
    @SerializedName("similarCharacters") var similarCharacters: String = DEFAULT_SIMILAR_CHARACTERS,
    @SerializedName("expandBottomSheet") var expandBottomSheet: Boolean = true,
    @SerializedName("animateSearchResults") var animateSearchResults: Boolean = true,
    /** Whether the lists say how many passwords they hold, above them and on each view's chip. */
    @SerializedName("showCounts") var showCounts: Boolean = true,
    /** Whether entries that carry a passkey are given the "Passkey" tag, for the clients that list by tag. */
    @SerializedName("tagPasskeys") var tagPasskeys: Boolean = true,
    /**
     * Whether the password list is searched from a floating button, within reach of the thumb, and has no title
     * bar; off puts the search back in a title bar.
     */
    @SerializedName("floatingSearchButton") var floatingSearchButton: Boolean = true,
    /** The views the password list offers beside "All", the one it opens on, and whether their row is on top. */
    @SerializedName("passwordViews") var passwordViews: List<PasswordView> = PasswordViews.OPTIONAL,
    /** How many rounds of new views this choice has been offered; see [PasswordViews.addedSince]. */
    @SerializedName("passwordViewsRevision") var passwordViewsRevision: Int = 0,
    @SerializedName("defaultPasswordView") var defaultPasswordView: PasswordView = PasswordView.ALL,
    @SerializedName("passwordViewsAtTop") var passwordViewsAtTop: Boolean = false,
    /** Whether the list opens on the view it was left on instead, and which view that was. */
    @SerializedName("rememberPasswordView") var rememberPasswordView: Boolean = false,
    @SerializedName("lastPasswordView") var lastPasswordView: PasswordView = PasswordView.ALL,
    @SerializedName("inlineAutofillSuggestions") var inlineAutofillSuggestions: Boolean = false,
    /**
     * Whether Chrome has ever asked this app to fill something.
     *
     * Chrome does not use a third-party autofill service until the user opts in, in Chrome's own settings, and until
     * they do it simply never asks - there is no error and nothing to see. Recording the first real request is the
     * only way to tell "not set up" apart from "set up and working", so the walkthrough can be offered to the people
     * who need it and stay out of the way for everyone else.
     */
    @SerializedName("autofillSeenChrome") var autofillSeenChrome: Boolean = false,
    @SerializedName("autofillManualFallback") var autofillManualFallback: Boolean = false,
    @SerializedName("autofillMatchRelatedSites") var autofillMatchRelatedSites: Boolean = true,
    @SerializedName("autofillWordsRevision") var autofillWordsRevision: Int = 0,
    @SerializedName("autofillBlockedApps") var autofillBlockedApps: List<String> = emptyList(),
    @SerializedName("autofillUsernameWords") var autofillUsernameWords: List<String> = HintWords.DEFAULT_USERNAME_WORDS,
    @SerializedName("autofillPasswordWords") var autofillPasswordWords: List<String> = HintWords.DEFAULT_PASSWORD_WORDS,
    @SerializedName("allowScreenshots") var allowScreenshots: Boolean = true,
    /** Whether a password's details open with the password masked, to be revealed with the eye. */
    @SerializedName("hidePasswords") var hidePasswords: Boolean = true,
    /** Whether a copied password is taken back out of the clipboard again. */
    @SerializedName("clearClipboard") var clearClipboard: Boolean = true,
    /** How long a copied password stays on the clipboard, in seconds. */
    @SerializedName("clipboardClearSeconds") var clipboardClearSeconds: Int = 30,
    /** Whether opening the app asks for a PIN or a password first, and which of the two. */
    @SerializedName("appLockKind") var appLockKind: AppLockKind = AppLockKind.NONE,
    /** The salted PBKDF2 hash of the app lock's secret, and its salt; both Base64. The secret itself is not kept. */
    @SerializedName("appLockHash") var appLockHash: String = "",
    @SerializedName("appLockSalt") var appLockSalt: String = "",
    /** Whether a fingerprint or face may stand in for typing the secret. */
    @SerializedName("appLockBiometrics") var appLockBiometrics: Boolean = false,
    /** Wrong attempts in a row, and the time before which the next one is not looked at. */
    @SerializedName("appLockFailedAttempts") var appLockFailedAttempts: Int = 0,
    @SerializedName("appLockRetryAtMillis") var appLockRetryAtMillis: Long = 0,
    /** The colour the Nextcloud admin set in the Theming app, refreshed on every sync. */
    @SerializedName("serverThemeColor") var serverThemeColor: String = "",
    /** Set only when the user picked a colour by hand; empty means "follow the server". */
    @SerializedName("accentColorOverride") var accentColorOverride: String = "",
    /** Which of the three colours above the whole generated palette is seeded from. */
    @SerializedName("themeSeedSource") var themeSeedSource: ThemeSeedSource = ThemeSeedSource.SERVER,
    /** Light, dark, or either flavour of dark. AMOLED implies dark rather than sitting beside it. */
    @SerializedName("themeMode") var themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** Whether text carries the seed's hue too, or stays a shade of black and white. Off is the readable default. */
    @SerializedName("tintedText") var tintedText: Boolean = false,
    /** Whether the settings are kept on the server too and shared with the account's other devices. */
    @SerializedName("syncSettings") var syncSettings: Boolean = true,
    /**
     * The shared settings as this device and the server last agreed on them, as JSON; empty before the first time.
     * What changed on either side is told from it; see [com.dominikdomotor.nextcloudpasswords.data.SettingsSync].
     */
    @SerializedName("settingsSyncBase") var settingsSyncBase: String = "",
    @SerializedName("loginInProgress") var loginInProgress: Boolean = false,
    /**
     * The server the in-flight login was started against, or empty when none is.
     *
     * Recorded so an inline `nc://login/...` callback can be checked against it. Kept in settings rather than in the
     * activity because the browser can take the activity down while the user authenticates.
     */
    @SerializedName("pendingLoginServer") var pendingLoginServer: String = "",
) {
    companion object {
        const val DEFAULT_SYMBOLS = "!@#$%&*._-"

        /** Characters that are easy to confuse with one another in most fonts. */
        const val DEFAULT_SIMILAR_CHARACTERS = "iIlL1oO0uvcemnwWbdpqsS5"
        const val LEGACY_DEFAULT_SYMBOLS = "#*+,-.:<=>?@^_~"
    }
}
