package com.dominikdomotor.nextcloudpasswords.activities

import com.dominikdomotor.nextcloudpasswords.ui.FaviconBinder
import com.dominikdomotor.nextcloudpasswords.ui.EntryChooser
import com.dominikdomotor.nextcloudpasswords.managers.FaviconStore
import com.dominikdomotor.nextcloudpasswords.data.SaveTargets
import android.os.Bundle
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.data.AutofillSaveDraft
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.dominikdomotor.nextcloudpasswords.fragments.passwords.FolderPicker
import com.dominikdomotor.nextcloudpasswords.fragments.passwords.PasswordActionsViewModel
import com.dominikdomotor.nextcloudpasswords.fragments.passwords.PasswordEditorSheet
import com.dominikdomotor.nextcloudpasswords.fragments.passwords.TagPicker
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
    @Inject lateinit var saveDraft: AutofillSaveDraft
    @Inject lateinit var faviconStore: FaviconStore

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
            val draft = saveDraft.take()
            when {
                draft == null -> finish()
                !storageManager.settings.value.loggedIn -> {
                    showMessage(R.string.sign_in_to_save_passwords)
                    finish()
                }
                else -> chooseTarget(draft)
            }
        }
    }

    /**
     * Asks whether the login is a change to an entry there already is, where the site has any.
     *
     * A changed password saved as a second entry leaves the old one to be filled next time. Which entry is meant is
     * not guessed: the site's entries are listed, the likely one first, with a new entry as the last choice.
     */
    private fun chooseTarget(draft: Password) {
        val all = actionsViewModel.passwordsSnapshot()
        val candidates = SaveTargets.candidates(draft, all)
        val others = all.filter { it.editable && !it.trashed } - candidates.toSet()
        // Nothing stored yet that it could be a change of: straight to the new entry.
        if (candidates.isEmpty() && others.isEmpty()) return showEditor(draft)
        EntryChooser.show(
            this,
            FaviconBinder(faviconStore, lifecycleScope),
            R.string.save_login_title,
            getString(
                if (candidates.isEmpty()) R.string.save_login_message_none else R.string.save_login_message,
                draft.label,
                draft.username.ifEmpty { getString(R.string.save_login_no_username) },
            ),
            candidates,
            others,
            // Closed without an answer: the login goes back where it was, and the app offers it again when opened.
            onCancelled = {
                saveDraft.park(draft)
                finish()
            },
        ) { existing ->
            if (existing == null) showEditor(draft) else reviewUpdate(existing, draft)
        }
    }

    private fun editor() =
        PasswordEditorSheet(
            this,
            actionsViewModel.settings,
            FolderPicker(this) { actionsViewModel.foldersSnapshot() },
            TagPicker(this, actionsViewModel::tagsSnapshot, actionsViewModel),
        )

    private fun showEditor(draft: Password) {
        editor().show(initial = draft, onClosed = ::finish) { password, outcome ->
            actionsViewModel.create(password, onCreated = { outcome() }, onFailed = outcome::failed)
        }
    }

    /**
     * Shows [existing] as it would be with the captured login taken in, the changed fields marked, to be saved or
     * closed. It is the entry's own editor, so a wrong user name can be put right before anything is written.
     */
    private fun reviewUpdate(existing: Password, draft: Password) {
        editor().show(
            defaultFolderId = existing.folder,
            initial = SaveTargets.merged(existing, draft),
            title = R.string.update_password,
            changedFrom = existing,
            onClosed = ::finish,
        ) { edited, outcome ->
            val updated =
                existing.copy(
                    label = edited.label,
                    username = edited.username,
                    password = edited.password,
                    url = edited.url,
                    notes = edited.notes,
                    customFields = edited.customFields,
                    folder = edited.folder,
                    favorite = edited.favorite,
                )
            actionsViewModel.update(
                updated,
                tags = edited.tags.takeIf { it != existing.tags },
                onFailed = outcome::failed,
                onDone = { outcome() },
            )
        }
    }
}
