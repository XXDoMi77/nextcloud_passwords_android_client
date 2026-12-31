package com.dominikdomotor.nextcloudpasswords.activities

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dominikdomotor.nextcloudpasswords.data.AutofillSaveDraft
import com.dominikdomotor.nextcloudpasswords.data.PasswordRepository
import com.dominikdomotor.nextcloudpasswords.dataclasses.Settings
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.dominikdomotor.nextcloudpasswords.managers.E2eSessionManager
import com.dominikdomotor.nextcloudpasswords.managers.E2eSessionResult
import com.dominikdomotor.nextcloudpasswords.managers.UiMessageManager
import com.dominikdomotor.nextcloudpasswords.ui.reportFailure
import dagger.hilt.android.lifecycle.HiltViewModel
import jakarta.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Owns the shell state: whether we are still signed in, and the E2E unlock prompt. */
@HiltViewModel
class OverviewViewModel
@Inject
constructor(
    private val repository: PasswordRepository,
    private val e2eSessionManager: E2eSessionManager,
    private val uiMessageManager: UiMessageManager,
    private val saveDraft: AutofillSaveDraft,
) : ViewModel() {
    /** A login captured by autofill whose review screen never opened, to be offered again; null when there is none. */
    fun forgottenLogin(): Password? = if (repository.settings.value.loggedIn) saveDraft.forgotten() else null

    fun discardForgottenLogin() = saveDraft.discard()

    private val _loaded = MutableStateFlow(false)

    /** True once the local store has been read, so the shell does not redirect before then. */
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    val signedOut: StateFlow<Boolean> =
        repository.settings
            .map { !it.loggedIn && !it.loginInProgress }
            .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /**
     * Whether there is no account, read from the store as it is now.
     *
     * [signedOut] follows the store a moment behind. Right after the stored data has been read it can still say
     * what was true before, that nobody is signed in, and going by it then sent a signed-in user to the login
     * screen on a slow start.
     */
    fun isSignedOut(): Boolean = repository.settings.value.let { !it.loggedIn && !it.loginInProgress }

    val passphraseRequired = repository.passphraseRequired

    /** Whether the user has to choose between this device's settings and the ones the server holds. */
    val settingsChoice = repository.settingsChoice

    /** This device's settings and the server's, the two sides of [settingsChoice]; null when nothing is asked. */
    fun settingsInQuestion(): Pair<Settings, Settings>? =
        repository.settingsAsOnServer()?.let { repository.settings.value to it }

    fun chooseSettings(fromServer: Boolean) {
        viewModelScope.launch { repository.chooseSettings(fromServer) }
    }

    init {
        viewModelScope.launch {
            repository.load()
            _loaded.value = true
            // After the splash is released, so it never delays first paint.
            repository.migrateFaviconCache()
        }
    }

    /**
     * Fetches if the offline copy is empty, which is the state the user cannot get out of on their own.
     *
     * Clearing the offline storage leaves the password list blank until something syncs, and the automatic sync only
     * runs when the app comes to the foreground - so without this, clearing it from the settings and switching back to
     * the list showed an empty screen with no way to fill it but a pull. Cheap to call on every tab switch: with a
     * populated list or a sync already running it does nothing.
     */
    fun syncIfCacheEmpty() {
        if (!repository.settings.value.loggedIn) return
        if (repository.passwords.value.isNotEmpty() || refill?.isActive == true) return
        refill =
            viewModelScope.launch {
                // A sync already under way may be past the point where it stores the list - clearing the offline
                // copy during its last requests is enough - so its being busy is no promise of a list. Wait it out
                // and look again.
                repository.isSyncing.first { !it }
                if (repository.passwords.value.isNotEmpty()) return@launch
                repository.sync(showProgress = true).reportFailure(uiMessageManager)
                repository.downloadFavicons()
            }
    }

    private var refill: Job? = null

    /** Attempts to open the E2E session; on success triggers a full sync. */
    fun unlock(passphrase: String, storePassphrase: Boolean, onResult: (E2eSessionResult) -> Unit) {
        viewModelScope.launch {
            val result = e2eSessionManager.ensureSession(passphrase, storePassphrase)
            onResult(result)
            if (result == E2eSessionResult.READY) {
                // The user typed a passphrase and is waiting on the result of it.
                repository.sync(showProgress = true).reportFailure(uiMessageManager)
                repository.downloadFavicons()
            }
        }
    }

    fun dismissPassphrasePrompt() = e2eSessionManager.dismissPassphrasePrompt()
}
