package com.dominikdomotor.nextcloudpasswords.autofill

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.widget.RemoteViews
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.activities.BaseActivity
import com.dominikdomotor.nextcloudpasswords.activities.LockActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

/**
 * Stands between a tapped autofill suggestion and the password it would fill, while the app lock is set.
 *
 * With a lock, the suggestions the service hands out carry no values: each one opens this instead. It asks for the
 * lock, and only then looks the entry up and hands its values back to be filled. Without that, the lock would guard
 * the app and leave every stored login one tap away in any browser.
 *
 * It has nothing to show of its own, so it is see-through: what the user sees is the page they were on, and then the
 * lock screen over it.
 */
@AndroidEntryPoint
class AutofillUnlockActivity : BaseActivity() {
    private val lockScreen =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                appLock.startAutofillGrace()
                deliver()
            } else {
                cancel()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Recreated with the lock screen still on top: its answer finds the launcher registered above again.
        if (savedInstanceState != null) return
        lifecycleScope.launch {
            // The service that built the suggestion runs in a process of its own and has read the store since this
            // one last did.
            storageManager.load()
            storageManager.reloadFromStorage()
            if (!appLock.isEnabled || appLock.inAutofillGrace) {
                deliver()
            } else {
                lockScreen.launch(
                    Intent(this@AutofillUnlockActivity, LockActivity::class.java)
                        .putExtra(LockActivity.EXTRA_BACK_LEAVES_APP, false)
                )
            }
        }
    }

    /**
     * Hands the entry's values to the app being filled.
     *
     * The ephemeral flag keeps the filled-in dataset out of the platform's session cache, where it would otherwise
     * replace the locked one and be offered again without asking. It arrived in API 31 and its value is a plain
     * string, so passing it on 29 and 30 is an extra the platform ignores.
     */
    @SuppressLint("InlinedApi")
    private fun deliver() {
        val entry = storageManager.passwords.value.firstOrNull { it.id == intent.getStringExtra(EXTRA_PASSWORD_ID) }
        val usernameIds = intent.autofillIds(EXTRA_USERNAME_IDS)
        val passwordIds = intent.autofillIds(EXTRA_PASSWORD_IDS)
        if (entry == null || (usernameIds.isEmpty() && passwordIds.isEmpty())) return cancel()

        val presentation =
            RemoteViews(packageName, R.layout.autofill_dataset_presentation).apply {
                setTextViewText(R.id.autofill_presentation_title, entry.label)
                setTextViewText(R.id.autofill_presentation_subtitle, getString(R.string.app_name))
            }
        val dataset =
            AutofillDatasetFactory.credentialDataset(
                entry.username,
                entry.password,
                usernameIds,
                passwordIds,
                presentation,
                null,
            )
        setResult(
            RESULT_OK,
            Intent()
                .putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, dataset)
                .putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT_EPHEMERAL_DATASET, true),
        )
        finish()
    }

    private fun cancel() {
        setResult(RESULT_CANCELED)
        finish()
    }

    private fun Intent.autofillIds(key: String): List<AutofillId> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableArrayListExtra(key, AutofillId::class.java).orEmpty()
        } else {
            @Suppress("DEPRECATION") getParcelableArrayListExtra<AutofillId>(key).orEmpty()
        }

    companion object {
        const val EXTRA_PASSWORD_ID = "autofill_unlock_password_id"
        const val EXTRA_USERNAME_IDS = "autofill_unlock_username_ids"
        const val EXTRA_PASSWORD_IDS = "autofill_unlock_password_ids"
    }
}
