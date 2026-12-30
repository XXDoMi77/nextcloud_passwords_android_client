package com.dominikdomotor.nextcloudpasswords.passkeys

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import androidx.lifecycle.lifecycleScope
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.activities.BaseActivity
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.dominikdomotor.nextcloudpasswords.managers.FaviconStore
import com.dominikdomotor.nextcloudpasswords.ui.AppDialog
import com.dominikdomotor.nextcloudpasswords.ui.EntryChooser
import com.dominikdomotor.nextcloudpasswords.ui.FaviconBinder
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Says that a passkey was saved, and shows the entry it is on.
 *
 * A screen of its own because the one that made the passkey has to be gone for the site to get its answer: this
 * opens as that one closes, so the site is not kept waiting for somebody to read it. And a card rather than a
 * passing line of text, which is easy to miss and would not say where the passkey went. It closes by itself after
 * a while, since it asks nothing.
 */
@AndroidEntryPoint
class PasskeySavedActivity : BaseActivity() {
    @Inject lateinit var faviconStore: FaviconStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val entry =
            Password(
                id = intent.getStringExtra(EXTRA_ENTRY_ID).orEmpty(),
                label = intent.getStringExtra(EXTRA_LABEL).orEmpty(),
                username = intent.getStringExtra(EXTRA_USERNAME).orEmpty(),
            )
        val dialog = AppDialog(this)
        val content = LinearLayout(dialog.context).apply { orientation = LinearLayout.VERTICAL }
        EntryChooser.showEntry(
            this,
            content,
            FaviconBinder(faviconStore, lifecycleScope),
            getString(
                if (intent.getBooleanExtra(EXTRA_REPLACED, false)) R.string.passkey_saved_message_replaced
                else R.string.passkey_saved_message,
                intent.getStringExtra(EXTRA_SITE).orEmpty(),
            ),
            entry,
        )
        dialog
            .title(R.string.passkey_saved_title)
            .scrollingContent(content)
            .closingButton(R.string.close, CLOSES_AFTER_MILLIS)
            .onDismiss { finish() }
            .showCompact()
    }

    companion object {
        /** Long enough to read the card at leisure; it says one thing. */
        private const val CLOSES_AFTER_MILLIS = 10_000

        private const val EXTRA_ENTRY_ID = "entry_id"
        private const val EXTRA_LABEL = "label"
        private const val EXTRA_USERNAME = "username"
        private const val EXTRA_SITE = "site"
        private const val EXTRA_REPLACED = "replaced"

        /**
         * @param entry the entry the passkey for [site] is on now
         * @param replaced the entry had a passkey before, which this one took the place of
         */
        fun intent(context: Context, entry: Password, site: String, replaced: Boolean): Intent =
            Intent(context, PasskeySavedActivity::class.java)
                .putExtra(EXTRA_ENTRY_ID, entry.id)
                .putExtra(EXTRA_LABEL, entry.label)
                .putExtra(EXTRA_USERNAME, entry.username)
                .putExtra(EXTRA_SITE, site)
                .putExtra(EXTRA_REPLACED, replaced)
    }
}
