package com.dominikdomotor.nextcloudpasswords.autofill

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.widget.RemoteViews
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.activities.BaseActivity
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.dominikdomotor.nextcloudpasswords.fragments.passwords.FolderPicker
import com.dominikdomotor.nextcloudpasswords.fragments.passwords.PasswordActionsViewModel
import com.dominikdomotor.nextcloudpasswords.fragments.passwords.PasswordEditorSheet
import com.dominikdomotor.nextcloudpasswords.fragments.passwords.TagPicker
import com.dominikdomotor.nextcloudpasswords.managers.PasswordGenerator
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

/**
 * What the "Create login" suggestion opens: the create sheet over the form being filled, already holding the site,
 * its address, whatever username was typed and a generated password.
 *
 * Saving stores the entry and hands its values back to the form, so signing up somewhere new is one tap, one look and
 * one save. Closing the sheet without saving fills nothing and stores nothing.
 *
 * Nothing but that sheet: the activity is transparent and ends when the sheet does.
 */
@AndroidEntryPoint
class AutofillCreateActivity : BaseActivity() {
    private val actionsViewModel: PasswordActionsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(Activity.RESULT_CANCELED)

        val usernameIds = ids(EXTRA_USERNAME_IDS)
        val passwordIds = ids(EXTRA_PASSWORD_IDS)
        // A recreated activity has lost what was typed into the sheet; ending is more honest than an emptied editor.
        if (savedInstanceState != null || (usernameIds.isEmpty() && passwordIds.isEmpty())) {
            finish()
            return
        }

        lifecycleScope.launch {
            storageManager.load()
            val settings = storageManager.settings.value
            if (!settings.loggedIn) {
                showMessage(R.string.sign_in_to_save_passwords)
                finish()
                return@launch
            }
            val draft =
                Password(
                    label = intent.getStringExtra(EXTRA_LABEL).orEmpty(),
                    username = intent.getStringExtra(EXTRA_USERNAME).orEmpty(),
                    password = PasswordGenerator.generate(settings),
                    url = intent.getStringExtra(EXTRA_URL).orEmpty(),
                )
            val folderPicker = FolderPicker(this@AutofillCreateActivity) { actionsViewModel.foldersSnapshot() }
            PasswordEditorSheet(
                    this@AutofillCreateActivity,
                    actionsViewModel.settings,
                    folderPicker,
                    TagPicker(this@AutofillCreateActivity, actionsViewModel::tagsSnapshot, actionsViewModel),
                ).show(
                initial = draft,
                onClosed = ::finish,
            ) { password, outcome ->
                actionsViewModel.create(
                    password,
                    onCreated = {
                        // Before the sheet closes, because its closing is what ends this activity.
                        fillWith(password, usernameIds, passwordIds)
                        outcome()
                    },
                    onFailed = outcome::failed,
                )
            }
        }
    }

    /** The ephemeral flag keeps this one-off dataset out of the session's cache, as in the picker. */
    @SuppressLint("InlinedApi")
    private fun fillWith(password: Password, usernameIds: List<AutofillId>, passwordIds: List<AutofillId>) {
        val presentation =
            RemoteViews(packageName, R.layout.autofill_dataset_presentation).apply {
                setTextViewText(R.id.autofill_presentation_title, password.label)
                setTextViewText(R.id.autofill_presentation_subtitle, getString(R.string.app_name))
            }
        val dataset =
            AutofillDatasetFactory.credentialDataset(
                password.username,
                password.password,
                // An entry saved without a username must not blank a username the form already holds.
                usernameIds.takeIf { password.username.isNotEmpty() }.orEmpty(),
                passwordIds,
                presentation,
                null,
            )
        setResult(
            Activity.RESULT_OK,
            Intent()
                .putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, dataset)
                .putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT_EPHEMERAL_DATASET, true),
        )
    }

    private fun ids(key: String): List<AutofillId> =
        IntentCompat.getParcelableArrayListExtra(intent, key, AutofillId::class.java).orEmpty()

    companion object {
        const val EXTRA_USERNAME_IDS = "autofill_create_username_ids"
        const val EXTRA_PASSWORD_IDS = "autofill_create_password_ids"
        const val EXTRA_LABEL = "autofill_create_label"
        const val EXTRA_URL = "autofill_create_url"
        const val EXTRA_USERNAME = "autofill_create_username"
    }
}
