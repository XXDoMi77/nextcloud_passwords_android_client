package com.dominikdomotor.nextcloudpasswords.fragments.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.data.AppLock
import com.dominikdomotor.nextcloudpasswords.dataclasses.AppLockKind
import com.dominikdomotor.nextcloudpasswords.data.ApiResult
import com.dominikdomotor.nextcloudpasswords.autofill.AutofillLinkStore
import com.dominikdomotor.nextcloudpasswords.data.PasswordRepository
import com.dominikdomotor.nextcloudpasswords.data.SettingsSync
import com.dominikdomotor.nextcloudpasswords.dataclasses.Settings
import com.dominikdomotor.nextcloudpasswords.managers.E2eSessionManager
import com.dominikdomotor.nextcloudpasswords.managers.FaviconStore
import com.dominikdomotor.nextcloudpasswords.managers.StorageManager
import com.dominikdomotor.nextcloudpasswords.managers.UiMessageManager
import com.dominikdomotor.nextcloudpasswords.ui.reportFailure
import dagger.hilt.android.lifecycle.HiltViewModel
import jakarta.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

@HiltViewModel
class SettingsViewModel
@Inject
constructor(
    private val repository: PasswordRepository,
    private val storageManager: StorageManager,
    private val e2eSessionManager: E2eSessionManager,
    private val uiMessageManager: UiMessageManager,
    private val autofillLinkStore: AutofillLinkStore,
    private val faviconStore: FaviconStore,
    val appLock: AppLock,
) : ViewModel() {
    /** Observable so the screen reflects changes made elsewhere, such as an E2E unlock. */
    val settings: StateFlow<Settings> = repository.settings

    fun update(block: (Settings) -> Unit) {
        storageManager.updateSettings(block)
        shareSoon()
    }

    private var sharing: Job? = null

    /**
     * Sends a changed setting to the server a moment later, once the tapping has stopped: a number typed digit
     * by digit or a row of switches is one change, not one request each.
     */
    private fun shareSoon() {
        sharing?.cancel()
        sharing =
            viewModelScope.launch {
                delay(SHARE_DELAY_MILLIS)
                repository.syncSettings()
            }
    }

    /** Whether the user has to choose between this device's settings and the server's. */
    val settingsChoice: StateFlow<Boolean> = repository.settingsChoice

    fun setSettingsSync(on: Boolean) {
        repository.setSettingsSync(on)
        if (on) viewModelScope.launch { repository.syncSettings() }
    }

    /**
     * Puts every setting back to what a new installation has. The login, the stored passphrase and the app lock
     * are not settings in that sense and stay.
     */
    fun resetSettings() {
        update { SettingsSync.applyTo(it, SettingsSync.snapshot(Settings())) }
        storageManager.bringDefaultsUpToDate()
        uiMessageManager.show(R.string.reset_settings_done)
    }

    /** One write for both lists, so autofill never sees a half-applied change. */
    fun updateHintWords(usernameWords: List<String>, passwordWords: List<String>) {
        update {
            it.autofillUsernameWords = usernameWords
            it.autofillPasswordWords = passwordWords
        }
        uiMessageManager.show(R.string.autofill_hint_words_saved)
    }

    /**
     * What autofill has learned about each site and app, read straight from disk.
     *
     * Not a flow: the autofill service writes this file from its own process, so nothing in this one would be told
     * when it changes. Reading it when the screen asks is both simpler and always right.
     */
    fun rememberedAutofillChoices(): Map<String, AutofillLinkStore.Link> = autofillLinkStore.all()

    /** Keeps only the sites and apps still listed after the user removed some. */
    fun keepRememberedAutofillChoices(keys: Set<String>) {
        autofillLinkStore.retainOnly(keys)
        viewModelScope.launch { repository.shareRememberedChoices() }
    }

    /** Where the labels for the remembered entries come from; the ids on disk mean nothing on their own. */
    fun passwordsForDisplay() = storageManager.passwords.value

    /** The account's passwords and folders, counted; it follows every sync. */
    val totals: Flow<Pair<Int, Int>> =
        combine(storageManager.passwords, storageManager.folders) { passwords, folders ->
            passwords.size to folders.size
        }

    /** Decodes on a miss, so callers keep it off the main thread. */
    fun faviconFor(passwordId: String) = faviconStore.peek(passwordId)

    fun setAppLock(secret: String, kind: AppLockKind) {
        viewModelScope.launch {
            appLock.set(secret, kind)
            uiMessageManager.show(R.string.app_lock_is_on)
        }
    }

    fun removeAppLock() {
        appLock.remove()
        uiMessageManager.show(R.string.app_lock_is_off)
    }

    fun showMessage(message: Int) = uiMessageManager.show(message)

    fun forgetStoredPassphrase() {
        e2eSessionManager.forgetStoredPassphrase()
        uiMessageManager.show(R.string.e2e_passphrase_forgotten)
    }

    /** Stores the choice and syncs at once, which is what puts the tag on the entries or takes it off them. */
    fun setPasskeyTagging(on: Boolean) {
        storageManager.updateSettings { it.tagPasskeys = on }
        sharing?.cancel()
        viewModelScope.launch { repository.sync(showProgress = true) }
    }

    fun clearCaches() {
        viewModelScope.launch {
            repository.clearCaches()
            uiMessageManager.show(R.string.offline_cache_cleared)
        }
    }

    fun logout(onLoggedOut: () -> Unit) {
        viewModelScope.launch {
            when (val result = repository.logout()) {
                is ApiResult.Success -> {
                    uiMessageManager.show(R.string.successfully_logged_out)
                    onLoggedOut()
                }
                is ApiResult.Failure -> result.reportFailure(uiMessageManager)
            }
        }
    }

    private companion object {
        const val SHARE_DELAY_MILLIS = 1_500L
    }
}
