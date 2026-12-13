package com.dominikdomotor.nextcloudpasswords.features.sharing

import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import com.dominikdomotor.nextcloudpasswords.features.Account
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Shares a password, then signs in as the person it was shared with and checks that it is there.
 *
 * The other half of [SharingTest]: that one sees the share stop being pending on the sharer's side, this one sees
 * the password on the recipient's. It has to be in the recipient's first sync, with no waiting for the server's cron,
 * which is what asking the server to process shares at the start of a sync is for.
 *
 * Needs both accounts' logins and passwords as runner arguments: `user` and `password` for the account the app is
 * signed in to, `recipient` and `recipientPassword` for the other. The app ends signed in as `user` again, and the
 * password is deleted. A failed run can leave it signed in as the recipient, or signed out.
 */
@RunWith(AndroidJUnit4::class)
class SharedPasswordArrivesTest {
    @Test
    fun aSharedPasswordIsInTheRecipientsFirstSync() {
        val user = FeatureRun.argument("user")
        val password = FeatureRun.argument("password")
        val recipient = FeatureRun.argument("recipient")
        val recipientPassword = FeatureRun.argument("recipientPassword")
        assumeTrue(
            "Needs `user`, `password`, `recipient` and `recipientPassword`.",
            listOf(user, password, recipient, recipientPassword).none { it.isNullOrBlank() },
        )

        val label = "uitest-arrives-${System.currentTimeMillis()}"
        var server = ""
        FeatureRun.on("shared-password-arrives-1-share") {
            server = storage.settings.value.server
            step("Create a password to share") { createPassword(label, "arrives.user", "Ui-Test-Arrives-1") }
            step("Share it with the recipient") {
                openEntry(label)
                shareOpenEntryWith(recipient!!)
                app.closeDialog()
            }
            Account.signOut(this)
        }

        Account.signIn(server, recipient!!, recipientPassword!!, "shared-password-arrives-2-recipient") { storage ->
            storage.passwords.value.any { it.label == label }
        }

        FeatureRun.on("shared-password-arrives-3-recipient-signs-out") {
            step("The shared password is in the recipient's list") { openEntry(label) }
            app.closeDialog()
            Account.signOut(this)
        }

        Account.signIn(server, user!!, password!!, "shared-password-arrives-4-owner")
        FeatureRun.on("shared-password-arrives-5-clean-up") {
            step("Delete the shared password") {
                openEntry(label)
                deleteOpenEntry(label)
            }
        }
    }
}
