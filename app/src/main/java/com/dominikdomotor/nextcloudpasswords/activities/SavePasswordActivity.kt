package com.dominikdomotor.nextcloudpasswords.activities

import android.os.Bundle
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.dominikdomotor.nextcloudpasswords.fragments.passwords.FolderPicker
import com.dominikdomotor.nextcloudpasswords.fragments.passwords.PasswordActionsViewModel
import com.dominikdomotor.nextcloudpasswords.fragments.passwords.PasswordEditorSheet
import com.dominikdomotor.nextcloudpasswords.managers.EncryptedFileManager
import com.dominikdomotor.nextcloudpasswords.managers.Keys
import com.google.gson.Gson
import dagger.hilt.android.AndroidEntryPoint
import jakarta.inject.Inject
import kotlinx.coroutines.launch

/**
 * The review step behind the system's "Save password?" prompt.
 *
 * The autofill service can only see what a form held, which is rarely exactly what should be kept: the label is a bare
 * domain, the username may have been typed a page earlier. So instead of storing that silently, the same editor
 * "create password" uses opens here with the captured values in it, over the app the user was signing in to.
 *
 * Nothing but that sheet: the activity is transparent and ends when the sheet does.
 */
@AndroidEntryPoint
class SavePasswordActivity : BaseActivity() {
    @Inject lateinit var encryptedFileManager: EncryptedFileManager

    private val actionsViewModel: PasswordActionsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // A recreated activity has already taken the draft, and whatever was typed into the sheet went with the old
        // instance. Ending here is the honest outcome; reopening an empty editor would look like the save was lost.
        if (savedInstanceState != null) {
            finish()
            return
        }

        lifecycleScope.launch {
            storageManager.load()
            val draft = takeDraft()
            when {
                draft == null -> finish()
                !storageManager.settings.value.loggedIn -> {
                    showMessage(R.string.sign_in_to_save_passwords)
                    finish()
                }
                else -> showEditor(draft)
            }
        }
    }

    /** Reads the captured entry and removes it, so a password never outlives the one screen that needs it. */
    private fun takeDraft(): Password? {
        if (!encryptedFileManager.exists(Keys.AUTOFILL_SAVE_DRAFT)) return null
        val draft =
            runCatching { Gson().fromJson(encryptedFileManager.read(Keys.AUTOFILL_SAVE_DRAFT), Password::class.java) }
                .getOrNull()
        encryptedFileManager.deleteFile(Keys.AUTOFILL_SAVE_DRAFT)
        return draft?.takeIf { it.password.isNotBlank() }
    }

    private fun showEditor(draft: Password) {
        val folderPicker = FolderPicker(this) { actionsViewModel.foldersSnapshot() }
        PasswordEditorSheet(this, actionsViewModel.settings, folderPicker).show(
            initial = draft,
            onClosed = ::finish,
        ) { password, outcome ->
            actionsViewModel.create(password, onCreated = { outcome() }, onFailed = outcome::failed)
        }
    }
}
